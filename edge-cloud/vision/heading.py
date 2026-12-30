"""Estimate yaw from joint relative rotations and the phone's gravity vector."""

import numpy as np


def difference(a, b):
    return (np.asarray(a) - b + 180) % 360 - 180


def headings(rotations, pitch, roll):
    # The rows of the OpenCV rotation are right, down and forward. Gravity
    # supplies a common vertical even when the first shot was pitched down.
    p, r = np.deg2rad(pitch), np.deg2rad(roll)
    up = np.stack((np.sin(r) * np.cos(p), -np.cos(r) * np.cos(p), np.sin(p)), axis=1)
    votes = np.einsum("ni,nij->nj", up, rotations)
    gravity = np.median(votes, axis=0)
    gravity /= max(1e-8, np.linalg.norm(gravity))
    tilt = np.rad2deg(np.arccos(np.clip(votes @ gravity, -1, 1)))
    forward = rotations[:, 2, :]
    right = np.cross(forward[0], gravity)
    right /= max(1e-8, np.linalg.norm(right))
    north = np.cross(gravity, right)
    return np.rad2deg(np.arctan2(forward @ right, forward @ north)), tilt


def corrected(frames, extrinsics, intrinsics, width, fov):
    y = np.array([f.azimuth_deg for f in frames])
    raw, tilt = headings(
        extrinsics[:, :, :3],
        [f.pitch_deg for f in frames],
        [f.roll_deg for f in frames],
    )
    residual = difference(raw + y[0], y)
    lens = np.rad2deg(2 * np.arctan2(width / 2, intrinsics[:, 0, 0]))
    # Reject the entire fit if gravity or the camera disagrees, or an adjacent
    # pair jumps. Preserve the first bearing and leave tiny corrections alone.
    if (
        not np.isfinite([residual, tilt, lens]).all()
        or np.max(tilt) > 5
        or np.max(np.abs(lens - fov)) > 6
        or np.max(np.abs(residual)) > 15
        or np.max(np.abs(np.diff(residual))) > 6
        or np.max(np.abs(residual)) < 2
    ):
        return frames
    return [
        f.model_copy(update={"azimuth_deg": float((a + 0.75 * b) % 360)})
        for f, a, b in zip(frames, y, residual)
    ]


def has_headroom():
    """Skip the optional MLX worker when macOS reports memory pressure."""
    import re
    import subprocess

    try:
        report = subprocess.check_output(
            ["/usr/bin/memory_pressure", "-Q"], text=True, timeout=2
        )
        match = re.search(r"(\d+)%", report)
        return bool(match and int(match[1]) >= 25)
    except (OSError, subprocess.SubprocessError):
        return False


def predict(frames, images, fov, root):
    """Isolate MLX from Torch, release the accelerator before YOLO inference."""
    import io
    import os
    import subprocess
    from pathlib import Path

    root = Path(root)
    script = Path(__file__).with_name("omega_worker.py")
    weights = root / "vggt"
    if not (weights / "model.safetensors").is_file() or not has_headroom():
        return None
    data = io.BytesIO()
    np.save(data, np.stack(images), allow_pickle=False)
    try:
        # Keep cloud credentials and endpoint configuration out of the worker.
        proc = subprocess.run(
            [root / "venv-vggt/bin/python", "-I", script, weights],
            input=data.getvalue(),
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            timeout=65,
            check=True,
            env={
                "HOME": os.environ["HOME"],
                "PATH": os.defpath,
                "HF_HUB_OFFLINE": "1",
                "HF_HUB_DISABLE_TELEMETRY": "1",
            },
        )
        with np.load(io.BytesIO(proc.stdout), allow_pickle=False) as out:
            return corrected(frames, out["ex"], out["k"], int(out["width"]), fov)
    except (OSError, ValueError, KeyError, subprocess.SubprocessError):
        return None
