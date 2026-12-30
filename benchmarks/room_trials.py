"""Offline test of eight views of solid objects and complementary crops."""

import argparse
import json
import runpy
from collections import Counter
from itertools import product
from math import cos, radians, sin, tan
from pathlib import Path
from types import SimpleNamespace as Record

import cv2
import numpy as np
from centers import compare
from geometry import Detection, fuse
from geometry_trials import observe


def classroom():
    # Keep seats, desks and teaching station. Fixtures on the walls require
    # a different mounting height and have their own evaluation.
    script = Path(__file__).resolve().parents[1] / "scripts" / "demo-classroom.py"
    demo = runpy.run_path(str(script))["classroom"]()
    items = [
        obj
        for obj in demo["furniture"]
        if obj["type"] in ("student_desk", "chair", "teacher_desk", "office_chair")
    ]
    return (9, 8), items


def seminar():
    """A second room with asymmetric aisles, mixed sizes and empty places."""
    items = []
    for row, y in enumerate((2.1, 3.55, 5.25)):
        for col, x in enumerate((1.1, 2.2, 4.75, 5.85, 6.95)):
            if (row, col) in ((0, 3), (2, 0)):
                continue
            for kind, dy, width, depth, height in (
                ("student_desk", 0, 0.93, 0.56, 0.80),
                ("chair", 0.57, 0.48, 0.51, 0.86),
            ):
                if kind == "chair" and (row, col) == (1, 1):
                    continue
                items.append(
                    {
                        "id": str(len(items)),
                        "type": kind,
                        "wall_id": "W3",
                        "x_m": x + 0.07 * row,
                        "y_m": y + dy,
                        "w_m": width,
                        "d_m": depth,
                        "h_m": height + 0.015 * ((row + col) % 3),
                    }
                )
    return (8.2, 7.1), items


def seminar_case():
    return {
        "pitch": -12,
        "scene": seminar(),
        "height": 1.38,
        "offset": -0.25,
        "radius": 0.18,
        "backrests": True,
        "noise": 0.01,
    }


def project(obj, x, y, height, yaw, pitch, focal, *, backrests=False):
    # World X goes right, plan Y goes down. Rotate the catalogue footprint.
    w, d = obj["w_m"], obj["d_m"]
    if obj["wall_id"] in ("W2", "W4"):
        w, d = d, w
    pixels = []
    corners = list(product((-w / 2, w / 2), (-d / 2, d / 2), (0, obj["h_m"])))
    if backrests and obj["type"] == "chair":
        # Seats have a rear upright, not a full-height front face.
        corners = [(dx, dy, z if dy > 0 else z * 0.52) for dx, dy, z in corners]
    for dx, dy, z in corners:
        east, north = obj["x_m"] + dx - x, y - obj["y_m"] - dy
        along = east * sin(yaw) + north * cos(yaw)
        forward = along * cos(pitch) + (z - height) * sin(pitch)
        # Exclude solids crossing the focal plane, outside the intended set.
        if forward <= 0:
            return None
        u = east * cos(yaw) - north * sin(yaw)
        v = (z - height) * cos(pitch) - along * sin(pitch)
        pixels.append((450 + focal * u / forward, 600 - focal * v / forward))
    hull = cv2.convexHull(np.array(pixels, np.float32))
    image = np.array([(0, 0), (900, 0), (900, 1200), (0, 1200)], np.float32)
    area, visible = cv2.intersectConvexConvex(hull, image)
    if area <= 0 or visible is None:
        return None
    xs, ys = visible.reshape(-1, 2).T.tolist()
    box = min(xs), min(ys), max(xs), max(ys)
    if max(xs) - min(xs) < 35 or max(ys) - min(ys) < 35:
        return None
    return box


