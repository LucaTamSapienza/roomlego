from dataclasses import dataclass, replace
from itertools import pairwise
from math import atan2, cos, floor, hypot, isfinite, pi, radians, remainder, sin, tan
from statistics import median

import cv2

MIN_SPAN_M = 0.05
FOOTPRINT_IOU_LIMIT = 0.75
CAMERA_HEIGHT_M = 1.45
MAX_FURNITURE = 512


@dataclass(frozen=True)
class Detection:
    label: str
    confidence: float
    box: tuple[float, float, float, float]


def opencv(image):
    """Propose rectangular openings from closed contours, using aspect ratio only."""
    height, width = image.shape[:2]
    scale = min(1, 960 / max(height, width))
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
    if scale < 1:
        gray = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA)
    edges = cv2.Canny(cv2.GaussianBlur(gray, (5, 5), 0), 50, 130)
    contours, _ = cv2.findContours(edges, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
    found = []
    for contour in sorted(contours, key=cv2.contourArea, reverse=True)[:30]:
        area = cv2.contourArea(contour)
        if area < gray.size * 0.035:
            break
        polygon = cv2.approxPolyDP(contour, 0.025 * cv2.arcLength(contour, True), True)
        if len(polygon) != 4 or not cv2.isContourConvex(polygon):
            continue
        x, y, w, h = cv2.boundingRect(polygon)
        if area < 0.8 * w * h or not 0.28 <= w / h <= 2.8:
            continue
        label = "door" if w / h < 0.68 and y + h > 0.7 * gray.shape[0] else "window"
        # Fraction of the bounding rectangle covered by the contour, not a probability.
        found.append(
            Detection(
                label,
                area / (w * h),
                (x / scale, y / scale, (x + w) / scale, (y + h) / scale),
            )
        )
    return found


def intersect(theta, width, depth):
    dx, dy = sin(theta), -cos(theta)
    if abs(dx) * depth <= abs(dy) * width:
        x = width / 2 + dx * depth / (2 * abs(dy))
        return (0, x) if dy < 0 else (2, width - x)
    y = depth / 2 + dy * width / (2 * abs(dx))
    return (1, y) if dx > 0 else (3, depth - y)


def _camera(frame, shape, fov):
    height, pixels = shape[:2]
    focal = pixels / (2 * tan(radians(fov / 2)))
    yaw, pitch, roll = map(
        radians, (frame.azimuth_deg, frame.pitch_deg, frame.roll_deg)
    )

    def ray(u, v):
        x = (u - pixels / 2) / focal
        y = (height / 2 - v) / focal
        horizontal = x * cos(roll) + y * sin(roll)
        vertical = y * cos(roll) - x * sin(roll)
        forward = cos(pitch) - vertical * sin(pitch)
        up = sin(pitch) + vertical * cos(pitch)
        return yaw + atan2(horizontal, forward), atan2(up, hypot(horizontal, forward))

    return ray


def _rays(box, ray):
    x1, y1, x2, y2 = box
    u, v = (x1 + x2) / 2, (y1 + y2) / 2
    azimuth, _ = ray(u, v)
    sides = sorted(remainder(ray(x, v)[0] - azimuth, 2 * pi) for x in (x1, x2))
    levels = sorted(ray(u, y)[1] for y in (y1, y2))
    return azimuth, sides, levels


def _project(azimuth, sides, width, depth):
    wall, _ = intersect(azimuth, width, depth)
    length = width if wall % 2 == 0 else depth
    left, right = (intersect(azimuth + side, width, depth) for side in sides)
    start = left[1] if left[0] == wall else 0
    end = right[1] if right[0] == wall else length
    corner = left[0] != wall or right[0] != wall
    # Perspective shifts the projected pixel midpoint in oblique views.
    center = (start + end) / 2
    return (
        wall,
        center,
        max(0, min(end - start, 2 * center, 2 * (length - center))),
        corner,
    )


def project(box, frame, shape, fov, width, depth):
    azimuth, sides, _ = _rays(box, _camera(frame, shape, fov))
    return _project(azimuth, sides, width, depth)


# Conventional depths and heights in metres for the editable furniture footprint.
SIZES = {
    "desk": (0.65, 0.75),
    "chair": (0.5, 0.9),
    "table": (0.8, 0.75),
    "sofa": (0.9, 0.85),
    "bed": (2, 0.55),
    "bookshelf": (0.35, 1.8),
    "cabinet": (0.5, 1.5),
    "student_desk": (0.5, 0.75),
    "lecture_seat": (0.55, 0.9),
    "bench": (0.45, 0.5),
    "lectern": (0.5, 1.15),
    "teacher_desk": (0.75, 0.75),
    "whiteboard": (0.08, 1.2),
    "blackboard": (0.08, 1.2),
    "projection_screen": (0.1, 1.6),
    "monitor": (0.22, 0.45),
    "computer": (0.45, 0.45),
    "stool": (0.4, 0.65),
    "office_chair": (0.65, 1.05),
    "armchair": (0.85, 0.9),
    "coffee_table": (0.55, 0.45),
    "nightstand": (0.4, 0.55),
    "wardrobe": (0.6, 2),
    "dresser": (0.45, 0.9),
    "tv": (0.25, 0.7),
    "fridge": (0.65, 1.8),
    "sink": (0.55, 0.85),
    "oven": (0.6, 0.6),
    "washing_machine": (0.6, 0.85),
    "radiator": (0.15, 0.6),
    "plant": (0.4, 0.9),
    "trash_bin": (0.35, 0.5),
    "floor_lamp": (0.4, 1.6),
    "printer": (0.45, 0.35),
    "locker": (0.45, 1.8),
    "bookcase_low": (0.35, 0.95),
    "piano": (0.65, 1.2),
    "counter": (0.65, 1.05),
    "coat_rack": (0.5, 1.7),
    "water_dispenser": (0.4, 1.1),
}

WALL_ITEMS = {"whiteboard", "blackboard", "projection_screen", "radiator", "tv"}
SURFACE_ITEMS = {"monitor", "computer", "printer"}
SUPPORTS = {
    "desk",
    "student_desk",
    "teacher_desk",
    "table",
    "counter",
    "dresser",
    "nightstand",
}
STORAGE = {
    "cabinet",
    "wardrobe",
    "locker",
    "dresser",
    "bookshelf",
    "bookcase_low",
    "nightstand",
}
SEATS = {"chair", "lecture_seat", "office_chair", "armchair", "stool", "sofa", "bench"}
DESKS = {"desk", "student_desk", "teacher_desk", "table", "coffee_table", "counter"}
ALTERNATIVES = (
    SEATS,
    DESKS,
    STORAGE,
    {"whiteboard", "blackboard", "projection_screen", "tv", "monitor"},
    {"computer", "monitor"},
)

# Bounds on the apparent width, in metres. A box can include part of the
# object's depth, especially in oblique views.
WIDTHS = {
    "chair": (0.35, 0.7),
    "lecture_seat": (0.4, 0.75),
    "office_chair": (0.45, 0.85),
    "stool": (0.3, 0.6),
    "armchair": (0.6, 1.15),
    "sofa": (1.1, 3.2),
    "student_desk": (0.5, 1.4),
    "teacher_desk": (1, 2.4),
    "desk": (0.65, 2.2),
    "table": (0.6, 3),
    "coffee_table": (0.4, 1.5),
    "bed": (0.8, 2.2),
    "monitor": (0.3, 0.85),
    "computer": (0.15, 0.6),
    "printer": (0.25, 0.75),
    "whiteboard": (0.7, 4),
    "blackboard": (0.7, 4),
    "projection_screen": (0.8, 4),
    "tv": (0.45, 2.2),
    "radiator": (0.35, 2),
    "bench": (0.8, 2.5),
    "counter": (0.8, 4),
    "piano": (1, 1.9),
    "wardrobe": (0.6, 3),
    "bookshelf": (0.35, 2.4),
    "bookcase_low": (0.4, 2.4),
    "cabinet": (0.3, 2),
    "dresser": (0.45, 1.7),
    "locker": (0.25, 1.5),
}


def _footprint(wall, offset, span, depth, w, d):
    """Center and axis-aligned dimensions in the room coordinate system."""
    return (
        (offset, depth / 2, span, depth),
        (w - depth / 2, offset, depth, span),
        (w - offset, d - depth / 2, span, depth),
        (depth / 2, d - offset, depth, span),
    )[wall]


def _intersection_area(a, b):
    ax, ay, aw, ah = a
    bx, by, bw, bh = b
    x = min(aw, bw, (aw + bw) / 2 - abs(ax - bx))
    y = min(ah, bh, (ah + bh) / 2 - abs(ay - by))
    return max(0, x) * max(0, y)


def _area(footprint):
    return footprint[2] * footprint[3]


@dataclass(frozen=True)
class _View:
    label: str
    confidence: float
    frame: int
    clipped: bool
    azimuth: float
    sides: list[float]
    levels: list[float]
    wall: int
    offset: float
    span: float
    corner: bool
    footprint: tuple[float, float, float, float] | None
    distance: float | None
    partial: bool


def _placement(label, wall, offset, span, sides, levels, base, plane, w, d):
    """Estimate a front edge on the floor or on a conventional work surface."""
    depth, height = SIZES[label]
    length, across = (w, d) if wall % 2 == 0 else (d, w)
    depth = min(depth, across)
    low, high = WIDTHS.get(label, (depth * 0.6, depth * 1.8))
    angle, elevation = base
    distance = None
    if plane is not None and elevation < 0:
        radius = (CAMERA_HEIGHT_M - plane) / -tan(elevation)
        normal = radius * cos(angle - wall * pi / 2)
        lateral = radius * sin(angle - wall * pi / 2)
        apparent_height = radius * (tan(levels[1]) - tan(elevation))
        if (
            0.55 <= radius <= 8
            and abs(lateral) <= length / 2
            and 0 < normal <= across / 2 + 0.1
            and 0.55 * height <= apparent_height <= 1.75 * height
        ):
            distance = radius
            offset = length / 2 + lateral
            span = radius * (sin(sides[1]) - sin(sides[0]))
            # The lowest visible edge is normally the near side of the object.
            inset = across / 2 - normal - depth
            inset = max(0, min(across - depth, inset))
    if distance is None:
        # A clipped base, a near-horizontal ray or an implausible scale
        # leaves only the wall projection as a positional hint.
        inset = 0
    span = min(length, max(low, min(high, span)))
    offset = max(span / 2, min(length - span / 2, offset))
    x, y, dx, dy = _footprint(wall, offset, span, depth, w, d)
    x += (0, -inset, 0, inset)[wall]
    y += (inset, 0, -inset, 0)[wall]
    return (x, y, dx, dy), distance


def _base_obscured(det, detections):
    """A foreground box covering most of the lower edge makes it unreliable."""
    x1, y1, x2, y2 = det.box
    for other in detections:
        if other.label not in SIZES and other.label != "person":
            continue
        if det.label in SURFACE_ITEMS and other.label in SUPPORTS:
            continue
        left, top, right, bottom = other.box
        if (
            top < y2 < bottom
            and bottom - y2 > 0.12 * (y2 - y1)
            and min(x2, right) - max(x1, left) > 0.5 * (x2 - x1)
        ):
            return True
    return False


def _base_plane(det, detections):
    if det.label in WALL_ITEMS:
        return None
    if det.label not in SURFACE_ITEMS:
        return 0
    x1, _, x2, y2 = det.box
    candidates = set()
    for other in detections:
        if other.label not in SUPPORTS:
            continue
        left, top, right, bottom = other.box
        if left <= (x1 + x2) / 2 <= right and abs(y2 - top) <= 0.35 * (bottom - top):
            candidates.add(SIZES[other.label][1])
    return candidates.pop() if len(candidates) == 1 else None


ROW_ITEMS = {"student_desk", "lecture_seat", "chair", "desk"}


def _row_position(view, visible, w, d):
    """Estimate a hidden base from the tops of matching, visible front-row items.

    In one image of a flat floor, equally high tops share -r * tan(elevation).
    Require a reference in the same direction and check its physical width.
    A full view from another angle always outranks this estimate.
    """
    top = view.levels[1]
    if top >= radians(-3):
        return None
    references = [
        v
        for v in visible
        if v.label == view.label
        and v.wall == view.wall
        and v.levels[1] < top - radians(1)
        and abs(remainder(v.azimuth - view.azimuth, 2 * pi)) < radians(20)
    ]
    if not references:
        return None
    drop = median(-v.distance * tan(v.levels[1]) for v in references)
    if abs(CAMERA_HEIGHT_M - drop - SIZES[view.label][1]) > 0.18:
        return None
    radius = drop / -tan(top)
    span = radius * (sin(view.sides[1]) - sin(view.sides[0]))
    ref_span = median(v.footprint[view.wall % 2 + 2] for v in references)
    # A hidden base must be below the visible part of the box and behind
    # the foreground. Reject excessive extrapolation or different scales.
    if not (
        0.70 * ref_span <= span <= 1.30 * ref_span
        and radius >= min(v.distance for v in references) + SIZES[view.label][0]
        and radius * -tan(view.levels[0]) <= CAMERA_HEIGHT_M + 0.15
    ):
        return None
    footprint, distance = _placement(
        view.label,
        view.wall,
        view.offset,
        view.span,
        view.sides,
        view.levels,
        (view.azimuth, atan2(-CAMERA_HEIGHT_M, radius)),
        0,
        w,
        d,
    )
    if distance is not None:
        return replace(view, footprint=footprint, distance=distance)
    return None


def _views(observations, fov, w, d):
    for index, (frame, shape, detections) in enumerate(observations):
        height, width = shape[:2]
        ray = _camera(frame, shape, fov)
        detections = [
            det
            for det in detections
            if all(map(isfinite, det.box))
            and 0 <= det.confidence <= 1
            and det.box[0] < det.box[2]
            and det.box[1] < det.box[3]
        ]
        observed, hidden = [], []
        for det in detections:
            if det.label not in SIZES and det.label not in ("door", "window"):
                continue
            x1, y1, x2, y2 = det.box
            box = max(0, x1), max(0, y1), min(width, x2), min(height, y2)
            if box[0] >= box[2] or box[1] >= box[3]:
                continue
            azimuth, sides, levels = _rays(box, ray)
            wall, offset, span, corner = _project(azimuth, sides, w, d)
            if levels[0] >= levels[1] or sides[0] >= sides[1]:
                continue
            footprint = None
            distance = None
            clipped = box[0] <= 3 or box[2] >= width - 3
            partial = clipped or box[1] <= 3 or box[3] >= height - 3
            if det.label in SIZES:
                blocked = _base_obscured(det, detections)
                if (
                    not partial
                    and blocked
                    and det.label in ROW_ITEMS
                    and _base_obscured(
                        det, [o for o in detections if o.label == det.label]
                    )
                ):
                    hidden.append(len(observed))
                partial = partial or blocked
                plane = None if partial else _base_plane(det, detections)
                base = ray((box[0] + box[2]) / 2, box[3])
                footprint, distance = _placement(
                    det.label, wall, offset, span, sides, levels, base, plane, w, d
                )
            elif span < MIN_SPAN_M:
                continue
            observed.append(
                _View(
                    det.label,
                    det.confidence,
                    getattr(frame, "index", index),
                    clipped,
                    azimuth,
                    sides,
                    levels,
                    wall,
                    offset,
                    span,
                    corner,
                    footprint,
                    distance,
                    partial,
                )
            )
        if hidden:
            visible = [v for v in observed if not v.partial and v.distance is not None]
            for i in hidden:
                observed[i] = _row_position(observed[i], visible, w, d) or observed[i]
        yield from observed


def _overlap(a, b, shift=0):
    return max(0, min(a[1], b[1] + shift) - max(a[0], b[0] + shift))


def _extent(interval):
    return interval[1] - interval[0]


def _similarity(a, b):
    alternative = a.label != b.label
    if alternative and not any(
        a.label in family and b.label in family for family in ALTERNATIVES
    ):
        return None
    if a.wall != b.wall and not (a.corner or b.corner):
        return None
    shift = remainder(b.azimuth - a.azimuth, 2 * pi)
    horizontal = _overlap(a.sides, b.sides, shift)
    vertical = _overlap(a.levels, b.levels)
    widths = _extent(a.sides), _extent(b.sides)
    heights = _extent(a.levels), _extent(b.levels)
    # A repeated row can share the same bearing and much of its
    # silhouette. Compare the lower edges before matching the boxes.
    if (
        a.footprint is not None
        and not (a.clipped or b.clipped)
        and abs(a.levels[0] - b.levels[0]) > 0.18 * min(heights)
        and (
            min(heights) > 0.65 * max(heights)
            or (a.distance is not None and b.distance is not None)
        )
    ):
        return None
    if a.frame != b.frame and not alternative and a.footprint is not None:
        if a.clipped != b.clipped:
            # One frame can contain just the last sliver of an object.
            fragment, whole = (a, b) if a.clipped else (b, a)
            if (
                whole.distance is not None
                and not whole.partial
                and horizontal >= 0.80 * _extent(fragment.sides)
                and vertical >= 0.80 * max(heights)
                and abs(fragment.levels[0] - whole.levels[0]) <= 0.15 * min(heights)
            ):
                return (0, horizontal / _extent(fragment.sides))
        elif (
            a.distance is not None
            and b.distance is not None
            and not (a.partial or b.partial)
            and abs(shift) <= radians(5)
            and abs(a.distance - b.distance) <= 0.15
            and vertical >= 0.80 * max(heights)
            and min(widths) >= 0.8 * max(widths)
        ):
            # Allow modest compass drift at a seam, while preserving adjacent
            # chairs where the centers are a full seat width apart.
            gap = hypot(
                a.footprint[0] - b.footprint[0], a.footprint[1] - b.footprint[1]
            )
            width = min(a.footprint[a.wall % 2 + 2], b.footprint[b.wall % 2 + 2])
            if gap < min(0.35, 0.65 * width):
                return (0, 1 - gap / width)
    if 2 * horizontal > max(widths) and 2 * vertical > max(heights):
        shared = horizontal * vertical
        iou = shared / (widths[0] * heights[0] + widths[1] * heights[1] - shared)
        if alternative:
            return (0, iou) if iou >= 0.7 else None
        if a.frame != b.frame or iou > 0.5:
            return (1, iou)

    # A footprint is only an estimate. Never use it to erase two objects
    # observed together, or to join unrelated vertical bands.
    if (
        alternative
        or a.frame == b.frame
        or a.footprint is None
        or 2 * vertical <= min(heights)
    ):
        return None
    if (
        a.distance is not None
        and b.distance is not None
        and not (a.partial or b.partial)
    ):
        return None
    fraction = _intersection_area(a.footprint, b.footprint) / min(
        _area(a.footprint), _area(b.footprint)
    )
    if fraction < 0.5 - 1e-12 or not horizontal:
        return None
    # For complete views on one wall require mutual center containment.
    # For fragments or a change of wall the projected centers are biased.
    if a.wall == b.wall and not (a.clipped or b.clipped):
        return (
            (0, fraction)
            if 2 * abs(a.offset - b.offset) <= min(a.span, b.span)
            else None
        )
    if 2 * horizontal <= min(widths):
        return None
    return (0, fraction)


def _groups(views):
    # Match the strongest pairs first. A bridge box must never join two
    # groups whose other members cannot describe the same object.
    matches = set()
    pairs = []
    for i, a in enumerate(views):
        for j in range(i):
            score = _similarity(a, views[j])
            if score:
                rank, overlap = score
                matches.add((j, i))
                pairs.append((-rank, -overlap, j, i))
    groups = [{i} for i in range(len(views))]
    for _, _, i, j in sorted(pairs):
        first, second = groups[i], groups[j]
        if first is second:
            continue
        if all((min(a, b), max(a, b)) in matches for a in first for b in second):
            first.update(second)
            for member in second:
                groups[member] = first
    review = set()
    for rank, _, i, j in pairs:
        # A weaker association or a competing match blocked by another
        # observation warrants review even if the final medians separate.
        if rank == 0 or groups[i] is not groups[j]:
            review.update((i, j))
    for i, group in enumerate(groups):
        if i == min(group):
            yield [views[j] for j in sorted(group)], not group.isdisjoint(review)


def _fit_openings(openings):
    # Keep the stronger proposal if both cannot retain the minimum span.
    accepted = []
    for item in sorted(openings, key=lambda it: -it["confidence"]):
        for other in accepted:
            if other["wall_id"] != item["wall_id"]:
                continue
            if round(abs(other["offset_m"] - item["offset_m"]), 4) < MIN_SPAN_M:
                other["needs_review"] = True
                break
        else:
            accepted.append(item)
    ordered = sorted(accepted, key=lambda it: (it["wall_id"], it["offset_m"]))
    for left, right in pairwise(ordered):
        if left["wall_id"] != right["wall_id"]:
            continue
        gap = right["offset_m"] - left["offset_m"]
        if gap + 1e-9 < (left["width_m"] + right["width_m"]) / 2:
            for item in (left, right):
                item["width_m"] = min(item["width_m"], round(gap, 4))
                item["needs_review"] = True
    return ordered


def _distinct_views(a, b):
    if a.label in SEATS or a.label in DESKS:
        # A shared fallback footprint cannot distinguish seats in different
        # rows. Their angular evidence was already compared during grouping.
        return True
    if a.distance is not None and b.distance is not None:
        return True
    if a.label in STORAGE and a.frame == b.frame and not _overlap(a.levels, b.levels):
        # A tall unit can produce separate detections for its stacked sections.
        return False
    return (
        a.distance is not None
        or b.distance is not None
        or a.frame == b.frame
        or a.partial
        or b.partial
    )


def _weak_conflict(candidate, stronger, evidence):
    """Filter unsupported wall guesses only when two solids compete for space."""
    label, other = candidate["type"], stronger["type"]
    if label in WALL_ITEMS | SURFACE_ITEMS or other in WALL_ITEMS | SURFACE_ITEMS:
        return False
    # Chairs can tuck under tables. Rows can collapse onto a shared wall
    # when the feet are occluded. A projected footprint is not proof of a match.
    if label in SEATS | DESKS and other in SEATS | DESKS:
        return False
    if len({v.frame for v in evidence}) > 1 or any(
        v.distance is not None for v in evidence
    ):
        return False
    score = candidate["confidence"]
    return score < 0.4 and score < 0.75 * stronger["confidence"]


def _suppress_furniture(proposals, groups=None):
    """Keep the strongest indistinguishable footprint, then restore proposal order."""
    retained = []
    ranked = sorted(range(len(proposals)), key=lambda i: -proposals[i][0]["confidence"])
    for index in ranked:
        item, footprint = proposals[index]
        overlaps = []
        for other_index in retained:
            other, other_footprint = proposals[other_index]
            shared = _intersection_area(footprint, other_footprint)
            areas = _area(footprint), _area(other_footprint)
            if shared < 0.5 * min(areas) - 1e-12:
                continue
            iou = shared / (sum(areas) - shared)
            if (
                groups is not None
                and shared >= 0.65 * min(areas)
                and _weak_conflict(item, other, groups[index])
            ):
                other["needs_review"] = True
                break
            if item["type"] != other["type"]:
                overlaps.append(other)
                continue
            distinct = groups is not None and any(
                _distinct_views(left, right)
                for left in groups[index]
                for right in groups[other_index]
            )
            if (
                not distinct
                and item["wall_id"] == other["wall_id"]
                and iou >= FOOTPRINT_IOU_LIMIT - 1e-12
            ):
                other["needs_review"] = True
                break
            overlaps.append(other)
        else:
            retained.append(index)
            for other in overlaps:
                item["needs_review"] = other["needs_review"] = True

    furniture = []
    for index in sorted(retained[:MAX_FURNITURE]):
        item, _ = proposals[index]
        item["id"] = f"F{len(furniture) + 1}"
        item["confidence"] = round(item["confidence"], 4)
        furniture.append(item)
    return furniture


def fuse(meta, observations):
    w, d = meta.declared_dimensions_m.width, meta.declared_dimensions_m.depth
    corners = [(0, 0), (w, 0), (w, d), (0, d)]
    walls = [
        {"id": f"W{i + 1}", "from": point, "to": corners[(i + 1) % 4]}
        for i, point in enumerate(corners)
    ]
    geometry = {
        "estimation_mode": "assisted",
        "width_m": w,
        "depth_m": d,
        "ceiling_height_m": 2.8,
        "area_m2": round(w * d, 6) or w * d,
        "walls": walls,
    }
    views = sorted(
        _views(observations, meta.capture_fov_deg, w, d),
        key=lambda v: (
            v.partial,
            -v.confidence,
            v.label,
            v.wall,
            v.offset,
            v.span,
            v.levels,
            v.frame,
        ),
    )
    openings, proposals, sources = [], [], []
    for group, ambiguous in _groups(views):
        anchor = group[0]
        wall, label = anchor.wall, anchor.label
        length = w if wall % 2 == 0 else d
        usable = [v for v in group if v.wall == wall and v.partial == anchor.partial]
        item = {
            "type": label,
            "wall_id": walls[wall]["id"],
            "confidence": max(v.confidence for v in group),
        }
        if ambiguous or any(v.corner for v in group):
            item["needs_review"] = True
        if label in ("door", "window"):
            offset = round(median(v.offset for v in usable), 4)
            limit = 2 * min(offset, length - offset)
            span = round(median(v.span for v in usable), 4)
            if span > limit + 1e-9:
                span = floor(limit * 10000 + 1e-8) / 10000
            if span < MIN_SPAN_M:
                continue
            item["confidence"] = round(item["confidence"], 4)
            openings.append(dict(item, offset_m=offset, width_m=span, confirmed=False))
        else:
            usable = [v for v in usable if v.label == label]
            measured = [v for v in usable if v.distance is not None]
            estimates = measured or usable
            x, y, dx, dy = (
                median(axis) for axis in zip(*(v.footprint for v in estimates))
            )
            span, depth = (dx, dy) if wall % 2 == 0 else (dy, dx)
            item["needs_review"] = True
            item.update(
                x_m=round(x, 4),
                y_m=round(y, 4),
                w_m=round(span, 4) or span,
                d_m=round(depth, 4) or depth,
                h_m=SIZES[label][1],
            )
            proposals.append((item, (item["x_m"], item["y_m"], dx, dy)))
            sources.append(group)
    furniture = _suppress_furniture(proposals, sources)
    openings = _fit_openings(sorted(openings, key=lambda x: -x["confidence"])[:256])
    counts = {"door": 0, "window": 0}
    for item in openings:
        label = item["type"]
        counts[label] += 1
        prefix = "D" if label == "door" else "WIN"
        item["id"] = f"{prefix}{counts[label]}"
    return geometry, openings, furniture
