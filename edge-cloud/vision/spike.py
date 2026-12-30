"""Offline YOLO and masked center depth for a saved photo or guided video burst."""

import argparse
import json
import sys
import time
from collections import Counter
from contextlib import redirect_stdout
from pathlib import Path

import numpy as np

from app import VIDEO_FRAMES, Metadata, decode
from geometry import _views
from models import Depth, Yolo


def center(depth):
    height, width = depth.shape
    crop = depth[height * 2 // 5 : height * 3 // 5, width * 2 // 5 : width * 3 // 5]
    valid = crop[np.isfinite(crop)]
    return {
        "median_center_m": round(float(np.median(valid)), 3) if valid.size else None,
        "valid_center_pixels": valid.size,
        "center_pixels": crop.size,
    }


def burst_frames(directory):
    raw = json.loads((directory / "metadata.json").read_text())
    meta = Metadata.model_validate(raw)
    frames = sorted(meta.frames, key=lambda frame: frame.index)
    sources = {frame["index"]: frame for frame in raw["frames"]}
    if len(frames) not in (8, VIDEO_FRAMES) or [f.index for f in frames] != list(
        range(len(frames))
    ):
        raise ValueError("Servono 8 o 16 frame con indici contigui da zero")
    for frame in frames:
        path = directory / frame.filename
        if path.name != f"f{frame.index}.jpg" or path.is_symlink():
            raise ValueError("Nome JPEG non valido")
        source = sources[frame.index]
        if "bytes" in source and source["bytes"] != path.stat().st_size:
            raise ValueError(f"Dimensione errata per {path.name}")
        yield frame, decode(path.read_bytes())


def diagnose(directory):
    yolo, depth = Yolo(), Depth()
    rows = []
    meta = Metadata.model_validate_json((directory / "metadata.json").read_text())
    dims = meta.declared_dimensions_m
    for frame, image in burst_frames(directory):
        start = time.monotonic()
        detections = yolo(image)
        detected = time.monotonic()
        meters = depth(image, detections)
        end = time.monotonic()
        views = _views(
            [(frame, image.shape, detections)],
            meta.capture_fov_deg,
            dims.width,
            dims.depth,
        )
        rows.append(
            {
                "index": frame.index,
                "angle": frame.azimuth_deg,
                "pitch_deg": frame.pitch_deg,
                "roll_deg": frame.roll_deg,
                "width_px": image.shape[1],
                "height_px": image.shape[0],
                "objects": Counter(item.label for item in detections),
                "placement": Counter(v.placement for v in views if v.footprint),
                **center(meters),
                "yolo_ms": round((detected - start) * 1000),
                "depth_ms": round((end - detected) * 1000),
            }
        )
    return rows


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("burst", type=Path)
    args = parser.parse_args()
    with redirect_stdout(sys.stderr):
        rows = diagnose(args.burst)
    print(json.dumps(rows, indent=2, allow_nan=False))
