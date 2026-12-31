"""Reconstruct an editable room from calibrated, translated cameras.

World coordinates are metres to the right, towards W3, and up. A frame index
identifies a measurement, never a viewing angle or adjacency in a panorama.
"""

from dataclasses import dataclass
from math import cos, hypot, isfinite, radians, sin
from statistics import median

import numpy as np

from geometry import (
    SIZES,
    SURFACE_ITEMS,
    WALL_ITEMS,
    WIDTHS,
    _fit_openings,
    _intersection_area,
    room_geometry,
)


@dataclass(frozen=True)
class Camera:
    origin: np.ndarray
    right: np.ndarray
    up: np.ndarray
    front: np.ndarray
    intrinsics: object

    @classmethod
    def from_frame(cls, frame):
        a, p, r = map(radians, (frame.azimuth_deg, frame.pitch_deg, frame.roll_deg))
        c = frame.camera
        horizontal = np.array([cos(a), sin(a), 0])
        forward = np.array([sin(a), -cos(a), 0])
        vertical = np.array([0.0, 0.0, 1.0])
        front = forward * cos(p) + vertical * sin(p)
        up = vertical * cos(p) - forward * sin(p)
        return cls(
            np.array([c.x_m, c.y_m, c.height_m]),
            horizontal * cos(r) + up * sin(r),
            up * cos(r) - horizontal * sin(r),
            front,
            c,
        )

    def ray(self, u, v):
        c = self.intrinsics
        return self.front + (u - c.cx) / c.fx * self.right + (c.cy - v) / c.fy * self.up

    def planes(self, box):
        """Four outward normal vectors of the frustum through a detection."""
        c = self.intrinsics
        l, t, r, b = box
        n = np.array(
            [
                (l - c.cx) / c.fx * self.front - self.right,
                self.up + (t - c.cy) / c.fy * self.front,
                self.right - (r - c.cx) / c.fx * self.front,
                (c.cy - b) / c.fy * self.front - self.up,
            ]
        )
        return n / np.linalg.norm(n, axis=1)[:, None]


@dataclass(frozen=True, eq=False)
class Observation:
    frame: int
    camera: Camera
    label: str
    confidence: float
    box: tuple
    clipped: np.ndarray
    planes: np.ndarray
    hint: object
    passage: bool

    def wall(self, w, d):
        l, t, r, b = self.box
        ray = self.camera.ray((l + r) / 2, (t + b) / 2)
        x, y, _ = self.camera.origin
        options = [
            (dist / step, i)
            for i, (dist, step) in enumerate(
                ((y, -ray[1]), (w - x, ray[0]), (d - y, ray[1]), (x, -ray[0]))
            )
            if step > 1e-6 and dist >= 0
        ]
        if not options:
            return None
        _, wall = min(options)
        axis = wall % 2
        length = (w, d)[axis]
        distance = (y, w - x, d - y, x)[wall]

        if distance < 1e-5:
            return None

        def elevation(v):
            side = self.camera.ray((l + r) / 2, v)
            step = (-side[1], side[0], side[1], -side[0])[wall]
            return self.camera.origin[2] + distance * side[2] / max(1e-5, step)

        def offset(u):
            side = self.camera.ray(u, (t + b) / 2)
            step = (-side[1], side[0], side[1], -side[0])[wall]
            if step <= 1e-5:
                return 0.0 if u == l else length
            value = (x, y, w - x, d - y)[wall] + distance / step * side[axis] * (
                1 if wall < 2 else -1
            )
            return min(length, max(0.0, value))

        left, right = offset(l), offset(r)
        if right - left < 0.06:
            return None
        return WallSpan(self, wall, left, right, elevation(b), elevation(t))


def observations(frames):
    for index, (frame, shape, detections) in enumerate(frames):
        camera = Camera.from_frame(frame)
        h, w = shape[:2]
        for det in sorted(detections, key=lambda d: -d.confidence)[:128]:
            if det.label not in SIZES and det.label not in ("door", "window"):
                continue
            if not 0 < det.confidence <= 1 or not all(map(isfinite, det.box)):
                continue
            l, t, r, b = det.box
            box = (max(0.0, l / w), max(0.0, t / h), min(1.0, r / w), min(1.0, b / h))
            if min(box[2] - box[0], box[3] - box[1]) < 0.009:
                continue
            cut = np.array(
                [box[0] < 0.012, box[1] < 0.012, box[2] > 0.988, box[3] > 0.988]
            )
            yield Observation(
                getattr(frame, "index", index),
                camera,
                det.label,
                det.confidence,
                box,
                cut,
                camera.planes(box),
                det.hint,
                det.open_passage,
            )


