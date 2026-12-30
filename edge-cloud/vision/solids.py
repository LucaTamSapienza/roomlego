"""Fit a floor-standing solid to an outline and verify it in other views."""

from dataclasses import replace
from math import hypot

import numpy as np

from geometry import DESKS, SEATS, SIZES, STORAGE, WIDTHS
from reprojection import _camera, _expected, _iou


def _fit(view, matrix, w, d):
    """A visible box edge is a plane tangent to the solid through the lens."""
    if view.evidence[0].hint and view.evidence[0].hint.beyond:
        return None
    if view.placement not in {"floor", "bottom_cut"} or view.clipped:
        return None
    left, top, right, bottom = view.evidence[0].box
    if left < 0.015 or right > 0.985 or top < 0.015:
        return None
    depth, height = SIZES[view.label]
    if bottom > 0.985 and height >= view.lens.height - 0.15:
        return None
    # Outward planes. The extreme corner touches each plane, so the support
    # function is linear in (centre X, centre Y, width) at fixed depth/height.
    a, b, c = matrix
    planes = [(left - 0.5) * c - a, a - (right - 0.5) * c, (top - 0.5) * c - b]
    if bottom <= 0.985:
        planes.append(b - (bottom - 0.5) * c)
    n = np.array(planes)
    axis = view.wall % 2
    lhs = np.column_stack([n[:, 0], n[:, 1], abs(n[:, axis]) / 2])
    rhs = (
        n[:, 2] * view.lens.height
        - np.maximum(n[:, 2] * height, 0)
        - abs(n[:, 1 - axis]) * depth / 2
    )
    if bottom <= 0.985:
        # The catalogue height is a weaker prior than the visible floor contact.
        lhs[2] *= 0.35
        rhs[2] *= 0.35
    params, _, _, s = np.linalg.lstsq(lhs, rhs, rcond=None)
    if s[-1] < 0.04 * s[0]:
        return None
    x, y, width = map(float, params)
    lo, hi = WIDTHS.get(view.label, (0.6 * depth, 1.8 * depth))
    if not lo <= width <= hi:
        return None
    x += view.lens.x
    y += view.lens.y
    dx, dy = (depth, width) if axis else (width, depth)
    if not (dx / 2 <= x <= w - dx / 2 and dy / 2 <= y <= d - dy / 2):
        return None
    dist = hypot(x - view.lens.x, y - view.lens.y)
    if not 0.55 <= dist <= 8:
        return None
    candidate = replace(
        view,
        footprint=(x, y, dx, dy),
        height_m=height,
        span=width,
        distance=dist,
        offset=(x, y, w - x, d - y)[view.wall],
    )
    score = max(
        (
            _iou(box, view.evidence[0].box)
            for box in _expected(candidate, view.lens, matrix)
        ),
        default=0,
    )
    return (candidate, score) if score >= 0.76 else None


def associate(views, observations, fov, w, d):
    cameras = {
        getattr(pose, "index", i): _camera(pose, shape, fov)
        for i, (pose, shape, _) in enumerate(observations)
    }
    indexed = {}
    for i, view in enumerate(views):
        if view.label in SEATS | DESKS | STORAGE and len(view.evidence) == 1:
            indexed.setdefault((view.frame, view.label), []).append(i)
    anchors = []
    for (frame, label), indices in indexed.items():
        for i in indices:
            fit = _fit(views[i], cameras[frame], w, d)
            if fit is None:
                continue
            candidate, own = fit
            partners = []
            for step in (-2, -1, 1, 2):
                k = (frame + step) % len(observations)
                group = indexed.get((k, label))
                if not group:
                    continue
                boxes = _expected(candidate, views[group[0]].lens, cameras[k])
                if not boxes:
                    continue
                scores = sorted(
                    (
                        (max(_iou(b, views[j].evidence[0].box) for b in boxes), j)
                        for j in group
                    ),
                    reverse=True,
                )
                if scores[0][0] >= 0.58 and (
                    len(scores) == 1 or scores[0][0] - scores[1][0] >= 0.10
                ):
                    partners.append(scores[0])
            if partners:
                anchors.append(
                    (-(own + sum(s for s, _ in partners)), i, candidate, partners)
                )
    used = set()
    merged = {}
    for _, i, v, partners in sorted(anchors):
        if i in used:
            continue
        indices = [j for _, j in partners if j not in used]
        if not indices:
            continue
        used.update([i, *indices])
        merged[i] = replace(
            v,
            solid_fit=True,
            placement="shared_front",
            evidence=tuple(views[j].evidence[0] for j in [i, *indices]),
        )
    return [
        merged.get(i, v) for i, v in enumerate(views) if i not in used or i in merged
    ]
