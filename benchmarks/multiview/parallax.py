"""Known rotation in a textured shoebox. Cache only the 16 angular discrepancies."""

import argparse
import json
from pathlib import Path

import cv2
import numpy as np
from app import Frame
from quality import _rays
from sweep import extract, inspect_sweep


def shot(texture, pose, radius, sides, fov=54):
    w, h = 540, 720
    v, u = np.mgrid[:h, :w].astype("f")
    directions = _rays(u, v, pose, (h, w), fov)
    yaw = np.deg2rad(pose.azimuth_deg)
    lens = (float(radius * np.sin(yaw)), float(-radius * np.cos(yaw)), 0)
    # Intersect the rays with four real planes, floor and ceiling. Project
    # their hits back into the reference texture, taken at the pivot.
    spans = (*sides, 2.9)
    with np.errstate(divide="ignore"):
        distances = [
            ((s / 2) - b * np.sign(a)) / np.abs(a)
            for a, b, s in zip(directions, lens, spans)
        ]
    t = np.minimum.reduce(distances)
    x, y, z = [a * t + b for a, b in zip(directions, lens)]
    lon = np.arctan2(x, -y)
    lat = np.arctan2(z, np.hypot(x, y))
    image = cv2.remap(
        texture,
        (0.5 + lon / (2 * np.pi)) * texture.shape[1],
        (0.5 - lat / np.pi) * texture.shape[0],
        cv2.INTER_LINEAR,
        borderMode=cv2.BORDER_WRAP,
    )
    ok, blob = cv2.imencode(".jpg", image, [cv2.IMWRITE_JPEG_QUALITY, 87])
    if not ok:
        raise OSError("JPEG error")
    return cv2.imdecode(blob, cv2.IMREAD_COLOR)


def runs(path):
    texture = np.maximum(0, cv2.imread(str(path), cv2.IMREAD_UNCHANGED))
    texture *= 0.25 / np.percentile(texture, 60)
    texture = (255 * (texture / (1 + texture)) ** (1 / 2.2)).astype(np.uint8)
    for sides in ((5, 4), (9, 3)):
        for cm in (0, 5, 10, 20, 30):
            for drift in (0, -9, 9):
                rng = np.random.default_rng(413)
                observations, features = [], []
                for i in range(16):
                    target = i * 22.5 + (rng.uniform(-1.5, 1.5) if i else 0)
                    pose = Frame(
                        index=i,
                        filename=f"f{i}.jpg",
                        azimuth_deg=(target - drift * i / 15) % 360,
                        pitch_deg=rng.uniform(-12, -8),
                        roll_deg=rng.uniform(-3, 3),
                    )
                    image = shot(texture, pose, cm / 100, sides)
                    features.append(extract(image))
                    observations.append(
                        (
                            pose.model_copy(update={"azimuth_deg": target}),
                            image.shape,
                            (),
                        )
                    )
                pairs, _ = inspect_sweep(observations, features, 54)
                yield {
                    "sides": sides,
                    "cm": cm,
                    "drift": drift,
                    "steps": [None if p is None else round(p[0], 5) for p in pairs],
                }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("panorama", nargs="+", type=Path)
    args = parser.parse_args()
    cv2.setNumThreads(3)
    for i, path in enumerate(args.panorama):
        for row in runs(path):
            print(json.dumps({"texture": i, **row}, allow_nan=False), flush=True)
