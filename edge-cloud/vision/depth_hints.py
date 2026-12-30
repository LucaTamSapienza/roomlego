"""Experimental furniture depth. No model loads during ordinary reconstruction."""

from dataclasses import replace
from math import cos, hypot, pi, radians, tan

import numpy as np

from geometry import (
    CAMERA_HEIGHT_M,
    ROW_ITEMS,
    SIZES,
    WIDE_ITEMS,
    _camera,
    _rays,
    intersect,
)

# Only categories with a useful height prior. No shelves or suspended screens.
CANDIDATES = (
    ROW_ITEMS | WIDE_ITEMS | {"bench", "office_chair", "armchair", "coffee_table"}
) - {"wardrobe", "cabinet", "bookshelf", "counter", "piano"}


def _sample(z, det, others):
    """Sample a fixed-size interior grid, excluding competing foreground boxes."""
    x1, y1, x2, y2 = det.box
    h, w = z.shape
    if not (
        0 <= x1 < x2 <= w and 0 <= y1 < y2 <= h and x2 - x1 >= 12 and y2 - y1 >= 12
    ):
        return None
    cols = np.linspace(x1 + 0.25 * (x2 - x1), x2 - 0.25 * (x2 - x1), 9).astype(int)
    rows = np.linspace(y1 + 0.25 * (y2 - y1), y2 - 0.25 * (y2 - y1), 9).astype(int)
    u, v = np.meshgrid(cols, rows)
    values = z[v, u]
    valid = np.isfinite(values) & (values > 0)
    for other in others:
        if other is det:
            continue
        left, top, right, bottom = other.box
        if other.label == "person" or (bottom >= y2 and other.label in SIZES):
            valid &= ~((left <= u) & (u < right) & (top <= v) & (v < bottom))
    if valid.sum() < 54:
        return None
    low, mid, high = np.quantile(values[valid], [0.2, 0.5, 0.8])
    if high - low > 0.20 * mid:
        return None
    return float(mid)


def depth_hints(frame, shape, detections, z, fov, width, depth):
    """Attach optional normal distances. Keep original boxes, scores and order."""
    if z.shape != tuple(shape[:2]) or abs(frame.roll_deg) > 8:
        return detections
    ray = _camera(frame, shape, fov)
    h, w = shape[:2]
    focal = w / (2 * tan(radians(fov / 2)))
    result = list(detections)
    for i, det in enumerate(detections):
        x1, y1, x2, y2 = det.box
        if (
            det.label not in CANDIDATES
            or det.confidence < 0.35
            or y1 <= 3
            or y2 < h - 3
        ):
            continue
        optical_z = _sample(z, det, detections)
        if optical_z is None:
            continue
        # Depth Anything reports optical Z. Convert the sample at the box
        # center to ray length, then resolve into the wall-normal direction.
        u, v = (x1 + x2) / 2, (y1 + y2) / 2
        bearing, elevation = ray(u, v)
        wall, _ = intersect(bearing, width, depth)
        length = optical_z * hypot(1, (u - w / 2) / focal, (h / 2 - v) / focal)
        normal = length * cos(elevation) * cos(bearing - wall * pi / 2)
        extent, height = SIZES[det.label]
        across = depth if wall % 2 == 0 else width
        if not 0.55 <= normal <= min(8, across / 2 - extent):
            continue
        # Reject a depth if the reported top is incompatible with the
        # nominal height, or the implied feet would be clearly in frame.
        _, _, levels = _rays(det.box, ray)
        radial = length * cos(elevation)
        if abs(CAMERA_HEIGHT_M + radial * tan(levels[1]) - height) > 0.20:
            continue
        if CAMERA_HEIGHT_M + radial * tan(levels[0]) < -0.12:
            continue
        result[i] = replace(det, normal_hint=normal)
    return result


def compare_burst(directory, include_plan=False):
    """Run YOLO once and compare placements with and without depth hints."""
    from collections import Counter
    from time import perf_counter

    from app import Metadata
    from geometry import _join_fragments, _views, fuse
    from models import Depth, Yolo
    from spike import burst_frames

    meta = Metadata.model_validate_json((directory / "metadata.json").read_text())
    w, d = meta.declared_dimensions_m.width, meta.declared_dimensions_m.depth
    model, predictor = Yolo(), Depth()
    ordinary, experimental = [], []
    yolo_time = depth_time = 0.0
    for frame, image in burst_frames(directory):
        start = perf_counter()
        detections = model(image)
        t = perf_counter()
        ordinary.append((frame, image.shape, detections))
        hinted = depth_hints(
            frame,
            image.shape,
            detections,
            predictor.unmasked(image),
            meta.capture_fov_deg,
            w,
            d,
        )
        experimental.append((frame, image.shape, hinted))
        yolo_time += t - start
        depth_time += perf_counter() - t
        del image

    def summary(observations):
        views = list(_views(observations, meta.capture_fov_deg, w, d))
        sources = Counter(
            v.placement for v in _join_fragments(views, w, d) if v.footprint
        )
        geometry, openings, furniture = fuse(meta, observations)
        result = {"placements_before_grouping": sources, "count": len(furniture)}
        if include_plan:
            result.update(geometry=geometry, openings=openings, furniture=furniture)
        return result

    return {
        "yolo_ms": round(yolo_time * 1000),
        "extra_depth_ms": round(depth_time * 1000),
        "assisted": summary(ordinary),
        "experimental": summary(experimental),
    }


if __name__ == "__main__":
    import argparse
    import json
    import sys
    from contextlib import redirect_stdout
    from pathlib import Path

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("burst", type=Path)
    parser.add_argument(
        "--include-plan",
        action="store_true",
        help="Include both private plans in the output.",
    )
    args = parser.parse_args()
    with redirect_stdout(sys.stderr):
        report = compare_burst(args.burst, args.include_plan)
    print(json.dumps(report, indent=2, allow_nan=False))
