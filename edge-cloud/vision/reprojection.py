"""Associate calibrated classroom observations by projecting the fitted solid."""

from dataclasses import replace
from math import cos, radians, sin, tan
from statistics import median

import numpy as np


def _camera(frame, shape, fov):
    y, p, r = map(radians, (frame.azimuth_deg, frame.pitch_deg, frame.roll_deg))
    forward = np.array([sin(y) * cos(p), -cos(y) * cos(p), sin(p)])
    up = np.array([-sin(y) * sin(p), cos(y) * sin(p), cos(p)])
    side = np.array([cos(y), sin(y), 0])
    h, w = shape[:2]
    focal = 0.5 / tan(radians(fov / 2))
    return np.array(
        [
            (side * cos(r) + up * sin(r)) * focal,
            (side * sin(r) - up * cos(r)) * focal * w / h,
            forward,
        ]
    )


def _expected(view, lens, matrix):
    x, y, w, d = view.footprint
    h = view.height_m
    # A chair facing W1 may be a solid or a seat with a rear backrest.
    corners = np.array(
        [
            (x + a * w / 2 - lens.x, y + b * d / 2 - lens.y, z - lens.height)
            for a in (-1, 1)
            for b in (-1, 1)
            for z in (0, h)
        ]
    )
    shapes = [corners]
    if view.label == "chair":
        seat = corners.copy()
        seat[[1, 5], 2] -= h / 2
        shapes.append(seat)
    boxes = []
    for shape in shapes:
        points = shape @ matrix.T
        if points[:, 2].min() <= 0.05:
            continue
        uv = points[:, :2] / points[:, 2:] + 0.5
        a, b = np.maximum(0, uv.min(axis=0))
        c, e = np.minimum(1, uv.max(axis=0))
        if min(c - a, e - b) > 0.02:
            boxes.append((a, b, c, e))
    return boxes


def _iou(first, second):
    a, b, c, d = first
    e, f, g, h = second
    area = max(0, min(c, g) - max(a, e)) * max(0, min(d, h) - max(b, f))
    return area / ((c - a) * (d - b) + (g - e) * (h - f) - area)


def associate(views, observations, fov):
    """Match across frames only. Every added view must agree with the anchor."""
    by_frame = {}
    for i, v in enumerate(views):
        by_frame.setdefault((v.label, v.frame), []).append(i)
    cameras = {pose.index: _camera(pose, shape, fov) for pose, shape, _ in observations}
    anchors = []
    for i, v in enumerate(views):
        if v.placement != "top":
            continue
        partners = []
        for frame, camera in cameras.items():
            group = by_frame.get((v.label, frame))
            if not group or frame == v.frame:
                continue
            boxes = _expected(v, views[group[0]].lens, camera)
            if not boxes:
                continue
            scores = []
            for j in group:
                other = views[j]
                if other.placement == "top":
                    dx = abs(v.footprint[0] - other.footprint[0])
                    dy = abs(v.footprint[1] - other.footprint[1])
                    if dx >= 0.72 * v.footprint[2] or dy >= 0.72 * v.footprint[3]:
                        continue
                score = max(_iou(box, other.evidence[0].box) for box in boxes)
                scores.append((score, j))
            scores.sort(reverse=True)
            if (
                scores
                and scores[0][0] >= 0.55
                and (len(scores) == 1 or scores[0][0] - scores[1][0] >= 0.10)
            ):
                partners.append(scores[0])
        if partners:
            anchors.append(
                (-sum(s for s, _ in partners), v.clipped, -v.confidence, i, partners)
            )
    used = set()
    merged = {}
    for _, _, _, i, partners in sorted(anchors):
        if i in used:
            continue
        indices = [j for _, j in partners if j not in used]
        if not indices:
            continue
        used.update([i, *indices])
        v = views[i]
        group = [v, *(views[j] for j in indices)]
        top = [a for a in group if a.placement == "top"]
        x, y = (median(a.footprint[k] for a in top) for k in (0, 1))
        merged[i] = replace(
            v,
            footprint=(x, y, *v.footprint[2:]),
            confidence=max(a.confidence for a in group),
            evidence=tuple(e for a in group for e in a.evidence),
        )
    return [
        merged.get(i, v) for i, v in enumerate(views) if i not in used or i in merged
    ]
