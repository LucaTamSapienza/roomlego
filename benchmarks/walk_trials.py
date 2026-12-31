"""Paired, synthetic 16-frame room trials. See results/walk/protocol.md for the protocol."""

import argparse
import csv
import sys
from dataclasses import dataclass, replace
from itertools import combinations
from math import cos, hypot, pi, radians, sin, tan
from statistics import mean
from types import SimpleNamespace

import geometry
import numpy as np
import walk_contract
from scipy.optimize import linear_sum_assignment

SEEDS = {"validation": range(19000, 19024), "test": range(19100, 19164)}
FAMILIES = ("living", "classroom_office", "bedroom", "corridor")
METHODS = ("center", "walk", "static", "paired", "halves", "inward", "short", "extra")
SHAPE = (1200, 900, 3)
FOV = 54.0
STEP = 5
LIMIT = 0.30
# Independent furniture dimensions (width, depth, height), in metres.
CATALOG = {
    "sofa": (2.12, 0.91, 0.88),
    "armchair": (0.82, 0.84, 0.95),
    "coffee_table": (1.03, 0.58, 0.43),
    "bookshelf": (1.00, 0.34, 1.94),
    "cabinet": (1.25, 0.48, 1.24),
    "table": (1.44, 0.78, 0.76),
    "chair": (0.46, 0.49, 0.85),
    "office_chair": (0.58, 0.61, 1.07),
    "desk": (1.36, 0.72, 0.75),
    "student_desk": (0.82, 0.56, 0.74),
    "teacher_desk": (1.48, 0.69, 0.79),
    "bed": (1.55, 2.03, 0.59),
    "nightstand": (0.46, 0.39, 0.51),
    "wardrobe": (1.66, 0.64, 2.12),
    "dresser": (1.02, 0.50, 0.89),
    "bench": (1.32, 0.43, 0.49),
    "locker": (0.72, 0.47, 1.84),
    "plant": (0.42, 0.41, 1.12),
    "trash_bin": (0.33, 0.34, 0.56),
    "coat_rack": (0.48, 0.48, 1.73),
}
CONFUSIONS = (
    ("sofa", "armchair", "bench"),
    ("chair", "office_chair", "lecture_seat"),
    ("desk", "student_desk", "teacher_desk", "table"),
    ("wardrobe", "cabinet", "bookshelf", "locker", "dresser"),
    ("nightstand", "coffee_table", "stool"),
    ("plant", "coat_rack", "floor_lamp", "trash_bin"),
    ("window", "door"),
)


@dataclass(frozen=True)
class Solid:
    label: str
    x: float
    y: float
    w: float
    d: float
    h: float
    angle: float = 0.0  # clockwise, radians in plan coordinates
    bottom: float = 0.0
    wall: int = 0  # 1..4 only for openings

    @property
    def extent(self):
        c, s = abs(cos(self.angle)), abs(sin(self.angle))
        return self.w * c + self.d * s, self.w * s + self.d * c


@dataclass(frozen=True)
class Room:
    seed: int
    family: str
    layout: str
    width: float
    depth: float
    items: tuple[Solid, ...]


def intersection(a, b):
    """Intersection of two axis-aligned footprints in square metres."""
    ax, ay = a.extent
    bx, by = b.extent
    dx = min(ax, bx, (ax + bx) / 2 - abs(a.x - b.x))
    dy = min(ay, by, (ay + by) / 2 - abs(a.y - b.y))
    return max(0, dx) * max(0, dy)


def rotate(item, width, depth, turns):
    """Rotate a local layout clockwise, including its openings."""
    x, y = item.x, item.y
    for _ in range(turns):
        x, y = depth - y, x
        width, depth = depth, width
    wall = (item.wall - 1 + turns) % 4 + 1 if item.wall else 0
    return replace(item, x=x, y=y, angle=item.angle + turns * pi / 2, wall=wall)