@dataclass(frozen=True)
class WallSpan:
    obs: Observation
    wall: int
    left: float
    right: float
    sill: float
    lintel: float

    def plausible(self):
        # A cropped top is a lower bound. Furniture in front of an opening
        # can hide the sill, so only reject strong contradictions.
        if self.lintel < 0.8 and not self.obs.clipped[1]:
            return False
        if self.sill < -0.65 or self.sill > 2.5:
            return False
        return not (
            self.obs.label == "door"
            and self.sill > 0.8
            and self.lintel - self.sill < 1.2
        )

    def incidence(self):
        l, t, r, b = self.obs.box
        ray = self.obs.camera.ray((l + r) / 2, (t + b) / 2)
        return abs(ray[1 - self.wall % 2]) / max(1e-5, hypot(*ray[:2]))

    def vote(self):
        door = self.obs.label == "door"
        if not self.obs.clipped[3]:
            if self.sill > 0.60 and not self.obs.passage:
                door = False
            elif self.sill < 0.24 and self.lintel > 1.65:
                door = True
        return "door" if door else "window"

    def affinity(self, other):
        if self.wall != other.wall or self.obs.frame == other.obs.frame:
            return 0
        shared = min(self.right, other.right) - max(self.left, other.left)
        return shared / min(self.right - self.left, other.right - other.left)


def openings(spans):
    groups = []
    for span in sorted(spans, key=lambda s: -s.obs.confidence):
        if not span.plausible() or span.incidence() < 0.20:
            continue
        best = max(groups, key=lambda g: min(span.affinity(s) for s in g), default=None)
        if best and min(span.affinity(s) for s in best) > 0.44:
            best.append(span)
        else:
            groups.append([span])
    result = []
    for group in groups:
        leader = group[0]
        left = [s.left for s in group if not s.obs.clipped[0]]
        right = [s.right for s in group if not s.obs.clipped[2]]
        # A cropped side is only a bound. The opposite jamb may be visible
        # in a different image, including a non-consecutive one.
        if len(group) == 1 and (
            leader.obs.confidence < 0.30
            or leader.incidence() < 0.40
            or not left
            or not right
        ):
            continue
        lo = median(left) if left else min(s.left for s in group)
        hi = median(right) if right else max(s.right for s in group)
        if hi - lo < 0.25:
            continue
        # Multiple views outweigh a single mistaken class. Leave conflicting
        # and single-view labels for explicit human inspection.
        votes = {
            kind: sum(s.obs.confidence for s in group if s.vote() == kind)
            for kind in ("door", "window")
        }
        label = max(votes, key=lambda k: (votes[k], k == leader.obs.label))
        mid = round(float((lo + hi) / 2), 4)
        width = min(mid - lo, hi - mid) * 2
        item = {
            "type": label,
            "wall_id": "W" + str(leader.wall + 1),
            "offset_m": mid,
            "width_m": float(np.floor(width * 1e5) / 1e5),
            "confidence": round(leader.obs.confidence, 4),
            "confirmed": False,
            "needs_review": len(group) == 1 or any(s.obs.label != label for s in group),
        }
        if item["type"] == "door" and sum(s.obs.passage for s in group) >= 2:
            item["profile"] = "passage"
        result.append(item)
    ordered = _fit_openings(sorted(result, key=lambda it: -it["confidence"])[:256], 0.2)
    for i, item in enumerate(ordered, 1):
        item["id"] = ("D" if item["type"] == "door" else "WIN") + str(i)
    return ordered


# Width and height are priors, never looked up from a particular room.
_WIDTH = {
    "chair": 0.47,
    "office_chair": 0.61,
    "teacher_desk": 1.55,
    "student_desk": 0.8,
    "table": 1.35,
    "desk": 1.2,
    "sofa": 2.0,
    "armchair": 0.85,
    "bed": 1.55,
    "wardrobe": 1.3,
    "coffee_table": 0.94,
    "bookshelf": 0.95,
    "cabinet": 0.95,
    "nightstand": 0.5,
    "stool": 0.42,
    "bench": 1.4,
    "plant": 0.42,
}


