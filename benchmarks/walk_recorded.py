"""Offline evaluation on independently posed RGB scans from ARKitScenes.

Only the benchmark reads the survey mesh (to stand in for the user's four
corners). Labels are opened after reconstruction. Nothing in Vision loads
dataset assets or receives object labels, point clouds or LiDAR depth.
"""

import argparse
import csv
import json
import sys
from math import atan, atan2, cos, degrees, hypot, sin
from pathlib import Path
from zipfile import ZipFile

import cv2
import numpy as np
import walk_contract
from app import Metadata
from scipy.optimize import linear_sum_assignment
from walk import Camera, reconstruct

# First scan of each of the first six distinct Validation visit IDs in metadata.csv.
VISITS = ("41069021", "41069042", "41069048", "41125696", "41125718", "41125756")
DEVELOPMENT = ("40777060", "40777065", "40777073")
TAXONOMY = {
    "cabinet": ("cabinet", "dresser", "locker", "wardrobe", "nightstand", "counter"),
    "shelf": ("bookshelf", "bookcase_low"),
    "refrigerator": ("fridge",),
    "sofa": ("sofa",),
    "bed": ("bed",),
    "stool": ("stool",),
    "chair": ("chair", "armchair", "office_chair", "lecture_seat"),
    "table": ("desk", "student_desk", "teacher_desk", "coffee_table", "table"),
    "sink": ("sink",),
    "washer": ("washing_machine",),
    "oven": ("oven",),
    "tv_monitor": ("monitor", "tv"),
}


def envelope(mesh):
    header, raw = mesh.split(b"end_header\n", 1)
    if b"format binary_little_endian" not in header:
        raise ValueError("Unexpected mesh")
    n = int(header.split(b"element vertex ")[1].split()[0])
    xyz = np.frombuffer(raw, dtype="<f4", count=4 * n).reshape(n, 4)[::12, :3]
    # Minimum-area trimmed rectangle. Floor measured on the low tail.
    best = None
    for theta in np.deg2rad(np.arange(0, 90, 1)):
        axes = np.array([[cos(theta), sin(theta)], [sin(theta), -cos(theta)]])
        lo, hi = np.percentile(xyz[:, :2] @ axes.T, [0.5, 99.5], axis=0)
        area = np.prod(hi - lo)
        if best is None or area < best[0]:
            best = area, axes, lo, hi
    return (*best[1:], float(np.percentile(xyz[:, 2], 1)))


def scan(archive, video):
    base = f"{video}/{video}"
    axes, lo, hi, floor = envelope(archive.read(base + "_3dod_mesh.ply"))
    folder = base + "_frames/"
    traj = np.loadtxt(archive.open(folder + "lowres_wide.traj"))
    available = {
        name.split("_")[-1][:-4]: name
        for name in archive.namelist()
        if name.startswith(folder + "lowres_wide/") and name.endswith(".png")
    }
    # RGB-D optical convention is X right, Y down, Z forward.
    choices = []
    for stamp, name in sorted(available.items(), key=lambda entry: float(entry[0])):
        t = float(stamp)
        row = traj[np.argmin(abs(traj[:, 0] - t))]
        if abs(row[0] - t) > 0.005:
            continue
        pose = cv2.Rodrigues(row[1:4])[0].T
        origin = -pose @ row[4:]
        xy = axes @ origin[:2] - lo
        height = origin[2] - floor
        if not (0.4 <= height <= 3 and np.all(xy >= 0) and np.all(xy <= hi - lo)):
            continue
        front = pose[:, 2]
        if abs(front[2]) > 0.77:
            continue
        # Rotate the pixels until the image's up axis is closest to gravity.
        right, down = pose[:, 0], pose[:, 1]
        k = int(np.argmax([-down[2], right[2], down[2], -right[2]]))
        for _ in range(k):
            right, down = down, -right
        if abs(right[2]) > 0.23:
            continue
        forward = axes @ front[:2]
        key = np.r_[front, xy / 2]
        choices.append(
            (key, name, stamp, k, xy, height, forward, front[2], right[2], -down[2])
        )
    if len(choices) < 16:
        raise ValueError("Insufficient upright views")
    # Spread the fixed budget over directions and positions, independent of detections.
    selected = [0]
    keys = np.array([v[0] for v in choices])
    for _ in range(15):
        distances = np.linalg.norm(keys[:, None] - keys[selected], axis=2)
        selected.append(int(np.argmax(distances.min(axis=1))))
    frames = []
    images = []
    for idx in sorted(selected):
        _, name, stamp, k, xy, height, forward, vertical, rz, uz = choices[idx]
        intrinsic = archive.read(
            folder + f"lowres_wide_intrinsics/{video}_{stamp}.pincam"
        )
        w, h, fx, fy, cx, cy = map(float, intrinsic.split())
        image = cv2.imdecode(
            np.frombuffer(archive.read(name), np.uint8), cv2.IMREAD_COLOR
        )
        if image.shape[:2] != (h, w):
            raise ValueError("Camera resolution mismatch")
        for _ in range(k):
            cx, cy = cy, w - 1 - cx
            w, h, fx, fy = h, w, fy, fx
        im = np.ascontiguousarray(np.rot90(image, k))
        images.append(im)
        frames.append(
            {
                "index": len(frames),
                "filename": f"f{len(frames)}.jpg",
                "azimuth_deg": degrees(atan2(forward[0], -forward[1])) % 360,
                "pitch_deg": degrees(atan2(vertical, hypot(*forward))),
                "roll_deg": degrees(atan2(rz, uz)),
                "camera": {
                    "x_m": float(xy[0]),
                    "y_m": float(xy[1]),
                    "height_m": float(height),
                    "fx": fx / w,
                    "fy": fy / h,
                    "cx": (cx + 0.5) / w,
                    "cy": (cy + 0.5) / h,
                },
            }
        )
    meta = Metadata.model_validate(
        {
            "frames": frames,
            "room_name": "Survey",
            "building_id": "independent",
            "request_id": "replay",
            "mode": "walk",
            "declared_dimensions_m": {
                "width": float(hi[0] - lo[0]),
                "depth": float(hi[1] - lo[1]),
            },
            "capture_fov_deg": degrees(2 * atan(0.5 / frames[0]["camera"]["fx"])),
        }
    )
    for f, idx in zip(meta.frames, sorted(selected)):
        _, _, _, _, _, _, forward, z, rz, uz = choices[idx]
        c = Camera.from_frame(f)
        np.testing.assert_allclose(c.front, [*forward, z], atol=1e-6)
        np.testing.assert_allclose([c.right[2], c.up[2]], [rz, uz], atol=1e-6)
    return meta, images, axes, lo