def dimensions(rng, family, layout):
    limits = {
        "living": (5.5, 8.4, 4.2, 5.9),
        "classroom_office": (7.4, 11.6, 5.6, 8.1),
        "bedroom": (4.6, 6.7, 3.7, 5.0),
        "corridor": (6.0, 10.5, 1.85, 2.65),
    }
    a, b, c, d = limits[family]
    width, depth = rng.uniform(a, b), rng.uniform(c, d)
    if layout == "elongated":
        width *= 1.55
        depth *= 0.88
    elif layout == "square":
        width = depth * rng.uniform(1, 1.07)
        if family == "corridor":
            width = depth = rng.uniform(3.2, 4.1)
    return round(max(width, depth), 3), round(min(width, depth), 3)


def generate(seed):
    """Construct a plan in long-axis coordinates, then rotate the whole room."""
    rng = np.random.default_rng(seed)
    family = FAMILIES[seed % 4]
    layout = "ordinary"
    if seed in SEEDS["test"]:
        layout = ("ordinary", "elongated", "square", "offset", "oblique")[
            (seed - 19100) // 4 % 5
        ]
    width, depth = dimensions(rng, family, layout)
    items = []
    # Reserve the entire walking strip and a margin for the observer.
    reserved = [
        Solid("", width / 2, depth / 2, 0.42 * width + 0.64, 0.16 * depth + 0.64, 0)
    ]
    for wall in (4, 2):
        if wall == 2 and family != "corridor" and rng.random() < 0.7:
            continue
        x = 0 if wall == 4 else width
        span = rng.uniform(0.76, 1.12)
        y = rng.uniform(span / 2 + 0.12, depth - span / 2 - 0.12)
        items.append(
            Solid("door", x, y, span, 0.02, rng.uniform(1.95, 2.22), pi / 2, wall=wall)
        )
        reserved.append(Solid("", x, y, 1.8, span + 0.16, 0))

    for wall in (1, 3):
        if wall == 3 and rng.random() < 0.55:
            continue
        y = 0 if wall == 1 else depth
        count = rng.integers(1, 4) if width > 7 else 1
        segment = width / count
        for slot in range(count):
            span = rng.uniform(0.85, min(2.35, segment - 0.4))
            x = slot * segment + rng.uniform(span / 2 + 0.1, segment - span / 2 - 0.1)
            sill = rng.uniform(0.74, 1.19)
            items.append(
                Solid(
                    "window",
                    x,
                    y,
                    span,
                    0.02,
                    rng.uniform(0.87, 1.42),
                    bottom=sill,
                    wall=wall,
                )
            )

    def put(label, x, y, angle=0, size=None):
        w, d, h = (
            size if size is not None else rng.uniform(0.87, 1.14, 3) * CATALOG[label]
        )
        if layout == "oblique":
            angle += radians(rng.choice([-1, 1]) * rng.uniform(12, 32))
        item = Solid(label, x, y, w, d, h, angle)
        dx, dy = item.extent
        if not (dx / 2 <= x <= width - dx / 2 and dy / 2 <= y <= depth - dy / 2):
            return False
        if any(intersection(item, other) > 0 for other in reserved):
            return False
        if any(intersection(item, other) > 0 for other in items if not other.wall):
            return False
        items.append(item)
        return True

    def along_wall(label, sides=(0, 1, 2, 3)):
        size = rng.uniform(0.87, 1.14, 3) * CATALOG[label]
        if label == "bed":
            size[0] = rng.choice([0.95, 1.36, 1.62, 1.85])
        for _ in range(60):
            side = rng.choice(sides)
            if layout == "offset" and rng.random() < 0.8:
                side = rng.choice([0, 3])
            length = width if side % 2 == 0 else depth
            if length < size[0] + 0.1:
                continue
            offset = rng.uniform(size[0] / 2 + 0.05, length - size[0] / 2 - 0.05)
            gap = size[1] / 2 + rng.uniform(0.03, 0.18)
            if layout == "oblique":
                gap += 0.25 * size[0]
            x, y = (
                (offset, gap),
                (width - gap, offset),
                (offset, depth - gap),
                (gap, offset),
            )[side]
            if put(label, x, y, side * pi / 2, size):
                return items[-1]
        return None

    if family == "living":
        sofa = along_wall("sofa", (1, 3) if rng.random() < 0.6 else (0, 2))
        if sofa:
            distance = sofa.d / 2 + rng.uniform(0.57, 0.81)
            put(
                "coffee_table",
                sofa.x - distance * sin(sofa.angle),
                sofa.y + distance * cos(sofa.angle),
                sofa.angle,
            )
        labels = ["armchair", "bookshelf", "cabinet", "plant"]
        if width > 6:
            table = along_wall("table")
            if table:
                for sign in (-1, 1):
                    offset = sign * (table.w / 2 + 0.32)
                    put(
                        "chair",
                        table.x + offset * cos(table.angle),
                        table.y + offset * sin(table.angle),
                        table.angle - sign * pi / 2,
                    )
    elif family == "bedroom":
        bed = along_wall("bed")
        if bed:
            for sign in (-1, 1):
                offset = sign * (bed.w / 2 + 0.33)
                along = -bed.d / 2 + 0.29
                put(
                    "nightstand",
                    bed.x + offset * cos(bed.angle) - along * sin(bed.angle),
                    bed.y + offset * sin(bed.angle) + along * cos(bed.angle),
                    bed.angle,
                )
        labels = ["wardrobe", "dresser", "plant"]
        desk = along_wall("desk")
        if desk:
            distance = desk.d / 2 + 0.36
            put(
                "chair",
                desk.x - distance * sin(desk.angle),
                desk.y + distance * cos(desk.angle),
                desk.angle + pi,
            )
    elif family == "classroom_office" and rng.random() < 0.55:
        along_wall("teacher_desk")
        spacing = rng.uniform(1.05, 1.32)
        row_depth = rng.uniform(1.28, 1.55)
        start = rng.uniform(0.75, 1.14)
        for y in np.arange(0.6, depth - 0.76, row_depth):
            for x in np.arange(start, width - 0.6, spacing):
                if rng.random() < 0.16:
                    continue
                if put("student_desk", x, y) and rng.random() < 0.91:
                    put("chair", x, y + 0.68)
        labels = ["bookshelf", "cabinet", "trash_bin"]
    elif family == "classroom_office":
        labels = ["bookshelf", "cabinet", "plant", "trash_bin"]
        for _ in range(rng.integers(3, 7)):
            desk = along_wall("desk")
            if desk:
                distance = desk.d / 2 + 0.46
                put(
                    "office_chair",
                    desk.x - distance * sin(desk.angle),
                    desk.y + distance * cos(desk.angle),
                    desk.angle + pi,
                )
    else:
        labels = rng.choice(
            ["bench", "locker", "plant", "trash_bin", "coat_rack"],
            size=rng.integers(1, 5),
            replace=False,
        )

    for label in labels:
        along_wall(label)
    if not any(not item.wall for item in items):
        put("trash_bin", 0.3 * width, 0.23, size=(0.28, 0.28, 0.45))
    turns = rng.integers(4)
    rotated = tuple(rotate(item, width, depth, turns) for item in items)
    if turns % 2:
        width, depth = depth, width
    return Room(seed, family, layout, width, depth, rotated)


