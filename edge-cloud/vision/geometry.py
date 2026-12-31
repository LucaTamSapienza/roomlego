from dataclasses import dataclass, replace
from itertools import pairwise
from math import atan2, cos, floor, hypot, isfinite, pi, radians, remainder, sin, tan
from statistics import median

import cv2

from positioning import Lens, from_top, lens_position

MIN_SPAN_M = 0.05
FOOTPRINT_IOU_LIMIT = 0.75
CAMERA_HEIGHT_M = 1.45
MAX_FURNITURE = 512


@dataclass(frozen=True)
class VisualHint:
    vote: str | None = None
    margin: float = 0.0
    vector: tuple[float, ...] = ()
    point: tuple[float, float] | None = None
    beyond: bool = False
    scale: float | None = None
    wall_ratio: float | None = None
    background: bool = False


@dataclass(frozen=True)
class Evidence:
    frame: int
    box: tuple[float, float, float, float]
    confidence: float
    label: str
    hint: VisualHint | None


@dataclass(frozen=True)
class Detection:
    label: str
    confidence: float
    box: tuple[float, float, float, float]
    normal_hint: float | None = None
    hint: VisualHint | None = None
    open_passage: bool = False
    # Experimental candidate only. True entries mark measured jambs.
    passage_edges: tuple[bool, bool] | None = None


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


def intersect(theta, width, depth, lens=None):
    dx, dy = sin(theta), -cos(theta)
    if lens is not None:
        x, y, _ = lens
        horizontal = width - x if dx > 0 else x
        vertical = depth - y if dy > 0 else y
        if abs(dx) * vertical <= abs(dy) * horizontal:
            hit = x + dx * vertical / abs(dy)
            return (0, hit) if dy < 0 else (2, width - hit)
        hit = y + dy * horizontal / abs(dx)
        return (1, hit) if dx > 0 else (3, depth - hit)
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
        # Android Pose.roll is atan2(R[6], R[7]). With positive roll
        # the right edge of a portrait JPEG points up in world space.
        horizontal = x * cos(roll) - y * sin(roll)
        vertical = y * cos(roll) + x * sin(roll)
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


def _project(azimuth, sides, width, depth, lens=None):
    wall, _ = intersect(azimuth, width, depth, lens)
    length = width if wall % 2 == 0 else depth
    left, right = (intersect(azimuth + side, width, depth, lens) for side in sides)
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
    placement: str
    cut: int
    front: float | None
    lens: Lens
    height_m: float | None = None
    evidence: tuple[Evidence, ...] = ()
    solid_fit: bool = False
    guided: bool = False
    open_passage: bool = False
    passage_edges: tuple[bool, bool] | None = None


def _placement(label, wall, offset, span, sides, levels, base, plane, w, d, lens=None):
    """Estimate a front edge on the floor or on a conventional work surface."""
    depth, height = SIZES[label]
    length, across = (w, d) if wall % 2 == 0 else (d, w)
    lens = lens or Lens(w / 2, d / 2, CAMERA_HEIGHT_M)
    along, clearance = lens.wall_axes(wall, w, d)
    depth = min(depth, across)
    low, high = WIDTHS.get(label, (depth * 0.6, depth * 1.8))
    angle, elevation = base
    distance = None
    reason = "above_horizon" if plane is not None else "no_support"
    if plane is not None and elevation < 0:
        radius = (lens.height - plane) / -tan(elevation)
        normal = radius * cos(angle - wall * pi / 2)
        lateral = radius * sin(angle - wall * pi / 2)
        apparent_height = radius * (tan(levels[1]) - tan(elevation))
        if not 0.55 <= radius <= 8:
            reason = "out_of_range"
        elif not 0 <= along + lateral <= length or not 0 < normal <= clearance + 0.1:
            reason = "outside_room"
        elif not 0.55 * height <= apparent_height <= 1.75 * height:
            reason = "implausible_height"
        else:
            reason = "floor" if plane == 0 else "support"
            distance = radius
            offset = along + lateral
            span = radius * (sin(sides[1]) - sin(sides[0]))
            # The lowest visible edge is normally the near side of the object.
            inset = clearance - normal - depth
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
    return (x, y, dx, dy), distance, reason


