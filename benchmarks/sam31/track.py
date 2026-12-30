"""Short SAM 3.1 propagation test on two public, fixed-center panoramas."""

import argparse
import json
from pathlib import Path
import resource
import statistics
import time

from run import GIB, PROMPTS, guard, inference_lock, load_sam, offline

ROOT = Path.home() / "Library/Application Support/RoomLego/night13"
PANORAMAS = ("lebombo", "artist_workshop")


def project(mask, angle):
    """Project a seed mask into the next rectilinear camera at the same center."""
    import cv2
    import numpy as np

    h, w = mask.shape
    f = w / (2 * np.tan(np.deg2rad(27)))
    pitch, yaw = np.deg2rad([-10, angle])
    c, s = np.cos(pitch), np.sin(pitch)
    tilt = np.array([[1, 0, 0], [0, c, -s], [0, s, c]])
    turn = np.array(
        [[np.cos(yaw), 0, -np.sin(yaw)], [0, 1, 0], [np.sin(yaw), 0, np.cos(yaw)]]
    )
    camera = np.array([[f, 0, (w - 1) / 2], [0, f, (h - 1) / 2], [0, 0, 1]])
    transform = camera @ tilt.T @ turn @ tilt @ np.linalg.inv(camera)
    return cv2.warpPerspective(mask, transform, (w, h), flags=cv2.INTER_NEAREST)


def test(predictor, folder, swap, prompts):
    import mlx.core as mx
    import numpy as np
    from PIL import Image
    from mlx_vlm.models.sam3_1.generate import (
        _detect_with_backbone,
        _get_backbone_features,
        _init_tracker_state,
        _propagate_tracker,
    )

    meta = json.loads((folder / "metadata.json").read_text())
    frames = meta["frames"]
    if meta["capture_fov_deg"] != 54 or any(
        f["azimuth_deg"] != i * 22.5 or f["pitch_deg"] != -10 or f.get("roll_deg", 0)
        for i, f in enumerate(frames)
    ):
        raise ValueError("Geometria del panorama inattesa")

    def features(i):
        with Image.open(folder / f"f{i}.jpg") as image:
            if image.size != (720, 960):
                raise ValueError("Formato del panorama inatteso")
            data = predictor.processor.preprocess_image(image)["pixel_values"]
        return _get_backbone_features(
            predictor.model, mx.array(data, dtype=mx.bfloat16)
        )

    model = predictor.model
    for start in range(len(frames) - 2):
        backbone = features(start)
        detections = _detect_with_backbone(
            predictor, backbone, list(prompts), (720, 960), 0.5
        )
        guard(swap)
        seeds = []
        for i in np.argsort(-detections.scores):
            mask = detections.masks[i]
            if not mask.any() or project(mask, 22.5).sum() < 0.2 * mask.sum():
                continue
            seeds.append(mask)
            break
        if seeds:
            break
        del backbone, detections
        mx.clear_cache()
    if not seeds:
        return {"seeds": 0, "steps": []}

    del detections
    mx.clear_cache()
    state = _init_tracker_state(model, backbone, seeds)
    del backbone
    mx.clear_cache()
    guard(swap)
    steps = []
    for step in (1, 2):
        t = time.perf_counter()
        output = _propagate_tracker(
            model, state, features(start + step), step, len(seeds), (720, 960)
        )
        mx.synchronize()
        elapsed = round(1000 * (time.perf_counter() - t))
        mx.clear_cache()
        guard(swap)
        overlaps, present = [], 0
        for seed, mask, score in zip(seeds, output.masks, output.scores, strict=True):
            expected = project(seed, step * 22.5)
            if expected.sum() < 0.2 * seed.sum():
                continue
            present += int(score >= 0.5 and mask.any())
            overlaps.append(float(np.sum(expected & mask) / np.sum(expected | mask)))
        steps.append(
            {
                "elapsed_ms": elapsed,
                "eligible": len(overlaps),
                "present": present,
                "iou_ge_05": sum(x >= 0.5 for x in overlaps),
                "median_iou": round(statistics.median(overlaps), 3)
                if overlaps
                else None,
            }
        )
    return {"seeds": len(seeds), "steps": steps}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--context",
        action="store_true",
        help="Prova esplorativa su Lebombo con aperture e piante",
    )
    args = parser.parse_args()
    names = ("lebombo",) if args.context else PANORAMAS
    prompts = ("window", "door", "plant") if args.context else PROMPTS
    offline()
    with inference_lock() as swap:
        import mlx.core as mx

        predictor = load_sam(tracking=True)
        guard(swap)
        results = {}
        for name in names:
            results[name] = test(predictor, ROOT / name / "16", swap, prompts)
            mx.clear_cache()
        results["peak_mlx_gib"] = round(mx.get_peak_memory() / GIB, 2)
        results["peak_rss_gib"] = round(
            resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / GIB, 2
        )
        print(json.dumps(results, indent=2))


if __name__ == "__main__":
    main()
