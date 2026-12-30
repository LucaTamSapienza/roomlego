"""Measure multi-view pose recovery against headings. No spatial data in stdout."""

import argparse
import json
from pathlib import Path
from time import perf_counter

import numpy as np


def pose_metrics(extrinsics, intrinsics, shape, headings, horizontal_fov):
    # R maps world to camera. Rows 0 and 2 of R0 give right and forward.
    rotation = extrinsics[:, :, :3]
    relative = rotation @ rotation[0].T
    predicted = np.rad2deg(np.arctan2(relative[:, 2, 0], relative[:, 2, 2]))
    error = (predicted - (np.array(headings) - headings[0]) + 180) % 360 - 180
    # Forward directions are measured in the pitched first camera. Also compare
    # unsigned inter-camera angles, which are invariant to the global frame.
    fov = np.rad2deg(2 * np.arctan(shape[-1] / (2 * intrinsics[:, 0, 0])))
    return {
        "heading_mae_deg": round(float(np.abs(error[1:]).mean()), 2),
        "heading_max_deg": round(float(np.abs(error).max()), 2),
        "fov_median_deg": round(float(np.median(fov)), 2),
        "fov_absolute_error_deg": round(float(np.abs(fov - horizontal_fov).mean()), 2),
    }


def rotation_error(extrinsics, frames):
    # OpenCV camera-to-world axes in a common right-handed east/down/north frame.
    def basis(frame):
        y, p, r = np.deg2rad(
            [frame.get(k, 0) for k in ("azimuth_deg", "pitch_deg", "roll_deg")]
        )
        side = np.array([np.cos(y), 0, -np.sin(y)])
        up = np.array([-np.sin(y) * np.sin(p), -np.cos(p), -np.cos(y) * np.sin(p)])
        forward = np.array([np.sin(y) * np.cos(p), -np.sin(p), np.cos(y) * np.cos(p)])
        return np.stack(
            (
                side * np.cos(r) + up * np.sin(r),
                side * np.sin(r) - up * np.cos(r),
                forward,
            )
        )

    reference = np.stack([basis(f) for f in frames])
    predicted = extrinsics[:, :, :3]

    def angles(a, b):
        diff = a @ b.transpose(0, 2, 1)
        return np.rad2deg(
            np.arccos(np.clip((np.trace(diff, axis1=1, axis2=2) - 1) / 2, -1, 1))
        )

    def step(v):
        return np.roll(v, -1, axis=0) @ v.transpose(0, 2, 1)

    adjacent = angles(step(reference), step(predicted))
    relative = angles(reference @ reference[0].T, predicted @ predicted[0].T)[1:]
    return {
        "step_median_deg": round(float(np.median(adjacent)), 2),
        "step_max_deg": round(float(adjacent.max()), 2),
        "rotation_mean_deg": round(float(relative.mean()), 2),
        "rotation_max_deg": round(float(relative.max()), 2),
    }


def run(predictor, path, resolution, cache=None):
    import mlx.core as mx

    meta = json.loads((path / "metadata.json").read_text())
    frames = sorted(meta["frames"], key=lambda f: f["index"])
    images = [path / f"f{i}.jpg" for i in range(len(frames))]
    if not 6 <= len(frames) <= 24 or any(
        f["index"] != i or f["filename"] != image.name or image.is_symlink()
        for i, (f, image) in enumerate(zip(frames, images))
    ):
        raise ValueError("Invalid archive")
    mx.clear_cache()
    mx.reset_peak_memory()
    start = perf_counter()
    output = predictor.infer([str(p) for p in images])
    mx.eval(
        output["depth"],
        output["depth_conf"],
        output["extrinsics"],
        output["intrinsics"],
    )
    elapsed = perf_counter() - start
    peak = mx.get_peak_memory()
    ex, k = (np.array(output[name]) for name in ("extrinsics", "intrinsics"))
    if cache:
        cache.mkdir(mode=0o700, parents=True, exist_ok=True)
        np.savez(
            cache / "geometry.npz",
            extrinsics=ex,
            intrinsics=k,
            depth=np.array(output["depth"]),
            confidence=np.array(output["depth_conf"]),
        )
    return {
        "frames": len(images),
        "resolution": resolution,
        "inference_s": round(elapsed, 3),
        "mlx_peak_gb": round(peak / 1e9, 3),
        **pose_metrics(
            ex,
            k,
            output["depth"].shape,
            [f["azimuth_deg"] for f in frames],
            meta["capture_fov_deg"],
        ),
        **rotation_error(ex, frames),
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("weights", type=Path)
    parser.add_argument("archive", nargs="+", type=Path)
    parser.add_argument("--resolution", type=int, default=384)
    parser.add_argument(
        "--private-cache",
        type=Path,
        help="Local directory outside Git for optional geometry",
    )
    args = parser.parse_args()
    from mlx_vlm.models.vggt_omega.generate import (
        VGGTOmegaPredictor,
        VGGTOmegaProcessor,
    )
    from mlx_vlm.utils import load_model

    if args.private_cache and any(
        (p / ".git").exists()
        for p in [args.private_cache.resolve(), *args.private_cache.resolve().parents]
    ):
        parser.error("Choose a private cache outside Git")
    model = load_model(args.weights.resolve())
    processor = VGGTOmegaProcessor.from_pretrained(
        args.weights.resolve(), image_resolution=args.resolution
    )
    predictor = VGGTOmegaPredictor(model, processor)
    for i, path in enumerate(args.archive):
        cache = args.private_cache / str(i) if args.private_cache else None
        row = run(predictor, path, args.resolution, cache)
        print(json.dumps({"scene": i, **row}, allow_nan=False), flush=True)
