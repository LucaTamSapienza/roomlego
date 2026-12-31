"""Private 16-view replay with fixed inputs. Only aggregate indicators go to stdout."""

import argparse
import csv
import os
import sys
from itertools import combinations
from pathlib import Path
from unittest.mock import patch

import long_tracks
from app import Metadata, decode
from compare_quality import footprint, indicators
from geometry import _intersection_area, fuse
from models import Depth, Yolo
from quality import Assisted, add_depth
from sweep import guided


def variants(meta, observations, seams, profile):
    for name in ("prior", "outline", "corner", "seams", "combined"):
        use_outline = name not in ("prior", "seams")
        use_corner = name in ("corner", "combined")
        use_matches = name in ("seams", "combined")
        with (
            patch.object(
                long_tracks,
                "associate",
                long_tracks.associate if use_outline else lambda views, *_: views,
            ),
            patch.object(
                long_tracks,
                "_corner",
                long_tracks._corner if use_corner else lambda *_: None,
            ),
        ):
            review = {}
            _, openings, items = fuse(
                meta, observations, review=review, seams=seams if use_matches else None
            )
        boxes = [footprint(item) for item in items if item["type"] == "sofa"]
        yield {
            "profile": profile,
            "variant": name,
            "openings": len(openings),
            **indicators(items, review),
            "sofa_pieces": len(boxes),
            "overlapping_sofas": sum(
                _intersection_area(a, b) > 0.0005 for a, b in combinations(boxes, 2)
            ),
            "corner_sections": sum(
                v["placement"] == "corner_section" for v in review.values()
            ),
        }


def compare(folder):
    meta = Metadata.model_validate_json((folder / "metadata.json").read_text())
    if len(meta.frames) != 16 or meta.calibration is not None:
        raise ValueError("Serve un video guidato senza calibrazione")
    files = {}
    for i, frame in enumerate(meta.frames):
        path = folder / f"f{i}.jpg"
        if frame.filename != path.name or path.is_symlink():
            raise ValueError("Sequenza non valida")
        files[path.name] = path.read_bytes()

    seams = {}
    frames, source = guided(
        meta, files, decode, os.getenv("ROOMLEGO_OMEGA"), seams=seams
    )
    print(f"heading={source}, seams={len(seams)}", file=sys.stderr)
    assisted = Assisted(Yolo())
    profiles = {
        "yolo": [],
        "clip": [],
        "small": [],
        "base": [],
        "base_scale_140pct": [],
    }
    small = Depth()
    dims = meta.declared_dimensions_m
    scaled = meta.model_copy(
        update={
            "declared_dimensions_m": dims.model_copy(
                update={"width": dims.width * 1.4, "depth": dims.depth * 1.4}
            )
        }
    )
    for frame in frames:
        image = decode(files.pop(frame.filename))
        raw = assisted.detector(image)
        scored = assisted._recognize(image, raw)
        base = assisted.depth.unmasked(image)
        for key, detections in (
            ("yolo", raw),
            ("clip", scored),
            ("small", add_depth(scored, small.unmasked(image), frame, meta)),
            ("base", add_depth(scored, base, frame, meta)),
            ("base_scale_140pct", add_depth(scored, base, frame, scaled)),
        ):
            profiles[key].append((frame, image.shape, detections))
    for label, rows in profiles.items():
        yield from variants(
            scaled if label == "base_scale_140pct" else meta, rows, seams, label
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()
    writer = None
    for row in compare(args.archive):
        if writer is None:
            writer = csv.DictWriter(sys.stdout, fieldnames=row, lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