@dataclass(frozen=True)
class Fit:
    group: tuple
    wall: int
    rect: tuple
    height: float
    error: float

    @property
    def confidence(self):
        return max(v.confidence for v in self.group)


def fit(group, size):
    """Solve both room-aligned orientations, using each visible silhouette edge.

    A tight edge touches one corner of a cuboid. Its support is linear in
    x, y, width, depth and height for each fixed orientation. An edge cut by
    the frame bounds the solid but isn't an equality.
    """
    label = group[0].label
    depth, height = SIZES[label]
    width = _WIDTH.get(label, depth)
    low, high = WIDTHS.get(label, (0.5 * depth, 2 * depth))
    level = 0.73 if label in SURFACE_ITEMS else 0.0
    normals = np.vstack([v.planes for v in group])
    clipped = np.concatenate([v.clipped for v in group])
    if sum(~clipped) < 2 or all(v.clipped[3] and v.clipped[1] for v in group):
        return None
    target = (
        np.concatenate([v.planes @ v.camera.origin for v in group])
        - normals[:, 2] * level
    )
    # Plane normals point outwards, so only a positive Z supports the top.
    matrix = np.column_stack(
        (normals[:, :2], abs(normals[:, :2]) * 0.5, np.maximum(normals[:, 2], 0))
    )
    best = None
    for axis in (0, 1):
        prior = np.array([width, depth, height])
        weights = np.array([0.22, 0.47, 0.47])
        # Small rigid objects have lower size dispersion than sofas or desks.
        if label in ("chair", "office_chair", "stool", "lecture_seat", "student_desk"):
            weights[0] = 0.47
        if axis:
            prior[[0, 1]] = prior[[1, 0]]
            weights[[0, 1]] = weights[[1, 0]]
        reg = np.column_stack((np.zeros((3, 2)), np.diag(weights)))
        # Samples from the depth network lie on visible surfaces, not at
        # the centre. Apply a weak constraint only outside the footprint.
        hints = [v.hint.point for v in group if v.hint and v.hint.point]
        active = np.where(clipped, 0.0, 1.0)
        params = None
        for _ in range(3):
            lhs = np.vstack((matrix * active[:, None], reg))
            rhs = np.concatenate((target * active, prior * weights))
            if hints and params is not None:
                points = np.asarray(hints)
                delta = points - params[:2]
                bound = points - np.clip(delta, -params[2:4] / 2, params[2:4] / 2)
                weight = 0.38 / np.sqrt(len(hints))
                lhs = np.vstack((lhs, np.eye(2, 5) * weight))
                rhs = np.concatenate((rhs, bound.mean(axis=0) * weight))
            params, _residuals, rank, _sv = np.linalg.lstsq(lhs, rhs, rcond=None)
            if rank < 5:
                return None
            x, y, dx, dy, h = params
            params[2 + axis] = np.clip(params[2 + axis], low, high)
            params[3 - axis] = np.clip(params[3 - axis], 0.63 * depth, 1.42 * depth)
            params[4] = np.clip(h, 0.65 * height, 1.4 * height)
            residual = matrix @ params - target
            # A clipped edge supplies a lower bound on the angular extent.
            residual[clipped] = np.minimum(residual[clipped], 0)
            active = np.where(
                clipped & (residual >= 0), 0.0, 1 / np.sqrt(1 + (residual / 0.14) ** 2)
            )
        x, y, dx, dy, h = map(float, params)
        if not (dx <= size[0] and dy <= size[1] and np.isfinite(params).all()):
            continue
        px = np.clip(x, dx / 2, size[0] - dx / 2)
        py = np.clip(y, dy / 2, size[1] - dy / 2)
        shift = hypot(px - x, py - y)
        if shift > 0.6:
            continue
        error = float(
            np.mean(abs(residual))
            + 0.35 * np.linalg.norm((params[2:] - prior) * weights)
            + 0.55 * shift
        )
        if best is not None and error >= best.error:
            continue
        wall = (
            (0 if py <= size[1] / 2 else 2)
            if axis == 0
            else (3 if px <= size[0] / 2 else 1)
        )
        best = Fit(group, wall, (float(px), float(py), dx, dy), h, error)
    return best


