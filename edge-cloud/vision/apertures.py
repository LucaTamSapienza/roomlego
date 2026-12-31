"""Guided openings. Compete against wall decor, then link partial angular views."""

from collections import Counter
from dataclasses import replace
from math import floor, pi, radians, remainder
from statistics import median

from geometry import _extent, _overlap, _project

PROMPTS = (
    "open doorway",
    "closed door",
    "window frame",
    "open passage to another room",
    "mirror",
    "picture frame",
    "painting",
    "wall",
    "furniture",
    "door frame",
)
PORTALS = {"open doorway", "closed door", "open passage to another room"}
PASSAGES = PORTALS - {"closed door"}
DECOR = {"mirror", "picture frame", "painting"}
OPENINGS = {"door", "window"}


def area(box):
    return (box[2] - box[0]) * (box[3] - box[1])


def intersection(a, b):
    return max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(
        0, min(a[3], b[3]) - max(a[1], b[1])
    )


def inside_passage(box, passage):
    return intersection(box, passage) >= 0.9 * area(box) and area(box) < 0.65 * area(
        passage
    )


def refine(detections, extra, shape):
    """Use a separate vocabulary. Do not equate any rectangular frame with a window."""
    h, w = shape[:2]
    fixtures = [o for o in extra if o.label in DECOR]
    candidates = [o for o in detections if o.label in OPENINGS]
    candidates.extend(
        replace(o, label="door" if o.label in PORTALS else "window")
        for o in extra
        if o.label in PORTALS or o.label == "window frame"
    )
    # A door leaf and the gap beside it can trigger both "door" and
    # "passage". A narrow overlapping strip is not a second doorway.
    accepted = []
    for o in sorted(candidates, key=lambda d: -d.confidence):
        x, y, r, b = o.box
        if not (x < r and y < b):
            continue
        if o.label == "door":
            # Broad passage prompts also activate on the entire image.
            if (r - x) > 0.9 * w or b - y < 0.30 * h or b < 0.34 * h:
                continue
            # The generic detector often wins the confidence comparison.
            # Keep the open/closed distinction only as local evidence.
            votes = {
                e.label
                for e in extra
                if e.label in PORTALS
                and intersection(o.box, e.box) >= 0.75 * max(area(o.box), area(e.box))
                and e.confidence >= 0.25
            }
            o = replace(o, open_passage=bool(votes) and votes <= PASSAGES)
        elif (y < 0.02 * h and b < 0.18 * h) or b - y < 0.06 * h:
            continue
        if any(
            intersection(o.box, e.box) > 0.70 * max(area(o.box), area(e.box))
            and e.confidence >= 0.8 * o.confidence
            for e in fixtures
        ):
            continue
        if any(
            a.label == o.label
            and intersection(o.box, a.box) > 0.68 * min(area(o.box), area(a.box))
            for a in accepted
        ):
            continue
        if o.label == "door" and any(
            a.label == "door"
            and a.confidence > 1.5 * o.confidence
            and abs(a.box[1] - y) < 0.12 * h
            and abs(a.box[3] - b) < 0.12 * h
            and intersection(a.box, o.box) > 0
            and r - x < 0.8 * (a.box[2] - a.box[0])
            for a in accepted
        ):
            continue
        accepted.append(o)
    doors = [o for o in accepted if o.label == "door"]
    return [
        o
        for o in accepted
        if o.label != "window"
        or not any(
            intersection(o.box, d.box) > 0.8 * area(o.box)
            and area(o.box) < 0.55 * area(d.box)
            for d in doors
        )
    ]


def cut(v, side):
    box = v.evidence[0].box
    return box[0] < 0.025 if side == 0 else box[2] > 0.975


def edges(v, origin):
    delta = remainder(v.azimuth - origin, 2 * pi)
    return v.sides[0] + delta, v.sides[1] + delta


