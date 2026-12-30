"""Compare both local inference profiles on an archived burst, without network I/O."""

import argparse
import json
from itertools import combinations
from pathlib import Path

from app import Metadata
from geometry import _area, _intersection_area, fuse
from models import Yolo
from quality import Assisted
from spike import burst_frames


def footprint(item):
    w, d = item["w_m"], item["d_m"]
    if item["wall_id"] in {"W2", "W4"}:
        w, d = d, w
    return item["x_m"], item["y_m"], w, d


def indicators(furniture, review):
    boxes = list(map(footprint, furniture))
    return {
        "items": len(boxes),
        "overlapping_pairs": sum(
            _intersection_area(a, b) >= 0.5 * min(_area(a), _area(b)) - 1e-8
            for a, b in combinations(boxes, 2)
        ),
        "depth_positions": sum(v["placement"] == "depth" for v in review.values()),
        "possible_background": sum(
            v["placement"] == "background" for v in review.values()
        ),
    }


def compare(directory, detector, enhanced):
    meta = Metadata.model_validate_json((directory / "metadata.json").read_text())
    rows = {}
    for key, predict in (
        ("baseline", lambda image, frame, meta: detector(image)),
        ("quality", enhanced.analyze),
    ):
        observations = [
            (frame, image.shape, predict(image, frame, meta))
            for frame, image in burst_frames(directory)
        ]
        review = {}
        _, openings, items = fuse(meta, observations, review=review)
        rows[key] = {"openings": len(openings), **indicators(items, review)}
    return rows


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", nargs="+", type=Path)
    args = parser.parse_args()
    base = Yolo()
    enhanced = Assisted(base)
    print(
        json.dumps(
            [compare(folder, base, enhanced) for folder in args.archive], indent=2
        )
    )
