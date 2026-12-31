"""Compare opening detectors on fixed panorama rays, independent of furniture and pose estimation."""

import argparse
import csv
import json
import math
from pathlib import Path
from types import SimpleNamespace

from apertures import PROMPTS, refine
from geometry import fuse

# Approximate hand labels in the original panorama coordinates, never used by Vision.
# A glazed panel counts as one window, even if a door handle is not visible.
REFERENCE = {
    "small_empty_room_1": "w38 d200",
    "small_empty_room_3": "d200",
    "small_empty_room_4": "w38 d238",
    "small_empty_room_2": "d241",
    "unfinished_office": "w34 d236",
    "small_empty_house": "w347 d10 w32 w68 d125 d149 w200 d256",
}


def heading(opening, meta):
    room = meta.declared_dimensions_m
    half = room.width / 2, room.depth / 2
    i = int(opening["wall_id"][1:]) - 1
    angle = math.atan2(opening["offset_m"] - half[i % 2], half[(i + 1) % 2])
    return (90 * i + math.degrees(angle)) % 360


def matches(targets, predictions):
    # Maximum one-to-one matching. A second detection cannot earn credit twice.
    owner = {}

    def assign(i, seen):
        label, angle = targets[i]
        for j, (kind, bearing) in enumerate(predictions):
            if (
                label != kind
                or abs(math.remainder(angle - bearing, 360)) > 15
                or j in seen
            ):
                continue
            seen.add(j)
            if j not in owner or assign(owner[j], seen):
                owner[j] = i
                return True
        return False

    return sum(assign(i, set()) for i in range(len(targets)))


def compare(scene, meta, frames):
    targets = [(x[0], int(x[1:])) for x in REFERENCE[scene].split()]
    for guided in (False, True):
        data = [(f, s, refine(a, b, s) if guided else a) for f, s, a, b in frames]
        result = fuse(meta, data, guided_openings=guided)[1]
        estimates = [(o["type"][0], heading(o, meta)) for o in result]
        hits = matches(targets, estimates)
        yield {
            "scene": scene,
            "version": "0.15" if guided else "0.14",
            "reference": REFERENCE[scene],
            "predicted": " ".join(
                f"{kind}{round(angle) % 360}" for kind, angle in estimates
            ),
            "matched": hits,
            "extra": len(estimates) - hits,
            "missed": len(targets) - hits,
        }


def render_results(path, read):
    with path.open("w", newline="") as output:
        writer = None
        for scene in REFERENCE:
            for row in compare(scene, *read(scene)):
                if writer is None:
                    writer = csv.DictWriter(output, fieldnames=row, lineterminator="\n")
                    writer.writeheader()
                writer.writerow(row)


def main():
    from app import decode
    from models import Yolo
    from quality import Assisted

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    detector = Yolo()
    model = Assisted(detector)

    def read(scene):
        folder = args.root / scene / "16"
        info = json.loads((folder / "metadata.json").read_text())
        if len(info["frames"]) != 16:
            raise ValueError(f"{scene} requires 16 frames")
        meta = SimpleNamespace(
            declared_dimensions_m=SimpleNamespace(**info["declared_dimensions_m"]),
            capture_fov_deg=info["capture_fov_deg"],
            calibration=None,
        )
        frames = []
        for f in info["frames"]:
            image = decode((folder / f["filename"]).read_bytes())
            raw = detector(image)
            extra = detector.aperture_pass(image, model.aperture_tensor, PROMPTS)
            frames.append((SimpleNamespace(**f), image.shape, raw, extra))
        return meta, frames

    render_results(args.output, read)


if __name__ == "__main__":
    main()