def _base_obscured(det, detections):
    """A foreground box covering most of the lower edge makes it unreliable."""
    x1, y1, x2, y2 = det.box
    for other in detections:
        # A mounted panel behind a desk is background, not a foreground occluder.
        if other.label in WALL_ITEMS or (
            other.label not in SIZES and other.label != "person"
        ):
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
    if abs(view.lens.height - drop - SIZES[view.label][1]) > 0.18:
        return None
    radius = drop / -tan(top)
    span = radius * (sin(view.sides[1]) - sin(view.sides[0]))
    ref_span = median(v.footprint[view.wall % 2 + 2] for v in references)
    # A hidden base must be below the visible part of the box and behind
    # the foreground. Reject excessive extrapolation or different scales.
    if not (
        0.70 * ref_span <= span <= 1.30 * ref_span
        and radius >= min(v.distance for v in references) + SIZES[view.label][0]
        and radius * -tan(view.levels[0]) <= view.lens.height + 0.15
    ):
        return None
    footprint, distance, _ = _placement(
        view.label,
        view.wall,
        view.offset,
        view.span,
        view.sides,
        view.levels,
        (view.azimuth, atan2(-view.lens.height, radius)),
        0,
        w,
        d,
        view.lens,
    )
    if distance is not None:
        return replace(view, footprint=footprint, distance=distance, placement="row")
    return None


# Only an explicitly declared classroom establishes a common desk axis.
# W3 places the back of each seat towards the rear, facing the first shot.
ROW_WIDTHS = {
    "student_desk": 0.75,
    "chair": 0.5,
    "teacher_desk": 1.6,
    "office_chair": 0.6,
}


def _classroom_estimate(view, box, shape, frame, fov, calibration, w, d, blocked):
    label = view.label
    if label not in ROW_WIDTHS and not (label == "desk" and calibration.desk):
        return view
    if abs(frame.roll_deg) > 10 or abs(frame.pitch_deg) > 35:
        return view
    if box[2] - box[0] < 0.025 * shape[1] or box[3] - box[1] < 0.025 * shape[0]:
        return view
    sample = None
    if label in ("student_desk", "desk"):
        sample = calibration.desk
    elif label == "chair":
        sample = calibration.chair
    if sample:
        size = (sample.width_m, sample.depth_m, sample.height_m)
    else:
        size = (ROW_WIDTHS[label], *SIZES[label])
    width, depth, height = size
    if view.lens.height - height < 0.15:
        return view
    center = from_top(
        box,
        shape,
        frame,
        fov,
        size,
        view.lens,
        check=True,
        occluded=blocked,
        rear_backrest=label == "chair",
    )
    if center is None:
        return view
    x, y = map(float, center)
    if not (width / 2 <= x <= w - width / 2 and depth / 2 <= y <= d - depth / 2):
        return view
    wall = 0 if label in ("teacher_desk", "office_chair") else 2
    return replace(
        view,
        footprint=(x, y, width, depth),
        height_m=height,
        span=width,
        offset=x if wall == 0 else w - x,
        wall=wall,
        front=None,
        distance=hypot(x - view.lens.x, y - view.lens.y),
        placement="top",
    )


def _near_edge(box, width, height, margin):
    x1, y1, x2, y2 = box
    return (
        min(x1, width - x2) <= width * margin or min(y1, height - y2) <= height * margin
    )


