"""Known centers from upright faces in portrait frames, without a detector."""

import json
from itertools import product
from math import cos, radians, sin, tan
from types import SimpleNamespace

import cv2
import numpy as np
from centers import compare


def observe(objects, pose, fov=60, camera_height=1.45):
    # Project corners by taking dot products with the device's basis in
    # (east, north, up). The vision code independently unprojects pixels.
    from geometry import Detection

    yaw, pitch, roll = map(radians, (pose.azimuth_deg, pose.pitch_deg, pose.roll_deg))
    focal = 450 / tan(radians(fov / 2))
    detections = []
    for label, x, near, width, height in objects:
        pixels = []
        for u, z in product((x - width / 2, x + width / 2), (0, height)):
            right = u * cos(yaw) - near * sin(yaw)
            along = u * sin(yaw) + near * cos(yaw)
            up = z - camera_height
            depth = along * cos(pitch) + up * sin(pitch)
            if depth <= 0:
                break
            vertical = up * cos(pitch) - along * sin(pitch)
            px = right * cos(roll) + vertical * sin(roll)
            py = vertical * cos(roll) - right * sin(roll)
            pixels.append((450 + focal * px / depth, 600 - focal * py / depth))
        if len(pixels) < 4:
            continue
        # Clip the visible polygon first. An off-screen foot must not set the
        # lower edge of the visible detection.
        image = np.array([(0, 0), (900, 0), (900, 1200), (0, 1200)], np.float32)
        area, visible = cv2.intersectConvexConvex(
            cv2.convexHull(np.asarray(pixels, np.float32)), image
        )
        if area <= 0 or visible is None:
            continue
        xs, ys = visible.reshape(-1, 2).T.tolist()
        box = min(xs), min(ys), max(xs), max(ys)
        if box[2] - box[0] > 35 and box[3] - box[1] > 35:
            detections.append(Detection(label, 0.8, box))
    return pose, (1200, 900), detections


def trial(objects, orientations):
    from geometry import fuse

    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=12, depth=12),
        capture_fov_deg=60,
    )
    inputs = []
    for index, (yaw, pitch, roll) in enumerate(orientations):
        pose = SimpleNamespace(
            index=index, azimuth_deg=yaw, pitch_deg=pitch, roll_deg=roll
        )
        inputs.append(observe(objects, pose))
    # Nominal depths of the physical fixtures, independent of geometry.SIZES.
    depths = {"student_desk": 0.5, "chair": 0.5, "sofa": 0.9, "desk": 0.65, "bed": 2.0}
    reference = [
        {"type": label, "x_m": 6 + x, "y_m": 6 - near - depths[label] / 2}
        for label, x, near, _, _ in objects
    ]
    furniture = fuse(meta, inputs)[2]
    return compare(furniture, reference)


def evaluate():
    cases = {}
    angles = [(337.5, 0, 0), (22.5, 0, 0)]
    for label, width, height in (
        ("desk", 1.35, 0.75),
        ("bed", 1.7, 0.55),
        ("sofa", 2.0, 0.85),
    ):
        for distance in (2.1, 3.2):
            cases[f"seam-{label}-{distance}"] = trial(
                [(label, 0, distance, width, height)], angles
            )
    for pitch in (0, -15):
        cases[f"close-{pitch}"] = trial(
            [("chair", 0, 1.55, 0.55, 0.9)], [(0, pitch, 0)]
        )
    for roll in (-10, 0, 10):
        cases[f"roll-{roll}"] = trial(
            [("student_desk", x, 3.8, 0.72, 0.75) for x in (-1.3, 1.3)], [(0, -8, roll)]
        )
    cases["rows"] = trial(
        [
            ("student_desk", x, r, 0.8, 0.75)
            for r in (2.6, 3.8, 5)
            for x in (-0.9, 0, 0.9)
        ],
        [(0, 0, 0)],
    )
    cases["neighbors"] = trial(
        [("chair", x, 3, 0.50, 0.9) for x in (-0.3, 0.3)], angles
    )
    cases["separate"] = trial(
        [("desk", x, 3, 1.2, 0.75) for x in (-0.72, 0.72)], angles
    )
    return {
        name: {k: v for k, v in score.items() if k != "per_type"}
        for name, score in cases.items()
    }


def stress():
    """Probe repeated sightings and distinct neighboring faces across headings."""
    cases = {}
    for pair in (False, True):
        for label, width, height in (
            ("desk", 1.2, 0.75),
            ("bed", 1.8, 0.55),
            ("sofa", 2.2, 0.85),
        ):
            counts = {"scenes": 0, "matched": 0, "extra": 0, "missing": 0, "too_few": 0}
            for distance, delta, rot, roll in product(
                (1.3, 1.7, 2.1, 2.5, 3.8) if pair else (0.8, 1.3, 1.7, 2.1, 2.5),
                (0, 0.12, 0.4) if pair else (-0.6, 0, 0.45),
                (0, 11, 22.5),
                (-5, 0, 5),
            ):
                locations = (
                    (-(width + delta) / 2, (width + delta) / 2) if pair else (delta,)
                )
                objects = [(label, x, distance, width, height) for x in locations]
                cameras = [
                    ((angle + rot) % 360, -6, roll) for angle in (-90, -45, 0, 45, 90)
                ]
                r = trial(objects, cameras)
                size = r["tp"] + r["fp"]
                counts["scenes"] += 1
                counts["matched"] += r["tp"]
                counts["extra"] += max(0, size - len(objects))
                counts["too_few"] += int(size < len(objects))
                counts["missing"] += r["fn"]
            cases[("two-" if pair else "one-") + label] = counts
    return cases


if __name__ == "__main__":
    print(json.dumps({"cases": evaluate(), "stress": stress()}, indent=2))
