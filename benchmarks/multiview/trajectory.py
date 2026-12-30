"""Camera fit diagnostics without images, room coordinates or absolute scale."""

import argparse
import json
from pathlib import Path

import numpy as np
from app import Metadata
from heading import difference, headings


def report(folder, cache, index):
    m = Metadata.model_validate_json((folder / "metadata.json").read_text())
    with np.load(cache / str(index) / "geometry.npz", allow_pickle=False) as data:
        ex, z = data["extrinsics"], data["depth"]
        r, _ = headings(
            ex[:, :, :3],
            [f.pitch_deg for f in m.frames],
            [f.roll_deg for f in m.frames],
        )
        centers = np.einsum("nji,nj->ni", ex[:, :, :3], -ex[:, :, 3])
        radius = np.median(np.linalg.norm(centers - np.mean(centers, axis=0), axis=-1))
        return {
            "scene": index,
            "cache": cache.name,
            "yaw_residual_deg": difference(r, [f.azimuth_deg for f in m.frames])
            .round(2)
            .tolist(),
            "radius_over_z": round(float(radius / np.median(z)), 4),
        }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", action="append", type=Path, required=True)
    parser.add_argument("archive", nargs="+", type=Path)
    args = parser.parse_args()
    for i, folder in enumerate(args.archive):
        for cache in args.cache:
            print(json.dumps(report(folder, cache, i), allow_nan=False))
