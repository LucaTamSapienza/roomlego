"""Local consistency checks for the ordinary 16-frame quality sweep."""

from collections import defaultdict
from math import hypot, pi, radians, remainder

from apertures import inside_passage
from geometry import (
    STORAGE,
    _area,
    _extent,
    _intersection_area,
    _overlap,
    _reference_scale,
)
from long_tracks import _matched_pixels


def _key(evidence):
    # Background warnings can replace the hint after association.
    return evidence.frame, evidence.box, evidence.label


def passage_evidence(views, passages):
    """Compare raw boxes in the same JPEG, before any cross-view joins."""
    if not passages:
        return {}
    doors = defaultdict(list)
    for passage in passages:
        doors[passage.frame].append(passage.evidence[0].box)
    scale, _ = _reference_scale(views)
    distant = {}
    for view in views:
        e = view.evidence[0]
        hint = e.hint
        if not hint or hint.point or view.distance is not None:
            continue
        if not any(inside_passage(e.box, box) for box in doors[view.frame]):
            continue
        # A visible foot beyond the wall and a calibrated depth outlier
        # corroborate each other. A borrowed scale needs a second view.
        outside = view.placement == "outside_room"
        if hint.beyond:
            distant[_key(e)] = outside
        elif outside and scale and hint.wall_ratio and hint.wall_ratio * scale > 1.6:
            distant[_key(e)] = False
    return distant


def _behind_passage(group, distant):
    if not distant or any(v.distance is not None for v in group):
        return False
    evidence = [e for v in group for e in v.evidence]
    if not evidence or not all(_key(e) in distant for e in evidence):
        return False
    return (
        any(distant[_key(e)] for e in evidence) or len({e.frame for e in evidence}) > 1
    )


def _same_crop(a, b, seams):
    if len(a.evidence) != 1 or len(b.evidence) != 1:
        return False
    if a.placement == "corner_section" or b.placement == "corner_section":
        return False
    if (
        a.distance is not None
        and b.distance is not None
        and hypot(a.footprint[0] - b.footprint[0], a.footprint[1] - b.footprint[1])
        > 0.2
    ):
        return False
    shift = remainder(b.azimuth - a.azimuth, 2 * pi)
    widths = _extent(a.sides), _extent(b.sides)
    heights = _extent(a.levels), _extent(b.levels)
    if (
        abs(shift) > radians(8)
        or _overlap(a.levels, b.levels) < 0.7 * max(heights)
        or abs(a.levels[0] - b.levels[0]) > 0.15 * min(heights)
        or _overlap(a.sides, b.sides, shift) < 0.4 * max(widths)
    ):
        return False
    left, right = a.evidence[0].hint, b.evidence[0].hint
    if a.label != b.label:
        # A screen on a cabinet or a chair under a table can share both
        # the same plan area and the same image region.
        if not {a.label, b.label} <= STORAGE or not left or not right:
            return False
        if left.vote != right.vote or left.vote not in (a.label, b.label):
            return False
        if max(left.margin, right.margin) < 0.02:
            return False
    if left and right and left.vector and len(left.vector) == len(right.vector):
        similarity = sum(x * y for x, y in zip(left.vector, right.vector))
        if similarity >= 0.92:
            return True
        if similarity < 0.75:
            return False
    if not seams or a.label != b.label:
        return False
    if (b.frame + 1) % 16 == a.frame:
        a, b = b, a
    return (
        (a.frame + 1) % 16 == b.frame
        and a.frame in seams
        and _matched_pixels(a, b, seams[a.frame])
    )


def reconcile(proposals, sources, distant, seams):
    """Resolve isolated pairs before allocating IDs and picking review crops."""
    frames = [{e.frame for v in group for e in v.evidence} for group in sources]
    discarded = {
        i for i, group in enumerate(sources) if _behind_passage(group, distant)
    }
    matches = defaultdict(set)
    for i, (_, a) in enumerate(proposals):
        if i in discarded:
            continue
        for j in range(i):
            if j in discarded or not frames[i].isdisjoint(frames[j]):
                continue
            b = proposals[j][1]
            if _intersection_area(a, b) < 0.65 * min(_area(a), _area(b)):
                continue
            if any(_same_crop(x, y, seams) for x in sources[i] for y in sources[j]):
                matches[i].add(j)
                matches[j].add(i)

    def rank(i):
        return (
            len(frames[i]),
            any(v.distance is not None for v in sources[i]),
            any(not v.partial for v in sources[i]),
            proposals[i][0]["confidence"],
        )

    # A fork can represent two genuine neighbours competing for a third
    # observation. Leave the entire fork editable.
    for i, candidates in matches.items():
        if len(candidates) != 1:
            continue
        j = next(iter(candidates))
        if len(matches[j]) == 1 and rank(i) < rank(j):
            discarded.add(i)
    kept = [i for i in range(len(proposals)) if i not in discarded]
    return [proposals[i] for i in kept], [sources[i] for i in kept]