def _views(observations, fov, w, d, *, margin=0.0, calibration=None):
    for index, (frame, shape, detections) in enumerate(observations):
        height, width = shape[:2]
        lens = (
            lens_position(calibration, frame)
            if calibration
            else Lens(w / 2, d / 2, CAMERA_HEIGHT_M)
        )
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
            wall, offset, span, corner = _project(azimuth, sides, w, d, lens)
            if levels[0] >= levels[1] or sides[0] >= sides[1]:
                continue
            placement = "opening"
            footprint = None
            distance = None
            clipped = box[0] <= 3 or box[2] >= width - 3
            partial = clipped or box[1] <= 3 or box[3] >= height - 3
            if det.label in SIZES:
                # A detector can place a cropped edge slightly inside the JPEG.
                # Abstain from using it to measure range. Only a definite cut
                # (3 px) can authorize a join across neighboring frames.
                near_edge = _near_edge(box, width, height, margin)
                partial = partial or near_edge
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
                if det.label in WALL_ITEMS:
                    placement = "wall_mounted"
                elif box[3] >= height - 3:
                    placement = "bottom_cut"
                elif clipped:
                    placement = "side_cut"
                elif box[1] <= 3:
                    placement = "top_cut"
                elif blocked:
                    placement = "occluded"
                elif near_edge:
                    placement = "near_edge"
                else:
                    placement = None
                base = ray((box[0] + box[2]) / 2, box[3])
                footprint, distance, reason = _placement(
                    det.label,
                    wall,
                    offset,
                    span,
                    sides,
                    levels,
                    base,
                    plane,
                    w,
                    d,
                    lens,
                )
                placement = placement or reason
            elif span < MIN_SPAN_M:
                continue
            cut = int(box[2] >= width - 3) - int(box[0] <= 3)
            front = None
            if (
                cut
                and det.label in WIDE_ITEMS
                and placement == "side_cut"
                and min(box[1], height - box[3]) > max(3, height * margin)
                and not blocked
                and abs(frame.roll_deg) <= 8
            ):
                front = _front_distance(ray, box, wall, lens.height)
            if (
                placement == "bottom_cut"
                and calibration is None
                and det.normal_hint is not None
                and not blocked
            ):
                if cut and det.label in WIDE_ITEMS:
                    front = det.normal_hint
                elif not clipped:
                    cosine = cos(azimuth - wall * pi / 2)
                    if cosine > 0:
                        hint = det.normal_hint / cosine
                        footprint, distance, _ = _placement(
                            det.label,
                            wall,
                            offset,
                            span,
                            sides,
                            levels,
                            (azimuth, atan2(-CAMERA_HEIGHT_M, hint)),
                            0,
                            w,
                            d,
                        )
                        if distance is not None:
                            placement = "depth"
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
                    placement,
                    cut,
                    front,
                    lens,
                    open_passage=getattr(det, "open_passage", False),
                    passage_edges=getattr(det, "passage_edges", None),
                    evidence=(
                        Evidence(
                            getattr(frame, "index", index),
                            (
                                box[0] / width,
                                box[1] / height,
                                box[2] / width,
                                box[3] / height,
                            ),
                            det.confidence,
                            det.label,
                            getattr(det, "hint", None),
                        ),
                    ),
                )
            )
            if calibration and calibration.classroom and footprint is not None:
                observed[-1] = _classroom_estimate(
                    observed[-1], box, shape, frame, fov, calibration, w, d, blocked
                )
        if hidden:
            # Top fits measure the center. The row estimator expects a near foot.
            visible = [
                v
                for v in observed
                if not v.partial and v.distance is not None and v.placement != "top"
            ]
            for i in hidden:
                if observed[i].placement != "top":
                    observed[i] = (
                        _row_position(observed[i], visible, w, d) or observed[i]
                    )
        yield from observed


def _overlap(a, b, shift=0):
    return max(0, min(a[1], b[1] + shift) - max(a[0], b[0] + shift))


def _extent(interval):
    return interval[1] - interval[0]


# A wide object split at the same seam can have two visible lower edges
# but no complete box. Keep this recovery away from repetitive seating.
WIDE_ITEMS = {
    "sofa",
    "bed",
    "desk",
    "teacher_desk",
    "table",
    "bookshelf",
    "wardrobe",
    "cabinet",
    "dresser",
    "counter",
    "piano",
}


