"""Offline RoomLego detector comparison. Only aggregate statistics reach stdout."""

import argparse
from collections import Counter
from contextlib import contextmanager
import fcntl
import json
import os
from pathlib import Path
import re
import resource
import statistics
import subprocess
import sys
import time

PROMPTS = ("sofa", "chair", "bed", "table", "desk", "cabinet")
VISION = Path(__file__).resolve().parents[2] / "edge-cloud" / "vision"
CACHE = Path(os.environ["TMPDIR"]) / "rl13sam"
GIB = 1024**3


def memory():
    swap = subprocess.check_output(["sysctl", "-n", "vm.swapusage"], text=True)
    free = subprocess.check_output(["memory_pressure", "-Q"], text=True)
    return float(re.search(r"used = ([\d.]+)M", swap)[1]), int(
        re.search(r"(\d+)%", free)[1]
    )


def guard(start_swap):
    swap, free = memory()
    if free < 25 or swap - start_swap > 384:
        raise SystemExit("Pressione di memoria elevata, prova interrotta")
    return swap


@contextmanager
def inference_lock():
    with open("/tmp/roomlego13-inference.lock", "a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        samples = []
        while True:
            swap, free = memory()
            samples = (samples + [swap])[-3:] if free >= 40 else []
            if len(samples) == 3 and max(samples) - min(samples) <= 128:
                break
            time.sleep(5)
        yield swap


def archives(root):
    folders = [
        p.parent
        for p in root.glob("*/metadata.json")
        if not p.is_symlink()
        and not p.parent.is_symlink()
        and all((p.parent / f"f{i}.jpg").is_file() for i in range(8))
    ]
    if len(folders) != 2:
        raise SystemExit("Servono esattamente due acquisizioni complete")
    return sorted(folders)


def load_sam(*, tracking=False):
    import mlx.core as mx
    from transformers import CLIPTokenizer
    from mlx_vlm.models.sam3_1.generate import Sam3Predictor
    from mlx_vlm.models.sam3_1.processing_sam3_1 import Sam31Processor
    from mlx_vlm.models.sam3_1.sam3_1 import Model, ModelConfig

    mx.set_cache_limit(256 * 1024**2)
    processor = Sam31Processor()
    processor._tokenizer = CLIPTokenizer.from_pretrained(CACHE, local_files_only=True)
    if processor.tokenizer.encode("chair") != [49406, 4269, 49407]:
        raise SystemExit("Tokenizzatore CLIP incompatibile")
    config = ModelConfig.from_dict(json.loads((CACHE / "config.json").read_text()))
    model = Model(config)
    weights = mx.load(str(CACHE / "model.safetensors"))
    if tracking:
        # Materialize each conversion before dropping the original FP32 tensor.
        for key in weights:
            weights[key] = weights[key].astype(mx.bfloat16)
            mx.eval(weights[key])
        mx.clear_cache()
    model.load_weights(list(model.sanitize(weights).items()), strict=True)
    del weights
    model.eval()
    mx.eval(model.parameters())
    return Sam3Predictor(model, processor, score_threshold=0.5)


def sam():
    import mlx.core as mx
    import numpy as np
    from PIL import Image
    from mlx_vlm.models.sam3_1.generate import predict_multi

    predictor = load_sam()

    def predict(image):
        rgb = Image.fromarray(image[:, :, ::-1])
        result = predict_multi(predictor, rgb, list(PROMPTS))
        mx.synchronize()
        if len(result.scores):
            if result.masks.shape != (len(result.scores), *image.shape[:2]):
                raise ValueError("Dimensioni maschere inattese")
            if not (
                np.isfinite(result.boxes).all() and np.isfinite(result.scores).all()
            ):
                raise ValueError("Rilevamenti non validi")
        return list(zip(result.labels, result.boxes, result.masks, strict=True))

    return predict, lambda: round(mx.get_peak_memory() / GIB, 2)


def yolo():
    from models import Yolo

    model = Yolo()

    def predict(image):
        return [(d.label, d.box, None) for d in model(image) if d.label in PROMPTS]

    return predict, lambda: None


def measure(args, start_swap):
    import cv2
    import numpy as np

    folders = archives(args.root)
    started = time.perf_counter()
    predict, peak = sam() if args.engine == "sam" else yolo()
    load_ms = round(1000 * (time.perf_counter() - started))
    swaps = [guard(start_swap)]
    times, fills = [], []
    counts = Counter()
    empty, duplicate_pairs = 0, 0
    for i in args.frames:
        for folder in folders:
            path = folder / f"f{i}.jpg"
            if path.is_symlink():
                raise SystemExit("JPEG non valido")
            image = cv2.imdecode(
                np.frombuffer(path.read_bytes(), np.uint8),
                cv2.IMREAD_COLOR | cv2.IMREAD_IGNORE_ORIENTATION,
            )
            if image is None:
                raise SystemExit("JPEG non valido")
            started = time.perf_counter()
            detections = predict(image)
            times.append(round(1000 * (time.perf_counter() - started)))
            swaps.append(guard(start_swap))
            height, width = image.shape[:2]
            for label, box, mask in detections:
                counts[label] += 1
                if mask is None:
                    continue
                x1, y1, x2, y2 = np.rint(box).astype(int)
                crop = mask[max(0, y1) : min(height, y2), max(0, x1) : min(width, x2)]
                empty += int(not mask.any())
                if crop.size:
                    fills.append(float(crop.mean()))
            for j, (label, _, mask) in enumerate(detections):
                if mask is None:
                    continue
                for other, _, second in detections[:j]:
                    if label != other:
                        union = np.count_nonzero(mask | second)
                        intersection = np.count_nonzero(mask & second)
                        duplicate_pairs += int(
                            union > 0 and intersection >= 0.5 * union
                        )
    summary = {
        "engine": args.engine,
        "frames": len(times),
        "load_ms": load_ms,
        "first_ms": times[0],
        "warm_median_ms": statistics.median(times[1:]),
        "total_inference_ms": sum(times),
        "peak_rss_gib": round(
            resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / GIB, 2
        ),
        "max_swap_delta_mib": round(max(swaps) - start_swap, 1),
        "detections": {label: counts[label] for label in PROMPTS},
    }
    if args.engine == "sam":
        summary.update(
            peak_mlx_gib=peak(),
            empty_masks=empty,
            median_box_fill=round(statistics.median(fills), 3) if fills else None,
            cross_label_mask_pairs_iou_ge_05=duplicate_pairs,
        )
    return summary


def offline():
    os.environ.update(
        HF_HOME=str(CACHE / "hf"),
        HF_HUB_OFFLINE="1",
        HF_HUB_DISABLE_IMPLICIT_TOKEN="1",
        HF_HUB_DISABLE_TELEMETRY="1",
        YOLO_OFFLINE="true",
        YOLO_AUTOINSTALL="false",
        OMP_NUM_THREADS="3",
    )
    sys.path.insert(0, str(VISION))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", choices=["sam", "yolo"])
    parser.add_argument(
        "--frames", type=int, nargs="+", choices=range(8), default=[3, 4]
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.home() / "Library/Application Support/RoomLego/captures",
    )
    args = parser.parse_args()
    if len(set(args.frames)) != len(args.frames):
        parser.error("Indici ripetuti")
    offline()
    with inference_lock() as start_swap:
        print(json.dumps(measure(args, start_swap), indent=2))


if __name__ == "__main__":
    main()