def parts(item):
    """Use a compound solid for open furniture, so rays can see through legs."""

    def part(x, y, z, w, d, h):
        c, s = cos(item.angle), sin(item.angle)
        return replace(
            item,
            x=item.x + x * c - y * s,
            y=item.y + x * s + y * c,
            bottom=z,
            w=w,
            d=d,
            h=h,
        )

    w, d, h = item.w, item.d, item.h
    if item.label in {"chair", "office_chair", "armchair", "sofa"}:
        seat = min(0.47, 0.53 * h)
        yield part(0, -0.39 * d, seat, w, 0.22 * d, h - seat)
        if item.label in {"armchair", "sofa"}:
            yield part(0, 0, 0, w, d, seat)
            for x in (-0.44 * w, 0.44 * w):
                yield part(x, 0, seat, 0.12 * w, d, 0.2 * h)
            return
    elif item.label in {
        "desk",
        "student_desk",
        "teacher_desk",
        "table",
        "coffee_table",
        "bench",
    }:
        seat = h
    else:
        yield item
        return
    yield part(0, 0, seat - 0.07, w, d, 0.07)
    for x in (-w / 2 + 0.04, w / 2 - 0.04):
        for y in (-d / 2 + 0.04, d / 2 - 0.04):
            yield part(x, y, 0, 0.05, 0.05, seat - 0.07)