def _front_distance(ray, box, wall, height):
    """Distance to a wall-parallel front face, from the lowest visible foot."""
    x1, _, x2, y2 = box
    estimates = []
    for x in (x1, x2):
        bearing, elevation = ray(x, y2)
        if elevation >= 0:
            return None
        estimates.append(height * cos(bearing - wall * pi / 2) / -tan(elevation))
    # The lower edge touches one of the feet. At the opposite end the
    # rectangle can extend below the floor, making the distance too small.
    return max(estimates)


def _shared_front(left, right, w, d):
    if (
        left.frame == right.frame
        or left.wall != right.wall
        or left.label != right.label
        or left.front is None
        or right.front is None
    ):
        return None
    wall = left.wall
    length = w if wall % 2 == 0 else d
    a = remainder(left.azimuth - wall * pi / 2, 2 * pi)
    b = remainder(right.azimuth - wall * pi / 2, 2 * pi)
    start, seam_end = (a + x for x in left.sides)
    seam_start, end = (b + x for x in right.sides)
    if not (-pi / 2 < start < seam_start < seam_end < end < pi / 2):
        return None
    if seam_end - seam_start < max(
        radians(3), 0.2 * min(_extent(left.sides), _extent(right.sides))
    ):
        return None
    along_a, clearance_a = left.lens.wall_axes(wall, w, d)
    along_b, clearance_b = right.lens.wall_axes(wall, w, d)
    # The lens can move between shots when held in front of the body.
    # Compare both fronts relative to the same wall, not to the moving lens.
    gap_a = clearance_a - left.front
    gap_b = clearance_b - right.front
    normal = (left.front + right.front) / 2
    if abs(gap_a - gap_b) > min(0.25, 0.12 * normal):
        return None
    if _overlap(left.levels, right.levels) < 0.7 * max(
        _extent(left.levels), _extent(right.levels)
    ):
        return None
    depth, height = SIZES[left.label]
    if not 0.55 <= normal <= 8 or (gap_a + gap_b) / 2 < depth - 0.1:
        return None
    for v, theta in ((left, a), (right, b)):
        apparent = v.lens.height + v.front * tan(v.levels[1]) / cos(theta)
        if not 0.55 * height <= apparent <= 1.75 * height:
            return None
    edges = [along_a + left.front * tan(start), along_b + right.front * tan(end)]
    offset = sum(edges) / 2
    span = edges[1] - edges[0]
    low, high = WIDTHS[left.label]
    if edges[0] < 0 or edges[1] > length or not low <= span <= high:
        return None
    inset = max(0, (gap_a + gap_b) / 2 - depth)
    x, y, dx, dy = _footprint(wall, offset, span, depth, w, d)
    footprint = (
        x + (0, -inset, 0, inset)[wall],
        y + (inset, 0, -inset, 0)[wall],
        dx,
        dy,
    )
    center = atan2(offset - along_a, left.front)
    return replace(
        left,
        azimuth=wall * pi / 2 + center,
        sides=[start - center, end - center],
        confidence=max(left.confidence, right.confidence),
        distance=hypot(left.front, offset - along_a),
        offset=offset,
        span=span,
        footprint=footprint,
        clipped=False,
        partial=False,
        evidence=left.evidence + right.evidence,
        placement="shared_depth"
        if "bottom_cut" in (left.placement, right.placement)
        else "shared_front",
        cut=0,
        front=None,
    )


def _same_silhouette(left, right):
    """Match only complementary crops, never two fully visible neighbors."""
    if (
        left.frame == right.frame
        or left.label != right.label
        or left.cut == -1
        or right.cut == 1
        or left.placement != "bottom_cut"
        or right.placement != "bottom_cut"
    ):
        return False
    shift = remainder(right.azimuth - left.azimuth, 2 * pi)
    # The right-hand frame must reveal more of the right side, and vice versa.
    if not (
        left.sides[0] < shift + right.sides[0] < left.sides[1] < shift + right.sides[1]
    ):
        return False
    if _overlap(left.sides, right.sides, shift) < radians(3):
        return False
    height = max(_extent(v.levels) for v in (left, right))
    return _overlap(left.levels, right.levels) >= 0.7 * height