def hall_trial(
    fov,
    pitch,
    *,
    height=1.45,
    offset=0,
    radius=0,
    noise=0,
    fov_error=0,
    frames=8,
    method="standard",
    furniture_error=0.0,
    include_centers=False,
    backrests=False,
    scene=None,
    seed=42,
    reproject=False,
    occlusion=False,
    height_error=0,
    count_visible=False,
):
    (w, d), items = scene if scene is not None else classroom()
    meta = Record(
        declared_dimensions_m=Record(width=w, depth=d), capture_fov_deg=fov + fov_error
    )
    if method in ("guided", "measured", "assumed"):

        def sample(label):
            if method != "measured":
                return None
            obj = next((v for v in items if v["type"] == label), None)
            if obj is None:
                return None
            return Record(
                width_m=obj["w_m"],
                depth_m=obj["d_m"],
                height_m=obj["h_m"] + furniture_error,
            )

        known = method != "assumed"
        meta.calibration = Record(
            camera_height_m=height + height_error if known else 1.45,
            x_m=w / 2 + (offset if known else 0),
            y_m=d / 2,
            radius_m=radius if known else 0,
            classroom=True,
            desk=sample("student_desk"),
            chair=sample("chair"),
        )
    rng = np.random.default_rng(seed)
    inputs, seen, retained = [], set(), set()
    focal = 450 / tan(radians(fov / 2))
    bounds = np.array([900, 1200, 900, 1200])
    for i in range(frames):
        heading = i * 360 / frames
        yaw = radians(heading)
        x, y = w / 2 + offset + radius * sin(yaw), d / 2 - radius * cos(yaw)
        pose = Record(index=i, azimuth_deg=heading, pitch_deg=pitch, roll_deg=0)
        detections = []
        labels = []
        for obj in items:
            solid = dict(obj, h_m=obj["h_m"] + furniture_error)
            box = project(
                solid, x, y, height, yaw, radians(pitch), focal, backrests=backrests
            )
            if box is None:
                continue
            if noise:
                box = tuple(
                    np.clip(
                        box + rng.uniform(-noise, noise, 4) * bounds, 0, bounds
                    ).tolist()
                )
                if box[0] >= box[2] or box[1] >= box[3]:
                    continue
            seen.add(obj["id"])
            detections.append(Detection(obj["type"], 0.8, box))
            labels.append(obj["id"])
        if occlusion:
            # Approximate visibility only: nearest projected rectangles cover
            # farther ones. Discard boxes when less than 35% remains visible.
            mask = np.zeros((300, 225), dtype=bool)
            visible = []
            ordered = sorted(zip(detections, labels), key=lambda pair: -pair[0].box[3])
            for det, identifier in ordered:
                x1, y1, x2, y2 = np.rint(np.array(det.box) / 4).astype(int)
                region = mask[y1:y2, x1:x2]
                iy, ix = np.nonzero(~region)
                if ix.size and ix.size >= 0.35 * region.size:
                    retained.add(identifier)
                    clipped = (
                        x1 + ix.min(),
                        y1 + iy.min(),
                        x1 + ix.max() + 1,
                        y1 + iy.max() + 1,
                    )
                    visible.append(
                        Detection(
                            det.label,
                            det.confidence,
                            tuple(float(v * 4) for v in clipped),
                        )
                    )
                region[:] = True
            detections = visible
        inputs.append((pose, (1200, 900), detections))
    if method in ("top", "calibrated", "transverse"):
        from row_estimate import predict

        actual = {"camera_height": height, "offset": offset, "radius": radius}
        proposals = predict(
            meta,
            inputs,
            transverse=method == "transverse",
            **(actual if method == "calibrated" else {}),
        )
    elif method == "margin":
        proposals = fuse(meta, inputs, margin=0.015)[2]
    elif method == "no-join":
        proposals = fuse(meta, inputs, join_fragments=False)[2]
    else:
        proposals = fuse(meta, inputs, reproject=reproject)[2]
    return {
        **({"centers": proposals} if include_centers else {}),
        "seen": len(seen),
        **({"visible": len(retained if occlusion else seen)} if count_visible else {}),
        "objects": len(items),
        "proposals": len(proposals),
        "wrong_desk_axis": sum(
            obj["wall_id"] in ("W2", "W4")
            for obj in proposals
            if obj["type"] == "student_desk"
        ),
        "desks": sum(obj["type"] == "student_desk" for obj in proposals),
        **{
            f"matched_{cm}cm": compare(proposals, items, cm / 100)["tp"]
            for cm in (30, 60, 100)
        },
    }


