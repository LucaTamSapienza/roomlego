from dataclasses import dataclass
from itertools import pairwise
from math import atan2, cos, floor, hypot, isfinite, pi, radians, remainder, sin, tan
from statistics import median

import cv2

MIN_SPAN_M = 0.05
FOOTPRINT_IOU_LIMIT = 0.75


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


def _rays(box, frame, shape, fov):
    x1, y1, x2, y2 = box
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

    u, v = (x1 + x2) / 2, (y1 + y2) / 2
    azimuth, _ = ray(u, v)
    sides = sorted(remainder(ray(x, v)[0] - azimuth, 2 * pi) for x in (x1, x2))
    levels = sorted(ray(u, y)[1] for y in (y1, y2))
    return azimuth, sides, levels


def _project(azimuth, sides, width, depth):
    wall, center = intersect(azimuth, width, depth)
    length = width if wall % 2 == 0 else depth
    left, right = (intersect(azimuth + side, width, depth) for side in sides)
    start = left[1] if left[0] == wall else 0
    end = right[1] if right[0] == wall else length
    corner = left[0] != wall or right[0] != wall
    if corner:
        # Keep the visible segment even when the central ray hits the vertex.
        center = (start + end) / 2
    return (
        wall,
        center,
        max(0, min(end - start, 2 * center, 2 * (length - center))),
        corner,
    )


def project(box, frame, shape, fov, width, depth):
    azimuth, sides, _ = _rays(box, frame, shape, fov)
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


def _views(observations, fov, w, d):
    for index, (frame, shape, detections) in enumerate(observations):
        height, width = shape[:2]
        for det in detections:
            if det.label == "person" or not all(map(isfinite, det.box)):
                continue
            x1, y1, x2, y2 = det.box
            box = max(0, x1), max(0, y1), min(width, x2), min(height, y2)
            if box[0] >= box[2] or box[1] >= box[3]:
                continue
            azimuth, sides, levels = _rays(box, frame, shape, fov)
            wall, offset, span, corner = _project(azimuth, sides, w, d)
            if span < MIN_SPAN_M or levels[0] >= levels[1] or sides[0] >= sides[1]:
                continue
            footprint = None
            if det.label in SIZES:
                depth = min(SIZES[det.label][0], d if wall % 2 == 0 else w)
                footprint = _footprint(wall, offset, span, depth, w, d)
            yield _View(
                det.label,
                det.confidence,
                getattr(frame, "index", index),
                box[0] == 0 or box[2] == width,
                azimuth,
                sides,
                levels,
                wall,
                offset,
                span,
                corner,
                footprint,
            )


def _overlap(a, b, shift=0):
    return max(0, min(a[1], b[1] + shift) - max(a[0], b[0] + shift))


def _extent(interval):
    return interval[1] - interval[0]


def _similarity(a, b):
    if a.label != b.label or (a.wall != b.wall and not (a.corner or b.corner)):
        return None
    shift = remainder(b.azimuth - a.azimuth, 2 * pi)
    horizontal = _overlap(a.sides, b.sides, shift)
    vertical = _overlap(a.levels, b.levels)
    widths = _extent(a.sides), _extent(b.sides)
    heights = _extent(a.levels), _extent(b.levels)
    if 2 * horizontal > max(widths) and 2 * vertical > max(heights):
        shared = horizontal * vertical
        iou = shared / (widths[0] * heights[0] + widths[1] * heights[1] - shared)
        if a.frame != b.frame or iou > 0.5:
            return (1, iou)

    # A footprint is only an estimate. Never use it to erase two objects
    # observed together, or to join unrelated vertical bands.
    if a.frame == b.frame or a.footprint is None or 2 * vertical <= min(heights):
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


def _suppress_furniture(proposals):
    """Keep the strongest indistinguishable footprint, then restore proposal order."""
    retained = []
    ranked = sorted(range(len(proposals)), key=lambda i: -proposals[i][0]["confidence"])
    for index in ranked:
        item, footprint = proposals[index]
        overlaps = []
        for other_index in retained:
            other, other_footprint = proposals[other_index]
            if item["type"] != other["type"]:
                continue
            shared = _intersection_area(footprint, other_footprint)
            areas = _area(footprint), _area(other_footprint)
            if shared < 0.5 * min(areas) - 1e-12:
                continue
            iou = shared / (sum(areas) - shared)
            if (
                item["wall_id"] == other["wall_id"]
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
    for index in sorted(retained):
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
            v.clipped,
            -v.confidence,
            v.label,
            v.wall,
            v.offset,
            v.span,
            v.frame,
        ),
    )
    openings, proposals = [], []
    for group, ambiguous in _groups(views):
        anchor = group[0]
        wall, label = anchor.wall, anchor.label
        length = w if wall % 2 == 0 else d
        usable = [v for v in group if v.wall == wall and v.clipped == anchor.clipped]
        offset = round(median(v.offset for v in usable), 4)
        limit = 2 * min(offset, length - offset)
        span = round(median(v.span for v in usable), 4)
        if span > limit + 1e-9:
            span = floor(limit * 10000 + 1e-8) / 10000
        if span < MIN_SPAN_M:
            continue
        item = {
            "type": label,
            "wall_id": walls[wall]["id"],
            "confidence": max(v.confidence for v in group),
        }
        if ambiguous or any(v.corner for v in group):
            item["needs_review"] = True
        if label in ("door", "window"):
            item["confidence"] = round(item["confidence"], 4)
            openings.append(dict(item, offset_m=offset, width_m=span, confirmed=False))
        else:
            depth, height = SIZES[label]
            depth = min(depth, d if wall % 2 == 0 else w)
            x, y, dx, dy = _footprint(wall, offset, span, depth, w, d)
            item.update(
                x_m=round(x, 4), y_m=round(y, 4), w_m=span, d_m=depth, h_m=height
            )
            proposals.append((item, (item["x_m"], item["y_m"], dx, dy)))
    furniture = _suppress_furniture(proposals)
    openings = _fit_openings(openings)
    counts = {"door": 0, "window": 0}
    for item in openings:
        label = item["type"]
        counts[label] += 1
        prefix = "D" if label == "door" else "WIN"
        item["id"] = f"{prefix}{counts[label]}"
    return geometry, openings, furniture