def _silhouettes(views, w, d):
    """Two or three adjoining crops may describe one broad object.

    A middle crop may extend a pair only if the object fills its entire
    width. Ambiguous alternatives, cycles and repeating rows stay separate.
    No distance is inferred from appearances alone.
    """
    candidates = [
        i
        for i, v in enumerate(views)
        if v.clipped and v.placement == "bottom_cut" and v.label in WIDE_ITEMS
    ]
    links = {
        i: [j for j in candidates if _same_silhouette(views[i], views[j])]
        for i in candidates
    }
    incoming = [0] * len(views)
    for targets in links.values():
        for j in targets:
            incoming[j] += 1
    used = set()
    for i in candidates:
        # If a detector misses one end of a broad object, a view that
        # fills the frame can start a chain, but never split a longer chain.
        if views[i].cut == -1 or incoming[i] != 0:
            continue
        chain = [i]
        while len(chain) < 3:
            possible = links[chain[-1]]
            if len(possible) != 1:
                break
            (j,) = possible
            if incoming[j] != 1:
                break
            chain.append(j)
            if views[j].cut == -1:
                break
        first, last = views[i], views[chain[-1]]
        if (
            len(chain) < 2
            or links[chain[-1]]
            or (first.cut == 0 and last.cut == 0)
            or len({views[k].frame for k in chain}) != len(chain)
        ):
            continue
        start = first.azimuth + first.sides[0]
        width = remainder(last.azimuth + last.sides[1] - start, 2 * pi)
        if not radians(12) < width < radians(125):
            continue
        azimuth = start + width / 2
        sides = [-width / 2, width / 2]
        wall, offset, span, corner = _project(azimuth, sides, w, d, first.lens)
        fp, _, _ = _placement(
            first.label,
            wall,
            offset,
            span,
            sides,
            first.levels,
            (azimuth, 0),
            None,
            w,
            d,
        )
        used.update(chain)
        yield replace(
            first,
            azimuth=azimuth,
            sides=sides,
            wall=wall,
            offset=offset,
            span=span,
            corner=corner,
            footprint=fp,
            confidence=max(views[k].confidence for k in chain),
            clipped=first.cut == 0 or last.cut == 0,
            cut=-1 if first.cut == 0 else (1 if last.cut == 0 else 0),
            front=None,
            placement="shared_outline",
            evidence=tuple(e for k in chain for e in views[k].evidence),
        )
    for i, view in enumerate(views):
        if i not in used:
            yield view


def _join_fragments(views, w, d):
    yield from _silhouettes(list(_join_fronts(views, w, d)), w, d)


def _join_fronts(views, w, d):
    """Only join mutually unambiguous right-edge / left-edge pairs."""
    pairs = []
    counts = [0] * len(views)
    candidates = [(i, v) for i, v in enumerate(views) if v.front is not None]
    for i, left in candidates:
        if left.cut != 1:
            continue
        for j, right in candidates:
            if right.cut != -1:
                continue
            joined = _shared_front(left, right, w, d)
            if joined is not None:
                pairs.append((i, j, joined))
                counts[i] += 1
                counts[j] += 1
    used = set()
    for i, j, joined in pairs:
        if counts[i] == counts[j] == 1:
            used.update((i, j))
            yield joined
    for i, v in enumerate(views):
        if i not in used:
            yield v


