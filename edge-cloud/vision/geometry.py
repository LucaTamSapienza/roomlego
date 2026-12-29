from dataclasses import dataclass
from math import atan2, cos, radians, sin, tan
from statistics import median

import cv2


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


def project(box, frame, shape, fov, width, depth):
    x1, y1, x2, y2 = box
    height, pixels = shape[:2]
    focal = pixels / (2 * tan(radians(fov / 2)))
    yaw, pitch, roll = map(
        radians, (frame.azimuth_deg, frame.pitch_deg, frame.roll_deg)
    )

    def ray(u):
        x = (u - pixels / 2) / focal
        y = (height / 2 - (y1 + y2) / 2) / focal
        horizontal = x * cos(roll) + y * sin(roll)
        vertical = y * cos(roll) - x * sin(roll)
        forward = cos(pitch) - vertical * sin(pitch)
        return intersect(yaw + atan2(horizontal, forward), width, depth)

    wall, center = ray((x1 + x2) / 2)
    length = width if wall % 2 == 0 else depth
    left, right = ray(x1), ray(x2)
    start = left[1] if left[0] == wall else 0
    end = right[1] if right[0] == wall else length
    return (
        wall,
        center,
        max(0, min(end - start, 2 * center, 2 * (length - center))),
        left[0] != right[0],
    )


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
        "area_m2": round(w * d, 6),
        "walls": walls,
    }
    groups = []
    for frame, shape, detections in observations:
        for det in detections:
            if det.label == "person":
                continue
            wall, offset, span, corner = project(
                det.box, frame, shape, meta.capture_fov_deg, w, d
            )
            if span < 0.05:
                continue
            for group in groups:
                if (
                    group["wall"] == wall
                    and group["label"] == det.label
                    and abs(median(group["offsets"]) - offset) <= min(0.3, span / 2)
                ):
                    break
            else:
                group = {
                    "wall": wall,
                    "label": det.label,
                    "offsets": [],
                    "spans": [],
                    "scores": [],
                    "corner": False,
                }
                groups.append(group)
            group["offsets"].append(offset)
            group["spans"].append(span)
            group["scores"].append(det.confidence)
            group["corner"] |= corner

    openings, furniture = [], []
    counts = {"door": 0, "window": 0}
    for group in groups:
        wall, label = group["wall"], group["label"]
        length = w if wall % 2 == 0 else d
        offset = round(median(group["offsets"]), 4)
        span = round(min(median(group["spans"]), 2 * offset, 2 * (length - offset)), 4)
        item = {
            "type": label,
            "wall_id": walls[wall]["id"],
            "confidence": round(max(group["scores"]), 4),
        }
        if group["corner"]:
            item["needs_review"] = True
        if label in counts:
            counts[label] += 1
            prefix = "D" if label == "door" else "WIN"
            openings.append(
                dict(
                    item,
                    id=f"{prefix}{counts[label]}",
                    offset_m=offset,
                    width_m=span,
                    confirmed=False,
                )
            )
        else:
            depth, height = SIZES[label]
            depth = min(depth, d if wall % 2 == 0 else w)
            x, y = [
                (offset, depth / 2),
                (w - depth / 2, offset),
                (w - offset, d - depth / 2),
                (depth / 2, d - offset),
            ][wall]
            furniture.append(
                dict(
                    item,
                    id=f"F{len(furniture) + 1}",
                    x_m=round(x, 4),
                    y_m=round(y, 4),
                    w_m=span,
                    d_m=depth,
                    h_m=height,
                )
            )
    return geometry, openings, furniture