def score(archive, video, items, axes, lo, frames=()):
    annotations = json.loads(archive.read(f"{video}/{video}_3dod_annotation.json"))[
        "data"
    ]
    ref = []
    floor = envelope(archive.read(f"{video}/{video}_3dod_mesh.ply"))[3]
    in_frame = in_box = 0
    for ann in annotations:
        label = ann["label"].replace(" ", "_").replace("/", "_").lower()
        if label not in TAXONOMY:
            continue
        point = ann["segments"]["obbAligned"]["centroid"]
        xy = axes @ point[:2] - lo
        ref.append((label, xy))
        # Diagnostic only. Centre in the frustum does not imply visibility.
        seen = covered = False
        for f, shape, dets in frames:
            c = Camera.from_frame(f)
            relative = np.r_[xy, point[2] - floor] - c.origin
            z = relative @ c.front
            if z <= 0:
                continue
            u = f.camera.cx + f.camera.fx * (relative @ c.right) / z
            v = f.camera.cy - f.camera.fy * (relative @ c.up) / z
            if 0 <= u <= 1 and 0 <= v <= 1:
                seen = True
                for d in dets:
                    l, t, r, b = d.box
                    if (
                        d.label in TAXONOMY[label]
                        and l <= u * shape[1] <= r
                        and t <= v * shape[0] <= b
                    ):
                        covered = True
        in_frame += int(seen)
        in_box += int(covered)
    pred = [
        (label, np.array([obj["x_m"], obj["y_m"]]))
        for obj in items
        for label, types in TAXONOMY.items()
        if obj["type"] in types
    ]
    result = {
        "scan": video,
        "frames": len(frames),
        "centres_in_frame": in_frame,
        "centres_in_matching_box": in_box,
        "annotated": len(ref),
        "predicted": len(pred),
        "other": len(items) - len(pred),
    }
    for cm in [30, 60]:
        cost = np.full((len(ref), len(pred)), 1e4)
        for i, (label, p) in enumerate(ref):
            for j, (kind, q) in enumerate(pred):
                dist = np.linalg.norm(p - q)
                if label == kind and dist <= cm / 100:
                    cost[i, j] = dist
        errors = cost[linear_sum_assignment(cost)]
        valid = errors[errors < 1e4]
        result[f"matches_{cm}cm"] = len(valid)
        result[f"mean_{cm}cm"] = round(float(valid.mean()), 4) if len(valid) else None
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument("--check-input", action="store_true")
    parser.add_argument("--development", action="store_true")
    args = parser.parse_args()
    if not args.check_input:
        from models import Yolo
        from quality import Assisted

        detector = Assisted(Yolo())
    writer = None
    for video in DEVELOPMENT if args.development else VISITS:
        with ZipFile(args.folder / f"{video}.zip") as archive:
            meta, images, axes, lo = scan(archive, video)
            if args.check_input:
                print(video, len(images), meta.declared_dimensions_m)
                continue
            frames = [
                (f, im.shape, detector.analyze(im, f, meta))
                for f, im in zip(meta.frames, images)
            ]
            floor, openings, items = reconstruct(meta, frames)
            row = score(archive, video, items, axes, lo, frames)
            row["valid"] = walk_contract.valid(floor, openings, items)
            if writer is None:
                writer = csv.DictWriter(
                    sys.stdout, fieldnames=row.keys(), lineterminator="\n"
                )
                writer.writeheader()
            writer.writerow(row)
            sys.stdout.flush()


if __name__ == "__main__":
    main()