def _similarity(a, b):
    if "corner_section" in (a.placement, b.placement):
        return None
    # A track cannot absorb a second simultaneous observation of a neighbour.
    if (
        a.solid_fit
        or b.solid_fit
        or (a.guided and len(a.evidence) > 1)
        or (b.guided and len(b.evidence) > 1)
        or (a.placement == "top" and len(a.evidence) > 1)
        or (b.placement == "top" and len(b.evidence) > 1)
    ) and not {e.frame for e in a.evidence}.isdisjoint(e.frame for e in b.evidence):
        return None
    alternative = a.label != b.label
    if alternative and not any(
        a.label in family and b.label in family for family in ALTERNATIVES
    ):
        return None
    if a.placement == b.placement == "top" and not alternative:
        if a.frame == b.frame:
            return None
        gap = hypot(a.footprint[0] - b.footprint[0], a.footprint[1] - b.footprint[1])
        limit = min(0.25, 0.55 * min(a.footprint[2:]))
        return (2, 1 - gap / limit) if gap < limit else None
    if a.wall != b.wall and not (
        a.corner or b.corner or "top" in (a.placement, b.placement)
    ):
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
                and (not whole.partial or whole.placement == "top")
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


def _fit_openings(openings, min_span=MIN_SPAN_M):
    # Keep the stronger proposal if both cannot retain the minimum span.
    accepted = []
    for item in sorted(openings, key=lambda it: -it["confidence"]):
        for other in accepted:
            if other["wall_id"] != item["wall_id"]:
                continue
            if round(abs(other["offset_m"] - item["offset_m"]), 4) < min_span:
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


def _suppress_furniture(proposals, groups=None, review=None):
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
        if review is not None and groups:
            _explain(review, item, groups[index])
    return furniture


def _related(a, b):
    # Avoid proposing arbitrary category changes from an ambiguous crop.
    return any(
        {a, b} <= family
        for family in (
            {
                "table",
                "desk",
                "teacher_desk",
                "student_desk",
                "coffee_table",
                "counter",
                "lectern",
                "nightstand",
            },
            {
                "chair",
                "armchair",
                "lecture_seat",
                "office_chair",
                "bench",
                "stool",
                "sofa",
            },
            {
                "cabinet",
                "wardrobe",
                "dresser",
                "bookshelf",
                "bookcase_low",
                "locker",
                "nightstand",
            },
            {"tv", "monitor", "computer"},
            {"blackboard", "whiteboard", "projection_screen"},
        )
    )


def _reference_scale(views):
    scales = {}
    for v in views:
        if v.evidence and (h := v.evidence[0].hint) and h.scale is not None:
            scales[v.frame] = h.scale
    if len(scales) < 3:
        return None, scales
    scale = median(scales.values())
    if median(abs(x / scale - 1) for x in scales.values()) > 0.2:
        return None, scales
    return scale, scales


def _background(views):
    # An uncalibrated frame can see through a doorway. Use scale from
    # other directions for a warning only, never for a metric position.
    scale, scales = _reference_scale(views)
    if scale is None:
        return views
    distant = {}
    for i, v in enumerate(views):
        if not v.evidence or v.distance is not None or v.frame in scales:
            continue
        h = v.evidence[0].hint
        if h and h.wall_ratio is not None and h.wall_ratio * scale > 1.6:
            distant.setdefault(v.frame, []).append(i)
    out = list(views)
    for indices in distant.values():
        # Require corroboration by floor projection from different categories.
        if (
            len(
                {
                    views[i].label
                    for i in indices
                    if views[i].placement == "outside_room"
                }
            )
            < 2
        ):
            continue
        for i in indices:
            v = views[i]
            e = v.evidence[0]
            out[i] = replace(
                v, evidence=(replace(e, hint=replace(e.hint, background=True)),)
            )
    return out


def _explain(review, item, group):
    choices = [(v, e) for v in group if v.label == item["type"] for e in v.evidence]
    if not choices:
        return
    view, source = max(
        choices, key=lambda p: (p[0].distance is not None, p[1].confidence)
    )
    reason = view.placement
    if view.distance is None and source.hint and source.hint.beyond:
        reason = "outside_room"
    if all(e.hint and e.hint.background for _, e in choices):
        reason = "background"
    entry = {"frame": source.frame, "box": list(source.box), "placement": reason}
    if (
        view.guided
        and len(choices) == len(group) == 1
        and view.clipped
        and view.distance is None
        and reason not in ("background", "outside_room", "wall_mounted")
    ):
        entry["placement"] = "isolated_crop"
    if source.label != item["type"] and _related(source.label, item["type"]):
        entry["alternative"] = source.label
    elif (
        source.hint
        and source.hint.vote in SIZES
        and source.hint.vote != source.label
        and _related(source.hint.vote, source.label)
        and source.hint.margin >= 0.01
    ):
        entry["alternative"] = source.hint.vote
    review[item["id"]] = entry


