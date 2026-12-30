"""Paired yaw recovery under a known linear IMU drift, in degrees."""

import argparse
import json
from pathlib import Path

import numpy as np
from app import Metadata
from heading import corrected, difference
from spike import burst_frames
from sweep import extract, inspect_sweep, refine


def run(folder, cache, index):
    m = Metadata.model_validate_json((folder / "metadata.json").read_text())
    frames = list(burst_frames(folder))
    features = [extract(image) for _, image in frames]
    truth = np.array([frame.azimuth_deg for frame, _ in frames])
    with np.load(cache / str(index) / "geometry.npz", allow_pickle=False) as data:
        ex, k, width = data["extrinsics"], data["intrinsics"], data["depth"].shape[-1]
    for drift in [0] if index < 2 else [0, -12, -6, 6, 12]:
        noise = np.linspace(0, drift, len(frames))
        obs = [
            (
                f.model_copy(update={"azimuth_deg": float((a + b) % 360)}),
                image.shape,
                [],
            )
            for (f, image), a, b in zip(frames, truth, noise)
        ]
        poses = [p for p, _, _ in obs]
        pairs, delta = inspect_sweep(obs, features, m.capture_fov_deg)
        fit = corrected(poses, ex, k, width, m.capture_fov_deg)
        fused, source = (
            refine(poses, pairs, delta, lambda fit=fit: fit)
            if len(frames) == 16
            else (poses, "imu")
        )

        def mae(v):
            return round(float(np.abs(v).mean()), 3)

        print(
            json.dumps(
                {
                    "scene": index,
                    "drift": drift,
                    "frames": len(obs),
                    "supported_seams": sum(p is not None for p in pairs),
                    "sift_applied": delta is not None,
                    "omega_applied": poses is not fit,
                    "source": source,
                    "gated": mae(difference([p.azimuth_deg for p in fused], truth)),
                    "raw": mae(noise),
                    "sift": mae(noise if delta is None else noise + delta),
                    "omega": mae(difference([p.azimuth_deg for p in fit], truth)),
                }
            )
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cache", type=Path)
    parser.add_argument("archive", type=Path, nargs="+")
    args = parser.parse_args()
    for i, folder in enumerate(args.archive):
        run(folder, args.cache, i)