def rays(yaw, pitch, roll):
    """World directions at cell centers in a portrait JPEG, with Y pointing south."""
    height, width = SHAPE[:2]
    focal = width / (2 * tan(radians(FOV / 2)))
    u = (np.arange(STEP / 2, width, STEP) - width / 2) / focal
    v = (height / 2 - np.arange(STEP / 2, height, STEP)) / focal
    yaw, pitch, roll = map(radians, (yaw, pitch, roll))
    right = u[None, :] * cos(roll) - v[:, None] * sin(roll)
    up = v[:, None] * cos(roll) + u[None, :] * sin(roll)
    forward = cos(pitch) - up * sin(pitch)
    return (
        right * cos(yaw) + forward * sin(yaw),
        right * sin(yaw) - forward * cos(yaw),
        up * cos(pitch) + sin(pitch),
    )


def hit(item, position, directions):
    """Intersect the three local slabs, returning distance along each ray."""
    x, y, z = position
    dx, dy, dz = directions
    c, s = cos(item.angle), sin(item.angle)
    ox, oy = x - item.x, y - item.y
    slabs = (
        (ox * c + oy * s, dx * c + dy * s, item.w / 2),
        (oy * c - ox * s, dy * c - dx * s, item.d / 2),
        (z - item.bottom - item.h / 2, dz, item.h / 2),
    )
    near, far = 0.001, np.inf
    for origin, direction, radius in slabs:
        # Parallel rays are either inside the slab or miss it entirely.
        safe = np.where(direction == 0, 1e-14, direction)
        a = (-radius - origin) / safe
        b = (radius - origin) / safe
        near = np.maximum(near, np.minimum(a, b))
        far = np.minimum(far, np.maximum(a, b))
    return np.where(near <= far, near, np.inf)


def visible(items, position, angles):
    """Yield visible boxes and unoccluded silhouette fractions by object index."""
    directions = rays(*angles)
    nearest = np.full_like(directions[0], np.inf)
    owners = np.full(nearest.shape, -1, dtype=int)
    areas = []
    for index, item in enumerate(items):
        depth = np.full_like(nearest, np.inf)
        for part in parts(item):
            np.minimum(depth, hit(part, position, directions), out=depth)
        areas.append(np.count_nonzero(np.isfinite(depth)))
        front = depth < nearest
        owners[front] = index
        nearest[front] = depth[front]
    for index, area in enumerate(areas):
        if not area:
            continue
        rows, cols = np.nonzero(owners == index)
        fraction = rows.size / area
        if rows.size < 18 or fraction < 0.24:
            continue
        box = (
            cols.min() * STEP,
            rows.min() * STEP,
            (cols.max() + 1) * STEP,
            (rows.max() + 1) * STEP,
        )
        if min(box[2] - box[0], box[3] - box[1]) >= 25:
            yield index, box, fraction


def detections(room, index, position, angles, difficulty):
    """Independent random streams per frame and object preserve pairing across paths."""
    result = []
    height, width = SHAPE[:2]
    for key, box, fraction in visible(room.items, position, angles):
        rng = np.random.default_rng([room.seed, index, key, 1])
        size = min(box[2] - box[0], box[3] - box[1])
        miss = 0.05 + 0.10 * difficulty + 0.32 * (1 - fraction) + 0.14 * (size < 75)
        if rng.random() < miss:
            continue
        label = room.items[key].label
        if rng.random() < 0.03 + 0.07 * difficulty:
            for group in CONFUSIONS:
                if label in group:
                    label = rng.choice([other for other in group if other != label])
                    break
        jitter = rng.normal(0, 3 + 7 * difficulty, 4)
        clipped = np.clip(box + jitter, 0, [width, height, width, height])
        if min(clipped[2:] - clipped[:2]) < 15:
            continue
        confidence = np.clip(0.56 + 0.35 * fraction + rng.normal(0, 0.08), 0.3, 0.99)
        result.append(
            geometry.Detection(str(label), float(confidence), tuple(clipped.tolist()))
        )

    rng = np.random.default_rng([room.seed, index, 2])
    if rng.random() < 0.10 + 0.24 * difficulty:
        w, h = rng.uniform(45, 240), rng.uniform(75, 370)
        x, y = rng.uniform(0, width - w), rng.uniform(0, height - h)
        label = rng.choice(["chair", "cabinet", "plant", "door", "window"])
        result.append(
            geometry.Detection(
                str(label), rng.uniform(0.31, 0.76), (x, y, x + w, y + h)
            )
        )
    rng.shuffle(result)
    return result


