"""Experimental, conservative association of two groups across adjacent views."""

import numpy as np
from reprojection import _camera, _iou


def _transfer(box, rotation):
    x, y, u, v = box
    corners = np.array([[a - 0.5, b - 0.5, 1.0] for a in (x, u) for b in (y, v)])
    xy = corners @ rotation.T
    if xy[:, 2].min() <= 0.05:
        return None
    uv = xy[:, :2] / xy[:, 2:] + 0.5
    left, top = np.maximum(0, uv.min(axis=0))
    right, bottom = np.minimum(1, uv.max(axis=0))
    if min(right - left, bottom - top) < 0.06:
        return None
    return left, top, right, bottom


def associate_general(groups, observations, fov):
    """Match after angular grouping. Never chain groups through an intermediary."""
    groups = list(groups)
    n = len(observations)
    matrices = [_camera(f, shape, fov) for f, shape, _ in observations]
    by_frame = {}
    cooccurrence = []
    for i, (group, _) in enumerate(groups):
        cooccurrence.append({e.frame for v in group for e in v.evidence})
        for v in group:
            if v.footprint and len(v.evidence) == 1 and v.label == group[0].label:
                by_frame.setdefault((v.frame, v.label), []).append((i, v))
    scores = [{} for _ in groups]
    for (frame, label), candidates in by_frame.items():
        for other in ((frame + 1) % n, (frame - 1) % n):
            if (other, label) not in by_frame:
                continue
            transform = matrices[other] @ np.linalg.inv(matrices[frame])
            for i, a in candidates:
                if a.clipped:
                    continue
                expected = _transfer(a.evidence[0].box, transform)
                if expected is None:
                    continue
                for j, b in by_frame[other, label]:
                    if not cooccurrence[i].isdisjoint(cooccurrence[j]):
                        continue
                    score = _iou(expected, b.evidence[0].box)
                    if (
                        a.distance is not None
                        and b.distance is not None
                        and abs(a.distance - b.distance) > 0.35
                    ):
                        continue
                    if score > scores[i].get(j, 0):
                        scores[i][j] = score
                        scores[j][i] = score
    partners = {}
    for i, match in enumerate(scores):
        if not match:
            continue
        top = sorted(match.items(), key=lambda entry: -entry[1])
        if top[0][1] >= 0.60 and (len(top) == 1 or top[0][1] - top[1][1] >= 0.10):
            partners[i] = top[0][0]
    for i, (group, flag) in enumerate(groups):
        j = partners.get(i)
        if j is None or partners.get(j) != i:
            yield group, flag
        elif i < j:
            yield group + groups[j][0], True