def _consensus(views, w, d):
    # A single crop classification is only a suggestion. Override labels
    # only on a unique complementary pair of similar overlapping fragments
    # when the original detector disagrees with itself across the seam.
    candidates = []
    for i, view in enumerate(views):
        if view.placement != "bottom_cut" or not view.clipped or not view.evidence:
            continue
        hint = view.evidence[0].hint
        if hint and hint.vote in WIDE_ITEMS and hint.vector:
            candidates.append((i, replace(view, label=hint.vote), hint))
    links = []
    for i, left, a in candidates:
        for j, right, b in candidates:
            if views[i].label == views[j].label or not _same_silhouette(left, right):
                continue
            if max(a.margin, b.margin) < 0.02 or len(a.vector) != len(b.vector):
                continue
            if sum(x * y for x, y in zip(a.vector, b.vector)) < 0.8:
                continue
            # Require the actual joining pass to accept this isolated pair.
            if len(list(_silhouettes([left, right], w, d))) != 1:
                continue
            links.append((i, j))
    # The silhouette pass updates the final footprint from the joined sides.
    counts = {}
    for pair in links:
        for i in pair:
            counts[i] = counts.get(i, 0) + 1
    out = list(views)
    for i, j in links:
        if counts[i] == counts[j] == 1:
            vote = views[i].evidence[0].hint.vote
            if any(
                k not in (i, j)
                and other.clipped
                and other.label == vote
                and any(
                    _same_silhouette(replace(views[n], label=vote), other)
                    or _same_silhouette(other, replace(views[n], label=vote))
                    for n in (i, j)
                )
                for k, other in enumerate(views)
            ):
                continue
            for n in (i, j):
                q = out[n]
                out[n] = replace(q, label=q.evidence[0].hint.vote)
    return out


def _surface_position(view, w, d):
    # Preserve valid projective measurements and intentional wall mounts.
    # A median point on an object is a centre proxy, never a measured foot.
    if (
        view.distance is not None
        or view.label in WALL_ITEMS | SURFACE_ITEMS
        or view.footprint is None
    ):
        return view
    if view.placement in ("outside_room", "out_of_range", "implausible_height"):
        return view
    pts = [
        e.hint.point
        for e in view.evidence
        if e.hint and e.hint.point and not e.hint.beyond
    ]
    if not pts or any(e.hint and e.hint.beyond for e in view.evidence):
        return view
    _, _, dx, dy = view.footprint
    # A joined outline may cover a corner or a very long surface. Require
    # compatible depths instead of moving a large object from one sliver.
    if len(pts) * 2 < len(view.evidence):
        return view
    x, y = map(median, zip(*pts))
    if any(hypot(a - x, b - y) > max(dx, dy) * 0.65 for a, b in pts):
        return view
    if not (dx / 2 <= x <= w - dx / 2 and dy / 2 <= y <= d - dy / 2):
        return view
    if hypot(x - view.lens.x, y - view.lens.y) < 0.25:
        return view
    # Positions on the other side of a wall-normal projection are invalid.
    if (y >= view.lens.y, x <= view.lens.x, y <= view.lens.y, x >= view.lens.x)[
        view.wall
    ]:
        return view
    return replace(
        view,
        footprint=(x, y, dx, dy),
        offset=(x, y, w - x, d - y)[view.wall],
        distance=hypot(x - view.lens.x, y - view.lens.y),
        placement="depth",
    )


