"""Measure label continuity on one local guided sweep. Output aggregate counts only."""

import argparse
import json
import statistics
import time
from pathlib import Path

from run import GIB, PROMPTS, guard, inference_lock, load_sam, offline


def measure(folder, swap, prompts):
    import mlx.core as mx
    from mlx_vlm.models.sam3_1.generate import (
        _detect_with_backbone,
        _get_backbone_features,
    )
    from PIL import Image

    meta = json.loads((folder / "metadata.json").read_text())
    if len(meta["frames"]) != 16:
        raise ValueError("Serve un video guidato da 16 fotogrammi")
    predictor = load_sam(tracking=True)
    timings, counts = [], {label: [] for label in prompts}
    for i, frame in enumerate(meta["frames"]):
        guard(swap)
        path = folder / f"f{i}.jpg"
        if frame["filename"] != path.name or path.is_symlink():
            raise ValueError("Sequenza non valida")
        with Image.open(path) as image:
            size = image.size
            start = time.perf_counter()
            data = predictor.processor.preprocess_image(image)["pixel_values"]
            backbone = _get_backbone_features(
                predictor.model, mx.array(data, dtype=mx.bfloat16)
            )
            rows = _detect_with_backbone(predictor, backbone, list(prompts), size, 0.5)
            mx.synchronize()
        timings.append(round(1000 * (time.perf_counter() - start)))
        for label, series in counts.items():
            series.append(
                sum(
                    1
                    for name, mask in zip(rows.labels, rows.masks, strict=True)
                    if name == label and mask.any()
                )
            )
        del rows, backbone
        mx.clear_cache()
        guard(swap)
    return {
        "prompts": counts,
        "median_ms": statistics.median(timings),
        "total_ms": sum(timings),
        "peak_mlx_gib": round(mx.get_peak_memory() / GIB, 2),
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--label", choices=PROMPTS, action="append")
    args = parser.parse_args()
    offline()
    with inference_lock() as swap:
        print(json.dumps(measure(args.archive, swap, args.label or PROMPTS), indent=2))