def capture(room, method):
    """Render from physical poses and report only noisy, observable metadata."""
    if method not in METHODS:
        raise ValueError(method)
    width, depth = room.width, room.depth
    rng = np.random.default_rng([room.seed, 3])
    difficulty = rng.uniform(0.1, 1)
    height = rng.uniform(1.33, 1.65)
    pitch = rng.uniform(-16, -8)
    shift_x, shift_y = rng.uniform(-0.09, 0.09, 2)
    bias = rng.normal(0, 0.6 + difficulty, 3)
    focal = SHAPE[1] / (2 * tan(radians(FOV / 2)))
    observations = []
    for index in range(16):
        rng = np.random.default_rng([room.seed, index, 4])
        yaw = 22.5 * index
        if method in {"paired", "short"}:
            yaw = 45 * (index % 8) + (22.5 if index >= 8 else 0)
        elif method == "extra":
            yaw = 30 * index if index < 12 else 45 + 90 * (index - 12)
        elif method == "halves":
            yaw = (90 if width >= depth else 180) + (index % 8 - 3.5) * 22.5
            if index >= 8:
                yaw += 180
        angles = (
            yaw + rng.normal(0, 1.4),
            pitch + rng.normal(0, 2),
            rng.normal(0, 1.3),
        )
        measured = angles + bias + rng.normal(0, 0.45 + difficulty, 3)
        x, y = width / 2 + shift_x, depth / 2 + shift_y
        if method == "extra" and index >= 12:
            x -= 0.20 * width * sin(radians(yaw))
            y += 0.08 * depth * cos(radians(yaw))
        if method in {"paired", "halves", "short"}:
            # Two stops in the central aisle. At each stop look around, or
            # sweep the far half of the room before moving to the other stop.
            sign = -1 if index < 8 else 1
            if width >= depth:
                x += sign * (0.40 if method == "short" else width * 0.16)
            else:
                y += sign * (0.40 if method == "short" else depth * 0.16)
        if method in {"walk", "inward"}:
            phase = radians(yaw + (110 if method == "walk" else 180))
            if width >= depth:
                x += 0.21 * width * sin(phase)
                y -= 0.08 * depth * cos(phase)
            else:
                x += 0.08 * width * sin(phase)
                y -= 0.21 * depth * cos(phase)
        position = (x, y, height + rng.normal(0, 0.018))
        estimate = position + rng.normal(0, 0.012 + 0.035 * difficulty, 3)
        frame = SimpleNamespace(
            index=index,
            filename=f"f{index}.jpg",
            azimuth_deg=float(measured[0] % 360),
            pitch_deg=float(measured[1]),
            roll_deg=float(measured[2]),
            camera=SimpleNamespace(
                x_m=float(estimate[0]),
                y_m=float(estimate[1]),
                height_m=float(estimate[2]),
                fx=focal / SHAPE[1],
                fy=focal / SHAPE[0],
                cx=0.5,
                cy=0.5,
            ),
        )
        observations.append(
            (frame, SHAPE, detections(room, index, position, angles, difficulty))
        )
    meta = SimpleNamespace(
        request_id="trial",
        building_id="synthetic",
        room_name="Room",
        declared_dimensions_m=SimpleNamespace(width=width, depth=depth),
        capture_fov_deg=FOV,
        mode="assisted" if method == "center" else "walk",
        frames=[frame for frame, _, _ in observations],
    )
    return meta, observations


def solve(method, meta, observations):
    if method == "center":
        return geometry.fuse(meta, observations, guided_openings=True)
    from walk import reconstruct

    return reconstruct(meta, observations, review={})