def fuse(
    meta,
    observations,
    *,
    join_fragments=True,
    margin=0.0,
    review=None,
    reproject=None,
    seams=None,
    guided_openings=False,
):
    w, d = meta.declared_dimensions_m.width, meta.declared_dimensions_m.depth
    geometry = room_geometry(w, d)
    walls = geometry["walls"]
    observations_by_view = list(
        _views(
            observations,
            meta.capture_fov_deg,
            w,
            d,
            margin=margin,
            calibration=getattr(meta, "calibration", None),
        )
    )
    structural = []
    use_tracks = guided_openings and len(observations) == 16
    classroom = getattr(meta, "calibration", None) and meta.calibration.classroom
    check_furniture = use_tracks and not classroom
    passages = []
    candidates = [v for v in observations_by_view if v.passage_edges is not None]
    if candidates:
        observations_by_view = [
            v for v in observations_by_view if v.passage_edges is None
        ]
    if use_tracks:
        from apertures import tracks

        structural = tracks(
            [v for v in observations_by_view if v.placement == "opening"],
            w,
            d,
            passages=passages if check_furniture else None,
        )
        if check_furniture and candidates:
            from passage_recovery import recover

            structural.extend(recover(candidates, structural))
        observations_by_view = [
            v for v in observations_by_view if v.placement != "opening"
        ]
    if check_furniture:
        from guided_furniture import passage_evidence, reconcile

        distant = passage_evidence(observations_by_view, passages)
    if reproject is None:
        reproject = len(observations) == 16
    if reproject and classroom:
        from reprojection import associate

        observations_by_view = associate(
            observations_by_view, observations, meta.capture_fov_deg
        )
    elif reproject and len(observations) == 16:
        from solids import associate

        observations_by_view = associate(
            observations_by_view, observations, meta.capture_fov_deg, w, d
        )
        if join_fragments:
            from long_tracks import associate as link_crops

            observations_by_view = link_crops(
                observations_by_view, len(observations), w, d
            )
    if len(observations) == 16:
        observations_by_view = [replace(v, guided=True) for v in observations_by_view]
    observations_by_view = _background(observations_by_view)
    merged = (
        _join_fragments(_consensus(observations_by_view, w, d), w, d)
        if join_fragments
        else observations_by_view
    )
    views = sorted(
        (_surface_position(v, w, d) for v in merged),
        key=lambda v: (
            v.placement != "top",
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
    if (
        seams
        and reproject
        and join_fragments
        and not classroom
        and len(observations) == 16
    ):
        from long_tracks import shared_features

        views = shared_features(views, len(observations), seams)
    openings, proposals, sources = structural, [], []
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
            estimates = (
                [v for v in group if v.placement == "top" and v.label == label]
                or measured
                or usable
            )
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
                h_m=anchor.height_m or SIZES[label][1],
            )
            proposals.append((item, (item["x_m"], item["y_m"], dx, dy)))
            sources.append(group)
    if check_furniture:
        proposals, sources = reconcile(proposals, sources, distant, seams)
    furniture = _suppress_furniture(proposals, sources, review)
    openings = _fit_openings(
        sorted(openings, key=lambda x: -x["confidence"])[:256],
        0.20 if use_tracks else MIN_SPAN_M,
    )
    counts = {"door": 0, "window": 0}
    for item in openings:
        label = item["type"]
        counts[label] += 1
        prefix = "D" if label == "door" else "WIN"
        item["id"] = f"{prefix}{counts[label]}"
    return geometry, openings, furniture


def room_geometry(w, d):
    corners = [(0, 0), (w, 0), (w, d), (0, d)]
    walls = [
        {"id": f"W{i + 1}", "from": point, "to": corners[(i + 1) % 4]}
        for i, point in enumerate(corners)
    ]
    return {
        "estimation_mode": "assisted",
        "width_m": w,
        "depth_m": d,
        "ceiling_height_m": 2.8,
        "area_m2": round(w * d, 6) or w * d,
        "walls": walls,
    }
