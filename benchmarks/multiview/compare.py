"""Local quality ablation with precomputed geometry, no uploads or room exports."""

import argparse
import json
from pathlib import Path
from time import perf_counter

import cv2
import numpy as np
from app import Metadata
from compare_quality import indicators
from geometry import CAMERA_HEIGHT_M, SIZES, fuse
from heading import corrected, difference, headings
from models import Yolo
from quality import Assisted, _rays, add_depth
from spike import burst_frames


def report(meta, obs):
    review = {}
    _, openings, items = fuse(meta, obs, review=review, reproject=False)
    return dict(openings=len(openings), **indicators(items, review))


def compare(scene, path, predictor, caches):
    meta = Metadata.model_validate_json((path / "metadata.json").read_text())
    start = perf_counter()
    objects, quality, base = [], [], []
    for frame, image in burst_frames(path):
        proposals = predictor.detector(image)
        base.append((frame, image.shape, proposals))
        votes = (
            predictor._recognize(image, proposals)
            if any(v.label in SIZES for v in proposals)
            else proposals
        )
        objects.append((frame, image.shape, votes))
        depth = predictor.depth.unmasked(image)
        quality.append((frame, image.shape, add_depth(votes, depth, frame, meta)))
    elapsed = perf_counter() - start
    rows = {"base": report(meta, base), "quality": report(meta, quality)}
    for cache in caches:
        with np.load(cache / str(scene) / "geometry.npz", allow_pickle=False) as data:
            ex, k, z = (data[key] for key in ("extrinsics", "intrinsics", "depth"))
        frames = [f for f, _, _ in objects]
        ref = [f.azimuth_deg for f in frames]
        raw, tilt = headings(
            ex[:, :, :3], [f.pitch_deg for f in frames], [f.roll_deg for f in frames]
        )
        corrected_frames = corrected(frames, ex, k, z.shape[-1], meta.capture_fov_deg)
        updated = [(f, s, b) for f, (_, s, b) in zip(corrected_frames, quality)]
        heights = []
        for f, depth in zip(frames, z):
            h, w = depth.shape
            v, u = np.mgrid[h // 2 : h : 4, 0:w:4]
            drop = -depth[v, u] * _rays(u, v, f, (h, w), meta.capture_fov_deg)[2]
            heights.append(float(np.quantile(drop, 0.96)))
        height = (
            meta.calibration.camera_height_m if meta.calibration else CAMERA_HEIGHT_M
        )
        scale = height / max(0.05, np.median(heights))
        rerun = []
        for f, (_, shape, boxes), depth in zip(corrected_frames, objects, z):
            metric = cv2.resize(depth * scale, (shape[1], shape[0]))
            rerun.append((f, shape, add_depth(boxes, metric, f, meta)))
        rows[cache.name] = {
            "tilt_max_deg": round(float(max(tilt)), 2),
            "yaw_mae_deg": round(float(np.mean(abs(difference(raw, ref))[1:])), 2),
            "applied": frames is not corrected_frames,
            "heading_only": report(meta, updated),
            "relative_depth": report(meta, rerun),
        }
    return {
        "scene": scene,
        "frames": len(objects),
        "quality_seconds": round(elapsed, 2),
        "results": rows,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", action="append", type=Path, required=True)
    parser.add_argument("archive", nargs="+", type=Path)
    args = parser.parse_args()
    model = Assisted(Yolo())
    for i, folder in enumerate(args.archive):
        print(
            json.dumps(compare(i, folder, model, args.cache), allow_nan=False),
            flush=True,
        )
