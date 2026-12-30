"""Metric camera position and classroom estimates in the floor-plan frame."""

from itertools import product
from math import cos, radians, sin, tan
from typing import NamedTuple

import numpy as np


class Lens(NamedTuple):
    x: float
    y: float
    height: float

    def wall_axes(self, wall, w, d):
        """Offset along the wall and perpendicular distance to it."""
        return (
            (self.x, self.y),
            (self.y, w - self.x),
            (w - self.x, d - self.y),
            (d - self.y, self.x),
        )[wall]


def lens_position(calibration, frame):
    yaw = radians(frame.azimuth_deg)
    return Lens(
        calibration.x_m + calibration.radius_m * sin(yaw),
        calibration.y_m - calibration.radius_m * cos(yaw),
        calibration.camera_height_m,
    )


_CORNERS = np.array(list(product((-1, 1), repeat=3)))


def from_top(
    box,
    shape,
    pose,
    fov,
    size,
    camera,
    *,
    check=False,
    occluded=False,
    rear_backrest=False,
):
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
    normals = np.array(planes)
    half = np.array(size) * 0.5
    solid = _CORNERS * half
    solid[:, 2] += half[2] - camera[2]
    shapes = [solid]
    if rear_backrest:
        # A seat facing W1 only reaches its full height along the rear.
        # Compare this hypothesis with the solid envelope in image space.
        chair = solid.copy()
        chair[chair[:, 1] < 0, 2] = np.minimum(
            chair[chair[:, 1] < 0, 2], half[2] - camera[2]
        )
        shapes.append(chair)
    best = None
    for corners in shapes:
        center = _solve(normals, corners, direction)
        if center is None:
            continue
        if not check:
            return np.array(camera[:2]) + center
        # A cropped side must remain outside the frame. Check each observed
        # edge, including the base whenever no other object hides the feet.
        points = corners + np.array([*center, 0])
        z = points @ direction
        if np.min(z) <= 0.05:
            continue
        u = width / 2 + focal * (points @ right_ray) / z
        v = height / 2 - focal * (points @ up_ray) / z
        delta = (
            np.array(
                [max(0, u.min()), v.min(), min(width, u.max()), min(height, v.max())]
            )
            - box
        )
        if occluded:
            delta[3] = min(0, delta[3])
        ew = max(0.022 * width, 0.18 * (right - left))
        eh = max(0.025 * height, 0.17 * (box[3] - top))
        errors = np.abs(delta) / [ew, eh, ew, eh]
        if errors.max() > 1:
            continue
        score = errors @ errors
        if best is None or score < best[0]:
            best = (score, center)
    return None if best is None else np.array(camera[:2]) + best[1]


def _solve(normals, corners, direction):
    # For each observed edge the outward normal touches the most extreme
    # corner. Solve the top plane with each unclipped lateral plane.
    rhs = -np.max(normals @ corners.T, axis=1)
    estimates = []
    for i in range(1, len(normals)):
        matrix = normals[[0, i], :2]
        if abs(np.linalg.det(matrix)) < 0.05:
            return None
        estimates.append(np.linalg.solve(matrix, rhs[[0, i]]))
    if np.linalg.norm(estimates[0] - estimates[-1]) > 0.4:
        return None
    center = np.mean(estimates, axis=0)
    if direction[:2] @ center < 0.5 or np.linalg.norm(center) > 8:
        return None
    return center