def furniture(objs, size):
    candidates = []
    for obs in objs:
        if obs.label in WALL_ITEMS:
            span = obs.wall(*size)
            if span is not None:
                offset = (span.left + span.right) / 2
                depth, height = SIZES[obs.label]
                w, d = size
                rect = (
                    (offset, depth / 2),
                    (w - depth / 2, offset),
                    (w - offset, d - depth / 2),
                    (depth / 2, d - offset),
                )[span.wall]
                dims = (span.right - span.left, depth)
                if depth <= (d, w)[span.wall % 2]:
                    candidates.append(
                        Fit(
                            (obs,),
                            span.wall,
                            (*rect, *(dims if span.wall % 2 == 0 else dims[::-1])),
                            height,
                            0,
                        )
                    )
            continue
        if obs.hint and obs.hint.beyond:
            continue
        one = fit((obs,), size)
        if one and one.error < 0.3:
            candidates.append(one)
    tracks = []
    for proposal in sorted(candidates, key=lambda x: x.error - 0.25 * x.confidence):
        obs = proposal.group[0]

        def distance(track, obs=obs, proposal=proposal):
            if track.group[0].label != obs.label or any(
                v.frame == obs.frame for v in track.group
            ):
                return np.inf
            x, y, dx, dy = track.rect
            px, py, a, b = proposal.rect
            return hypot(
                (px - x) / (0.25 + 0.35 * min(dx, a)),
                (py - y) / (0.25 + 0.35 * min(dy, b)),
            )

        match = min(tracks, key=distance, default=None)
        if match and distance(match) < 1:
            if obs.label not in WALL_ITEMS:
                combined = fit(match.group + (obs,), size)
                if combined and combined.error < 0.2:
                    tracks[tracks.index(match)] = combined
                    continue
            else:
                continue
        tracks.append(proposal)
    return tracks


def distinct(tracks):
    """Use corroborated objects first. Never conflate neighbours visible together."""
    kept = []
    for track in sorted(
        tracks, key=lambda a: (len(a.group) > 1, a.confidence - a.error), reverse=True
    ):
        obs = track.group[0]
        if len(track.group) == 1:
            if (
                obs.clipped[3]
                and not (obs.hint and obs.hint.point)
                and track.confidence < 0.75
            ):
                continue
            if track.confidence < 0.5 or track.error > 0.14:
                continue
            if (obs.clipped[0] or obs.clipped[2]) and obs.label not in WALL_ITEMS:
                continue
        if obs.label not in WALL_ITEMS | SURFACE_ITEMS:
            conflict = False
            for other in kept:
                if other.group[0].label in WALL_ITEMS | SURFACE_ITEMS:
                    continue
                area = _intersection_area(track.rect, other.rect)
                minimum = min(
                    track.rect[2] * track.rect[3], other.rect[2] * other.rect[3]
                )
                if (
                    area > 0.5 * minimum
                    and len(track.group) == 1
                    and not any(v.frame == obs.frame for v in other.group)
                ):
                    conflict = True
                    break
            if conflict:
                continue
        kept.append(track)
    return kept


def reconstruct(meta, frames, review=None):
    dims = meta.declared_dimensions_m
    size = dims.width, dims.depth
    doors, items = [], []
    for obs in observations(frames):
        if obs.label in ("door", "window"):
            span = obs.wall(*size)
            if span:
                doors.append(span)
        else:
            items.append(obs)
    result = []
    for track in distinct(furniture(items, size)):
        if len(result) >= 512:
            break
        x, y, dx, dy = track.rect
        span, depth = (dx, dy) if track.wall % 2 == 0 else (dy, dx)
        source = max(track.group, key=lambda obs: obs.confidence)
        key = f"F{len(result) + 1}"
        result.append(
            {
                "id": key,
                "type": source.label,
                "wall_id": f"W{track.wall + 1}",
                "x_m": round(x, 5),
                "y_m": round(y, 5),
                "w_m": round(span, 5),
                "d_m": round(depth, 5),
                "h_m": round(track.height, 5),
                "confidence": round(track.confidence, 4),
                "needs_review": True,
            }
        )
        if review is not None:
            review[key] = {
                "frame": source.frame,
                "box": list(source.box),
                "placement": "wall_mounted" if source.label in WALL_ITEMS else "floor",
            }
    return room_geometry(*size), openings(doors), result