def compatible(a, b):
    if a.frame == b.frame:
        return False
    if _overlap(a.levels, b.levels) < 0.55 * max(_extent(a.levels), _extent(b.levels)):
        return False
    x, y = edges(b, a.azimuth)
    left, right = a.sides
    shared = min(right, y) - max(left, x)
    narrow = min(right - left, y - x)
    # A thin sliver near the image margin may miss the full box by
    # a few degrees. Require the cropped side to face the full view.
    complementary = (
        (cut(a, 1) and x >= left and y >= right)
        or (cut(a, 0) and x <= left and y <= right)
        or (cut(b, 1) and left >= x and right >= y)
        or (cut(b, 0) and left <= x and right <= y)
    )
    if shared < 0.5 * narrow and (shared < -radians(2) or not complementary):
        return False
    # Distinct uncut jambs matter even if a large box bridges two doors.
    for i, edge in enumerate((x, y)):
        if not cut(a, i) and not cut(b, i) and abs(edge - a.sides[i]) > radians(7):
            return False
    return True


def tracks(views, width, depth, *, passages=None):
    groups = []
    for v in sorted(
        views, key=lambda a: (cut(a, 0) or cut(a, 1), -_extent(a.sides), -a.confidence)
    ):
        choices = [
            group
            for group in groups
            if compatible(group[0], v) and all(t.frame != v.frame for t in group)
        ]
        if len(choices) == 1:
            choices[0].append(v)
        elif not choices:
            groups.append([v])
    estimates = []
    for group in groups:
        anchor = group[0]
        if len(group) == 1:
            _, top, _, bottom = anchor.evidence[0].box
            tall = (
                anchor.label == "door"
                and bottom - top >= 0.5
                and 0.1 < top < 0.35
                and bottom < 0.96
            )
            if (anchor.confidence < 0.25 and not tall) or (
                anchor.label == "door"
                and _extent(anchor.sides) > radians(45)
                and bottom > 0.98
            ):
                continue
        votes = Counter()
        for v in group:
            votes[v.label] += v.confidence * (0.5 if cut(v, 0) or cut(v, 1) else 1)
        label = votes.most_common(1)[0][0]
        bounds = []
        for i in (0, 1):
            values = [edges(v, anchor.azimuth)[i] for v in group if not cut(v, i)]
            bounds.append(median(values) if values else anchor.sides[i])
        if bounds[1] <= bounds[0]:
            continue
        center = sum(bounds) / 2
        wall, offset, span, corner = _project(
            anchor.azimuth + center,
            [t - center for t in bounds],
            width,
            depth,
            anchor.lens,
        )
        # Round center first, then bound the width in the same precision
        # as the API. Rounding both independently can cross a wall endpoint.
        length = width if wall % 2 == 0 else depth
        offset = round(offset, 4)
        limit = 2 * min(offset, length - offset)
        span = min(round(span, 4), floor(limit * 10000 + 1e-8) / 10000)
        if span < 0.20:
            continue
        if (
            passages is not None
            and label == "door"
            and len(votes) == 1
            and not corner
            and any(v.open_passage and not v.clipped for v in group)
        ):
            passages.extend(v for v in group if v.open_passage)
        # Several partial views can agree on the bearing while every
        # image cuts off the lintel or the sill. Keep these for review.
        vertically_complete = any(
            v.evidence[0].box[1] > 0.025 and v.evidence[0].box[3] < 0.975
            for v in group
            if v.label == label
        )
        estimates.append(
            {
                "type": label,
                "wall_id": f"W{wall + 1}",
                "offset_m": offset,
                "width_m": span,
                "confidence": round(
                    max(v.confidence for v in group if v.label == label), 4
                ),
                "confirmed": False,
                "needs_review": len(group) < 2
                or not vertically_complete
                or corner
                or len(votes) > 1
                or any(cut(anchor, i) for i in (0, 1)),
            }
        )
    return estimates