def proposals(room, openings, furniture):
    """Convert engine fields to plan coordinates. Opening offsets follow wall direction."""
    result = []
    for item in openings:
        wall = int(item["wall_id"][1:])
        offset = item["offset_m"]
        x, y = (
            (offset, 0),
            (room.width, offset),
            (room.width - offset, room.depth),
            (0, room.depth - offset),
        )[wall - 1]
        result.append(Solid(item["type"], x, y, item["width_m"], 0, 0, wall=wall))
    for item in furniture:
        angle = pi / 2 if item["wall_id"] in ("W2", "W4") else 0
        result.append(
            Solid(
                item["type"],
                item["x_m"],
                item["y_m"],
                item["w_m"],
                item["d_m"],
                item["h_m"],
                angle,
            )
        )
    return result


def matches(truth, predicted):
    """Maximize eligible pairs, then minimize the sum of their distances."""
    if not truth or not predicted:
        return []
    penalty = (min(len(truth), len(predicted)) + 1) * LIMIT
    costs = np.full((len(truth), len(predicted)), penalty)
    for i, a in enumerate(truth):
        for j, b in enumerate(predicted):
            if a.label == b.label and a.wall == b.wall:
                distance = hypot(a.x - b.x, a.y - b.y)
                if distance <= LIMIT + 1e-9:
                    costs[i, j] = distance
    rows, cols = linear_sum_assignment(costs)
    return [
        (truth[i], predicted[j]) for i, j in zip(rows, cols) if costs[i, j] < penalty
    ]


def scores(truth, predicted):
    pairs = matches(truth, predicted)
    tp = len(pairs)
    count = len(truth) + len(predicted)
    return {
        "tp": tp,
        "fp": len(predicted) - tp,
        "fn": len(truth) - tp,
        "f1": 2 * tp / count if count else 1.0,
        "center_mae_m": (
            mean(hypot(a.x - b.x, a.y - b.y) for a, b in pairs) if pairs else None
        ),
    }, pairs


def strong_overlaps(items):
    return sum(
        intersection(a, b) > 0.5 * min(a.w * a.d, b.w * b.d)
        for a, b in combinations(items, 2)
    )


def evaluate(room, predicted):
    result = {}
    for name, opening in (("furniture", False), ("openings", True)):
        truth = [item for item in room.items if bool(item.wall) == opening]
        candidates = [item for item in predicted if bool(item.wall) == opening]
        values, pairs = scores(truth, candidates)
        if opening:
            values["width_mae_m"] = (
                mean(abs(a.w - b.w) for a, b in pairs) if pairs else None
            )
        else:
            for axis, key in enumerate(("x_size", "y_size", "height")):
                values[f"{key}_mae_m"] = (
                    mean(
                        abs((*a.extent, a.h)[axis] - (*b.extent, b.h)[axis])
                        for a, b in pairs
                    )
                    if pairs
                    else None
                )
            values["strong_overlaps"] = strong_overlaps(candidates)
        result.update({f"{name}_{key}": value for key, value in values.items()})
    return result


def trial(seed, split, method):
    room = generate(seed)
    meta, observations = capture(room, method)
    floor, openings, furniture = solve(method, meta, observations)
    return {
        "split": split,
        "seed": seed,
        "family": room.family,
        "layout": room.layout,
        "valid": walk_contract.valid(floor, openings, furniture),
        "method": method,
        "width_m": room.width,
        "depth_m": room.depth,
        "frames": len(observations),
        "detections": sum(len(dets) for _, _, dets in observations),
        **evaluate(room, proposals(room, openings, furniture)),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--split", choices=SEEDS, required=True)
    parser.add_argument("--method", choices=METHODS, required=True)
    args = parser.parse_args()
    writer = None
    for seed in SEEDS[args.split]:
        row = trial(seed, args.split, args.method)
        if writer is None:
            writer = csv.DictWriter(
                sys.stdout, fieldnames=list(row), lineterminator="\n"
            )
            writer.writeheader()
        writer.writerow(row)


if __name__ == "__main__":
    main()
