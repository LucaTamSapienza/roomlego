"""Reconstruct a wide angular outline from consecutive crops on a closed sweep."""

import itertools
from collections import defaultdict
from dataclasses import replace
from math import hypot, pi, radians, remainder
from statistics import median

from geometry import DESKS, SIZES, WIDE_ITEMS, _extent, _overlap, _placement, _project

# A wide desk can be a whole row of identical desks. Keep those separate.
CATEGORIES = WIDE_ITEMS - DESKS


def _cuts(view):
    x0, _, x1, _ = view.evidence[0].box
    return x0 <= 0.02, x1 >= 0.98


def _adjacent(a, b):
    """Test consecutive observations before projecting either on a room wall."""
    a_left, a_right = _cuts(a)
    b_left, b_right = _cuts(b)
    if not (a_right or b_left) or (a_left and not b_left) or (b_right and not a_right):
        return False
    shift = remainder(b.azimuth - a.azimuth, 2 * pi)
    if not -radians(4) < shift < radians(45):
        return False
    widths = [_extent(v.sides) for v in (a, b)]
    heights = [_extent(v.levels) for v in (a, b)]
    if _overlap(a.sides, b.sides, shift) < 0.45 * min(widths):
        return False
    if _overlap(a.levels, b.levels) < max(0.7 * min(heights), 0.4 * max(heights)):
        return False
    # When the same outer edge is visible twice it should stay in place.
    for i, visible in enumerate((not b_left, not a_right)):
        if visible and abs(a.sides[i] - (shift + b.sides[i])) > radians(10):
            return False
    ha, hb = a.evidence[0].hint, b.evidence[0].hint
    # A thin sliver has too little in common with a frame-filling crop
    # for global crop embeddings to be comparable.
    if min(widths) >= 0.5 * max(widths) and ha and hb and ha.vector and hb.vector:
        if len(ha.vector) != len(hb.vector):
            return False
        if sum(x * y for x, y in zip(ha.vector, hb.vector)) < 0.75:
            return False
    return True


def _outline(chain, w, d):
    # Both ends must be observed. An interior frame must span the whole
    # field and link the two ends. Never bridge a missing or ambiguous view.
    if (
        len(chain) < 3
        or _cuts(chain[0]) != (False, True)
        or _cuts(chain[-1]) != (True, False)
    ):
        return None
    if not any(all(_cuts(v)) for v in chain):
        return None
    anchor = max(chain, key=lambda v: v.confidence)
    limits = []
    for side in range(2):
        angles = [
            remainder(v.azimuth + v.sides[side] - anchor.azimuth, 2 * pi)
            for v in chain
            if not _cuts(v)[side]
        ]
        if max(angles) - min(angles) > radians(14):
            return None
        limits.append(median(angles))
    width = limits[1] - limits[0]
    if not radians(30) < width < radians(125):
        return None
    yaw = anchor.azimuth + sum(limits) / 2
    sides = [-width / 2, width / 2]
    wall, offset, span, corner = _project(yaw, sides, w, d, anchor.lens)
    fp, _, _ = _placement(
        anchor.label,
        wall,
        offset,
        span,
        sides,
        anchor.levels,
        (yaw, 0),
        None,
        w,
        d,
        anchor.lens,
    )
    return replace(
        anchor,
        azimuth=yaw,
        sides=sides,
        wall=wall,
        offset=offset,
        span=span,
        corner=corner,
        footprint=fp,
        distance=None,
        clipped=False,
        partial=True,
        cut=0,
        front=None,
        placement="shared_outline",
        evidence=tuple(v.evidence[0] for v in chain),
    )


def _corner(chain, w, d):
    """Fit two touching sections only with independent depth support on both walls."""
    if chain[0].label != "sofa":
        return None
    wall = chain[0].wall
    turns = [v for v in chain if v.wall != wall]
    n = len(chain) - len(turns)
    if (
        n < 3
        or len(turns) < 3
        or chain[n:] != turns
        or any(v.wall != (wall + 1) % 4 for v in turns)
    ):
        return None
    # In local coordinates u follows the first wall clockwise, v the second.
    depth = SIZES[chain[0].label][0]
    half = depth / 2
    length, across = (w, d) if wall % 2 == 0 else (d, w)

    def coordinates(v):
        hint = v.evidence[0].hint
        if not hint or not hint.point or hint.beyond:
            return None
        x, y = hint.point
        return ((x, y), (y, w - x), (w - x, d - y), (d - y, x))[wall]

    points = [coordinates(v) for v in chain]
    if None in points:
        return None
    u, v = zip(*points)

    def spread(values):
        return max(values) - min(values)

    for along, normal in ((u[:n], v[:n]), (v[n:], u[n:])):
        if (
            spread(along) < max(half, 2 * spread(normal))
            or spread(normal) > 0.45 * depth
        ):
            return None
        if any(b < a - 0.15 for a, b in itertools.pairwise(along)):
            return None
    cx, cy = median(u[n:]), median(v[:n])
    if not (half < cx <= length - half and half <= cy < across - half):
        return None
    if not (0 <= cx - max(u[:n]) <= depth and 0 <= min(v[n:]) - cy <= depth):
        return None
    left = max(0, min(u[:n]) - half)
    end = min(across, max(v[n:]) + half)
    if min(cx - left, end - cy) < depth:
        return None

    def section(part, a, b, span):
        anchor = max(part, key=lambda x: x.confidence)
        x, y = ((a, b), (w - b, a), (w - a, d - b), (b, d - a))[wall]
        dx, dy = (depth, span) if anchor.wall % 2 else (span, depth)
        return replace(
            anchor,
            footprint=(x, y, dx, dy),
            span=span,
            offset=(x, y, w - x, d - y)[anchor.wall],
            distance=hypot(x - anchor.lens.x, y - anchor.lens.y),
            cut=0,
            clipped=False,
            partial=True,
            front=None,
            corner=True,
            placement="corner_section",
            evidence=tuple(v.evidence[0] for v in part),
        )

    return [
        section(chain[:n], (left + cx + half) / 2, cy, cx + half - left),
        section(chain[n:], cx, (cy + half + end) / 2, end - cy - half),
    ]


