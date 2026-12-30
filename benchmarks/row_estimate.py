"""Offline test of a known-size object resting on a level floor.

A lecture hall with repeated furniture allows a useful counterfactual. How
much can the top edge tell us if we know the desk axis, nominal dimensions
and camera position? The ordinary endpoint does not assume these inputs.
"""

from math import cos, radians, sin, tan

import numpy as np

# Conventional widths only. Depth and height come from the Vision catalogue.
WIDTH = {"student_desk": 0.75, "chair": 0.5, "teacher_desk": 1.6, "office_chair": 0.6}


def from_top(box, shape, pose, fov, size, camera):
    """Solve two tangent planes for the horizontal center of an aligned box.

    The world axes here are east, south and up. Use only visible edges. The
    bottom edge is not required and may be hidden by foreground furniture.
    """
    left, top, right, _ = box
    height, width = shape[:2]
    if top <= height * 0.015 or not 0 < size[2] < camera[2]:
        return None
    y, p, r = map(radians, (pose.azimuth_deg, pose.pitch_deg, pose.roll_deg))
    direction = np.array([sin(y) * cos(p), -cos(y) * cos(p), sin(p)])
    up = np.array([-sin(y) * sin(p), cos(y) * sin(p), cos(p)])
    side = np.array([cos(y), sin(y), 0])
    right_ray = side * cos(r) + up * sin(r)
    up_ray = up * cos(r) - side * sin(r)
    focal = width / (2 * tan(radians(fov / 2)))
    planes = [up_ray - ((height / 2 - top) / focal) * direction]
    if left > width * 0.015:
        planes.append((left - width / 2) / focal * direction - right_ray)
    if right < width * 0.985:
        planes.append(right_ray - (right - width / 2) / focal * direction)
    if len(planes) < 2:
        return None
    # Outward normal n: max over the box of n·(corner - camera) = 0.
    # Absolute components give the offset of the furthest corner.
    normals = np.array(planes)
    half = np.array(size) * 0.5
    rhs = -np.abs(normals) @ half - normals[:, 2] * (half[2] - camera[2])
    # Determine the range from the upper edge even when a side is noisy.
    estimates = []
    for i in range(1, len(planes)):
        matrix = normals[[0, i], :2]
        if abs(np.linalg.det(matrix)) < 0.05:
            return None
        estimates.append(np.linalg.solve(matrix, rhs[[0, i]]))
    if np.linalg.norm(estimates[0] - estimates[-1]) > 0.4:
        return None
    center = np.mean(estimates, axis=0)
    if direction[:2] @ center < 0.5 or np.linalg.norm(center) > 8:
        return None
    return np.array(camera[:2]) + center


def predict(
    meta,
    inputs,
    *,
    camera_height=1.45,
    offset=0,
    offset_y=0,
    radius=0,
    transverse=False,
    measured=None,
):
    """One proposal per observation, merging only isolated cross-view pairs."""
    from geometry import SIZES

    room = meta.declared_dimensions_m
    if (
        not 0 < camera_height <= 3
        or not 0 <= radius < min(room.width, room.depth) / 2
        or not abs(offset) + radius < room.width / 2
        or not abs(offset_y) + radius < room.depth / 2
    ):
        raise ValueError("Check lens height, offsets and radius in metres")
    sizes = {k: (width, *SIZES[k]) for k, width in WIDTH.items()}
    for label, dimensions in (measured or {}).items():
        if (
            label not in sizes
            or len(dimensions) != 3
            or not all(type(v) in (float, int) and 0 < v < 5 for v in dimensions)
        ):
            raise ValueError("Expected known type and [width, depth, height] in metres")
        sizes[label] = tuple(dimensions)
    points = []
    for frame, shape, boxes in inputs:
        yaw = radians(frame.azimuth_deg)
        camera = (
            room.width / 2 + offset + radius * sin(yaw),
            room.depth / 2 + offset_y - radius * cos(yaw),
            camera_height,
        )
        for obj in boxes:
            if obj.label not in WIDTH:
                continue
            width, depth, height = sizes[obj.label]
            if transverse:
                width, depth = depth, width
            size = width, depth, height
            pt = from_top(obj.box, shape, frame, meta.capture_fov_deg, size, camera)
            if pt is None:
                continue
            x, y = pt
            if (
                width / 2 <= x <= room.width - width / 2
                and depth / 2 <= y <= room.depth - depth / 2
            ):
                points.append((obj.label, frame.index, pt))
    matches = [
        [
            j
            for j, (other, f, q) in enumerate(points)
            if label == other and frame != f and np.linalg.norm(pt - q) < 0.25
        ]
        for label, frame, pt in points
    ]
    proposals = []
    for i, (label, _, pt) in enumerate(points):
        if len(matches[i]) == 1:
            j = matches[i][0]
            if matches[j] == [i]:
                if j < i:
                    continue
                pt = (pt + points[j][2]) / 2
        proposals.append(
            {
                "type": label,
                "x_m": float(pt[0]),
                "y_m": float(pt[1]),
                "wall_id": "W2" if transverse else "W1",
            }
        )
    return proposals


def replay(directory, measured=None, **options):
    from app import Metadata
    from geometry import fuse
    from models import Yolo
    from spike import burst_frames

    meta = Metadata.model_validate_json((directory / "metadata.json").read_text())
    model = Yolo()
    inputs = [
        (frame, image.shape, model(image)) for frame, image in burst_frames(directory)
    ]
    standard = [v for v in fuse(meta, inputs)[2] if v["type"] in WIDTH]
    top = predict(meta, inputs, measured=measured, **options)
    return standard, top


if __name__ == "__main__":
    import argparse
    import json
    import sys
    from contextlib import redirect_stdout
    from pathlib import Path

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("burst", type=Path)
    parser.add_argument(
        "--height", type=float, required=True, help="Height of the lens in metres"
    )
    parser.add_argument(
        "--offset-x", type=float, default=0, help="Metres to the right of room center"
    )
    parser.add_argument(
        "--offset-y", type=float, default=0, help="Metres towards W3 from room center"
    )
    parser.add_argument(
        "--radius",
        type=float,
        default=0,
        help="Lens offset from rotation axis in metres",
    )
    parser.add_argument(
        "--transverse", action="store_true", help="Desks parallel to W2"
    )
    parser.add_argument(
        "--sizes",
        type=Path,
        help="JSON map of type to [width, depth, height] in metres",
    )
    parser.add_argument(
        "--reference", type=Path, help="Plan containing measured centers"
    )
    parser.add_argument("--include-centers", action="store_true")
    args = parser.parse_args()
    with redirect_stdout(sys.stderr):
        standard, top = replay(
            args.burst,
            camera_height=args.height,
            offset=args.offset_x,
            offset_y=args.offset_y,
            radius=args.radius,
            transverse=args.transverse,
            measured=json.loads(args.sizes.read_text()) if args.sizes else None,
        )
    if args.reference:
        from centers import compare

        reference = [
            v
            for v in json.loads(args.reference.read_text())["furniture"]
            if v["type"] in WIDTH
        ]
    results = {}
    for name, predicted in (("standard", standard), ("top", top)):
        entry = results[name] = {"count": len(predicted)}
        if args.reference:
            entry["scores"] = [
                compare(predicted, reference, t) for t in (0.30, 0.60, 1.00)
            ]
        if args.include_centers:
            entry["furniture"] = predicted
    print(json.dumps(results, indent=2, allow_nan=False))
