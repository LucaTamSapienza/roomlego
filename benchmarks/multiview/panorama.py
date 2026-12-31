"""Generate paired portrait sweeps from a local 2:1 HDR panorama (no upload)."""

import argparse
import json
from pathlib import Path

import cv2
import numpy as np


def render(pano, yaw, fov=54.0, pitch=-10.0, width=720, height=960):
    # Equidistant yaw steps, pinhole projection and no translation or parallax.
    f = width / (2 * np.tan(np.deg2rad(fov / 2)))
    u, v = np.meshgrid(
        (np.arange(width) - width / 2) / f, (height / 2 - np.arange(height)) / f
    )
    p = np.deg2rad(pitch)
    z = np.cos(p) - np.sin(p) * v
    lon = np.arctan2(u, z) + np.deg2rad(yaw)
    lat = np.arctan2(v * np.cos(p) + np.sin(p), np.hypot(u, z))
    x = (0.5 + lon / (2 * np.pi)) * pano.shape[1]
    y = (0.5 - lat / np.pi) * pano.shape[0]
    return cv2.remap(
        pano, x.astype("f"), y.astype("f"), cv2.INTER_LINEAR, borderMode=cv2.BORDER_WRAP
    )


def generate(path, target, count, dims, pitch=-10):
    pano = cv2.imread(str(path), cv2.IMREAD_UNCHANGED)
    if pano is None or pano.shape[1] != 2 * pano.shape[0]:
        raise ValueError("Expected a 2:1 panorama")
    if pano.dtype != np.uint8:
        pano = np.maximum(0, pano)
        pano = pano / max(1e-6, np.percentile(pano, 60)) * 0.25
        pano = (255 * (pano / (1 + pano)) ** (1 / 2.2)).astype(np.uint8)
    target.mkdir(parents=True, exist_ok=True)
    frames = []
    for i in range(count):
        yaw = i * 360 / count
        name = f"f{i}.jpg"
        if not cv2.imwrite(
            str(target / name),
            render(pano, yaw, pitch=pitch),
            [cv2.IMWRITE_JPEG_QUALITY, 90],
        ):
            raise OSError("Could not save frame")
        frames.append(
            {
                "index": i,
                "filename": name,
                "azimuth_deg": yaw,
                "pitch_deg": pitch,
                "roll_deg": 0,
            }
        )
    manifest = {
        "request_id": "offline",
        "room_name": "Panorama",
        "building_id": "synthetic",
        "mode": "assisted",
        "capture_fov_deg": 54,
        "frames": frames,
        "declared_dimensions_m": {"width": dims[0], "depth": dims[1]},
    }
    (target / "metadata.json").write_text(json.dumps(manifest))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("panorama", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--size", type=float, nargs=2, default=(5, 3.5))
    parser.add_argument(
        "--pitch",
        type=float,
        default=-10,
        help="Camera tilt in degrees, negative looks down",
    )
    args = parser.parse_args()
    for n in (8, 16):
        generate(args.panorama, args.output / str(n), n, args.size, args.pitch)