def _paths(following, previous, frame_count):
    """A closed panorama can wrap at frame zero. No forks, cycles or repeated frames."""
    for start in following:
        if previous[start]:
            continue
        path = [start]
        while len(following.get(path[-1], ())) == 1:
            nxt = following[path[-1]][0]
            if len(previous[nxt]) != 1 or len(path) >= frame_count:
                break
            path.append(nxt)
        if following.get(path[-1]):
            continue
        yield path


def associate(views, frame_count, w, d):
    """Unique successor and predecessor, including the last-to-first seam."""
    index = defaultdict(list)
    for i, v in enumerate(views):
        if (
            v.label in CATEGORIES
            and len(v.evidence) == 1
            and not v.solid_fit
            and v.distance is None
            and any(_cuts(v))
        ):
            index[v.frame, v.label].append(i)
    following, previous = defaultdict(list), defaultdict(list)
    for (frame, label), choices in index.items():
        for i in choices:
            for j in index.get(((frame + 1) % frame_count, label), ()):
                if _adjacent(views[i], views[j]):
                    following[i].append(j)
                    previous[j].append(i)
    used, merged = set(), {}
    for path in _paths(following, previous, frame_count):
        chain = [views[k] for k in path]
        joined = _outline(chain, w, d)
        if joined:
            used.update(path)
            merged[path[0]] = _corner(chain, w, d) or [joined]
    return [
        part
        for i, v in enumerate(views)
        for part in merged.get(i, [] if i in used else [v])
    ]


def _matched_pixels(a, b, seam):
    import numpy as np

    correction, pa, pb = seam
    shift = remainder(b.azimuth + radians(correction) - a.azimuth, 2 * pi)
    if _overlap(a.sides, b.sides, shift) < 0.6 * min(_extent(v.sides) for v in (a, b)):
        return False
    if _overlap(a.levels, b.levels) < 0.6 * max(_extent(v.levels) for v in (a, b)):
        return False

    def inside(view, points):
        x0, y0, x1, y1 = view.evidence[0].box
        return (
            (points[:, 0] >= x0)
            & (points[:, 0] <= x1)
            & (points[:, 1] >= y0)
            & (points[:, 1] <= y1)
        )

    left, right = inside(a, pa), inside(b, pb)
    same = left & right
    # Demand mutual support and spatial spread. SIFT can emit multiple
    # descriptors at one location, particularly at high-contrast corners.
    if same.sum() < max(3, 0.6 * max(left.sum(), right.sum())):
        return False
    for v, points in ((a, pa), (b, pb)):
        x0, y0, x1, y1 = v.evidence[0].box
        unique = np.unique(points[same], axis=0)
        if len(unique) < 3 or max(np.ptp(unique, axis=0) / [x1 - x0, y1 - y0]) < 0.25:
            return False
    return True


def shared_features(views, count, seams):
    """Reuse local inliers even when a missing seam prevents global yaw correction."""
    from geometry import SEATS

    index = defaultdict(list)
    for i, v in enumerate(views):
        if (
            v.footprint
            and len(v.evidence) == 1
            and not v.solid_fit
            and v.label not in SEATS | DESKS
            and v.placement != "top"
        ):
            index[v.frame, v.label].append(i)
    following, previous = defaultdict(list), defaultdict(list)
    for (frame, label), candidates in index.items():
        if frame not in seams:
            continue
        for i in candidates:
            for j in index.get(((frame + 1) % count, label), ()):
                a, b = views[i], views[j]
                if a.wall == b.wall and _matched_pixels(a, b, seams[frame]):
                    following[i].append(j)
                    previous[j].append(i)
    # A track may cross the 360° boundary but never include two observations
    # from the same frame. Reject forks rather than selecting one neighbour.
    taken = set()
    merged = {}
    for track in _paths(following, previous, count):
        if len(track) > 4:
            continue
        anchor = min(track)
        merged[anchor] = replace(
            views[anchor], evidence=tuple(views[t].evidence[0] for t in track)
        )
        taken.update(track)
    return [
        merged.get(i, v) for i, v in enumerate(views) if i not in taken or i in merged
    ]
