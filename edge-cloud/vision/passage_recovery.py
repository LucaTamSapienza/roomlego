"""Opt-in recovery of open passages missed by the ordinary opening pass."""

from dataclasses import replace
from itertools import combinations
from math import pi, radians, remainder
from statistics import median

import numpy as np

from apertures import DECOR, area, intersection
from geometry import STORAGE, WALL_ITEMS, _extent, _overlap
from quality import _depth_context, _inside, _limit, _rays

OPEN = ("open doorway", "passage to another room", "open door frame")
PROMPTS = OPEN + (
    "closed door",
    "window",
    "mirror",
    "picture frame",
    "painting",
    "bookshelf",
    "wall",
)
CONFUSERS = (
    DECOR | STORAGE | WALL_ITEMS | {"closed door", "window", "window frame", "monitor"}
)


def select(proposals, extra, detections, shape):
    """Keep local hypotheses only. A small object seen through the gap can coexist."""
    h, w = shape[:2]
    confusers = [d for d in [*detections, *extra, *proposals] if d.label in CONFUSERS]
    walls = [d for d in [*extra, *proposals] if d.label == "wall"]
    selected = []
    for det in sorted(proposals, key=lambda d: -d.confidence):
        if det.label not in OPEN or det.confidence < 0.22:
            continue
        x, y, r, b = det.box
        if not (0 <= x < r <= w and 0 <= y < b <= h):
            continue
        if not 0.06 * w <= r - x <= 0.85 * w or b - y < 0.28 * h:
            continue
        if any(
            intersection(det.box, other.box) >= 0.45 * area(det.box)
            for other in confusers
        ):
            continue
        # A wall spanning the whole scene is expected. A wall prediction
        # matching the opening itself is a competing interpretation.
        if any(
            intersection(det.box, wall.box) >= 0.7 * max(area(det.box), area(wall.box))
            and wall.confidence >= det.confidence
            for wall in walls
        ):
            continue
        if any(
            intersection(det.box, other.box)
            >= 0.65 * min(area(det.box), area(other.box))
            for other in selected
        ):
            continue
        selected.append(det)
    return selected


def _jambs(det, z, frame, context, foreground):
    """Check the depth discontinuity on the visible sides of a candidate."""
    lens, fov, w, d, scale = context
    h, width = z.shape
    x, y, r, b = det.box
    # Sample inside and just outside the proposed opening. Never pad a cropped
    # side with pixels from the image boundary.
    columns = np.arange(-3, 23)
    u, v = np.meshgrid(
        x + (columns + 0.5) * (r - x) / 20,
        y + (np.arange(24) + 0.5) * (b - y) / 24,
    )
    a, c, up = _rays(u, v, frame, z.shape, fov)
    wall = _limit(lens, (a, c, np.zeros_like(up)), w, d)
    height = lens.height + wall * up
    valid = (u >= 0) & (u < width) & (height > 0) & (height < 2.35)
    ratio = z[v.astype(int), u.astype(int).clip(0, width - 1)] * scale / wall
    valid &= np.isfinite(ratio) & (ratio > 0)
    near = valid & (abs(ratio - 1) < 0.18)
    far = valid & (ratio > 1.30)
    blocked = np.zeros_like(valid)
    for other in foreground:
        blocked |= _inside(u, v, other.box)
    blocked &= valid & (ratio < 0.82)

    # Require a substantial glimpse at two heights, allowing a person or
    # furniture to hide the threshold. A high, isolated recess is insufficient.
    inside = np.s_[:, 5:-5]
    if far[inside].mean() < 0.35:
        return None
    if not all(
        (far[inside] & (height[inside] >= low) & (height[inside] < high)).sum() >= 16
        for low, high in ((0.15, 1.05), (1.05, 2.1))
    ):
        return None
    if b < 0.975 * h and not (
        (far[inside] & (height[inside] < 0.45)).sum() >= 8
        or blocked[-4:, 5:-5].mean() >= 0.4
    ):
        return None

    edges = []
    for cropped, outer, inner in (
        (x < 0.025 * width, slice(0, 3), slice(3, 6)),
        (r > 0.975 * width, slice(-3, None), slice(-6, -3)),
    ):
        if cropped or blocked[:, inner].mean() >= 0.4:
            edges.append(False)
            continue
        # A nearby wall strip must border the distant interior at the same rows.
        contrast = (near[:, outer].sum(axis=1) >= 2) & (far[:, inner].sum(axis=1) >= 2)
        if contrast.sum() < 6:
            return None
        edges.append(True)
    return tuple(edges) if any(edges) else None


def validate(candidates, detections, z, frame, meta):
    context = _depth_context(z, [*detections, *candidates], frame, meta)
    if context[-1] is None:
        return []
    foreground = [
        d for d in detections if d.label not in WALL_ITEMS | {"door", "window"}
    ]
    result = []
    for det in candidates:
        edges = _jambs(det, z, frame, context, foreground)
        if edges:
            result.append(replace(det, label="door", passage_edges=edges))
    return result


def _ends(view):
    return view.offset - view.span / 2, view.offset + view.span / 2


def _compatible(a, b):
    if a.frame == b.frame or a.wall != b.wall or a.corner or b.corner:
        return False
    if abs(remainder(a.azimuth - b.azimuth, 2 * pi)) > radians(25):
        return False
    if _overlap(a.levels, b.levels) < 0.5 * max(_extent(a.levels), _extent(b.levels)):
        return False
    if _overlap(_ends(a), _ends(b)) < 0.5 * min(a.span, b.span):
        return False
    for i, (left, right) in enumerate(zip(_ends(a), _ends(b))):
        if a.passage_edges[i] and b.passage_edges[i] and abs(left - right) > 0.20:
            return False
    return True


def recover(views, existing):
    """Use only mutually consistent, unambiguous observations of both jambs."""
    matches = [{i} for i in range(len(views))]
    for i, j in combinations(range(len(views)), 2):
        if _compatible(views[i], views[j]):
            matches[i].add(j)
            matches[j].add(i)
    result = []
    for index, anchor in enumerate(views):
        group = matches[index]
        if len(group) < 2 or min(group) != index:
            continue
        # A partial box that bridges two incompatible groups is ambiguous.
        if any(matches[i] != group for i in group):
            continue
        members = [views[i] for i in group]
        bounds = [[_ends(v)[i] for v in members if v.passage_edges[i]] for i in (0, 1)]
        if not all(bounds):
            continue
        left, right = map(median, bounds)
        if not 0.45 <= right - left <= 2.4:
            continue
        wall = f"W{anchor.wall + 1}"
        if any(
            o["wall_id"] == wall
            and o["offset_m"] + o["width_m"] / 2 > left
            and o["offset_m"] - o["width_m"] / 2 < right
            for o in [*existing, *result]
        ):
            continue
        result.append(
            {
                "type": "door",
                "profile": "passage",
                "wall_id": wall,
                "offset_m": round((left + right) / 2, 4),
                "width_m": round(right - left, 4),
                "confidence": round(max(v.confidence for v in members), 4),
                "confirmed": False,
                "needs_review": True,
            }
        )
    return result