def seams(fov, step):
    """Count recoveries and wrong associations before final grouping."""
    from geometry import _join_fragments, _views

    counts = Counter()
    for (label, width, h), r, pitch, shift, roll, pair in product(
        (("desk", 1.2, 0.75), ("sofa", 2.2, 0.85), ("bed", 1.8, 0.55)),
        (1.7, 2.1, 2.5, 3.8, 4),
        (-15, 0),
        (-5, 0, 5),
        (-3, 0, 3),
        (True, False),
    ):
        xs = (-(width + 0.12) / 2, (width + 0.12) / 2) if pair else (0,)
        objects = [(label, x, r, width, h) for x in xs]
        scene = [
            observe(
                objects,
                Record(
                    index=i,
                    azimuth_deg=(yaw + shift) % 360,
                    pitch_deg=pitch,
                    roll_deg=roll,
                ),
                fov,
            )
            for i, yaw in enumerate((-step / 2, step / 2))
        ]
        views = list(_views(scene, fov, 12, 12))
        joined = list(_join_fragments(views, 12, 12))
        if pair:
            # At most one complementary pair fits across a two-view seam
            # here. Identify removed fragments by projecting the left object.
            left = list(
                _views([observe(objects[:1], v[0], fov) for v in scene], fov, 12, 12)
            )
            removed = [v for v in views if v not in joined]
            assert len(removed) in (0, 2)
            counts["pairs"] += 1
            counts["wrong_join"] += int(sum(v in left for v in removed) == 1)
            counts["too_few"] += int(len(joined) < 2)
        elif len(views) == 2 and views[0].cut == 1 and views[1].cut == -1:
            counts["cut"] += 1
            counts["merged"] += int(len(joined) == 1)
    return dict(counts)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fov", type=float, default=54)
    parser.add_argument("--with-seams", action="store_true")
    parser.add_argument(
        "--method",
        choices=(
            "standard",
            "top",
            "calibrated",
            "transverse",
            "margin",
            "no-join",
            "guided",
            "measured",
            "assumed",
        ),
        default="standard",
    )
    args = parser.parse_args()
    if not 30 <= args.fov <= 90:
        parser.error("Expected horizontal field of view between 30 and 90 degrees")
    scenarios = {
        "level": {"pitch": 0},
        "down10": {},
        "down20": {"pitch": -20},
        "low": {"height": 1.30},
        "high": {"height": 1.60},
        "offset": {"offset": 0.4},
        "arm": {"radius": 0.30},
        "box_noise": {"noise": 0.02},
        "wrong_fov": {"fov_error": 3},
        "taller": {"furniture_error": 0.08},
        "shorter": {"furniture_error": -0.08},
        "twelve": {"frames": 12},
        "backrests": {"backrests": True},
        "combined": {
            "backrests": True,
            "noise": 0.015,
            "height": 1.55,
            "offset": 0.4,
            "radius": 0.28,
            "furniture_error": 0.06,
        },
    }
    result = {
        name: hall_trial(args.fov, method=args.method, **({"pitch": -10} | case))
        for name, case in scenarios.items()
    }
    result["seminar"] = hall_trial(args.fov, method=args.method, **seminar_case())
    if args.with_seams:
        result["seams"] = {step: seams(args.fov, step) for step in (45, 50)}
    print(json.dumps(result, indent=2))
