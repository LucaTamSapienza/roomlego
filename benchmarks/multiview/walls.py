"""Count same-frame wall conflicts on local manual captures. Print aggregates only."""

import argparse
import json
from collections import defaultdict
from itertools import combinations
from pathlib import Path
from statistics import mean

from app import Metadata
from compare_quality import footprint, indicators
from geometry import _area, _intersection_area, fuse
from models import Yolo
from quality import Assisted
from spike import burst_frames


def groups(items, review):
    """Match the pending proposals offered in Android's per-photo checklist."""
    distant = defaultdict(set)
    outside = defaultdict(list)
    for item in items:
        evidence = review.get(item["id"])
        if not evidence or not item.get("needs_review"):
            continue
        index = evidence["frame"]
        if evidence["placement"] == "background":
            distant[index].add(item["id"])
        elif evidence["placement"] == "outside_room":
            outside[index].append(item)
    for index, proposals in outside.items():
        for left, right in combinations(proposals, 2):
            if left["type"] == right["type"]:
                continue
            a, b = footprint(left), footprint(right)
            if _intersection_area(a, b) >= (0.8 - 1e-12) * min(_area(a), _area(b)):
                distant[index].update((left["id"], right["id"]))
    return [ids for ids in distant.values() if len(ids) >= 2]


def trial(path, detector):
    meta = Metadata.model_validate_json(path.read_text())
    if len(meta.frames) != 8:
        raise ValueError("Expected eight manual frames")
    observations = [
        (frame, image.shape, detector.analyze(image, frame, meta))
        for frame, image in burst_frames(path.parent)
    ]
    review = {}
    _, openings, items = fuse(meta, observations, review=review)
    batches = groups(items, review)
    proposed = set().union(*batches)
    kept = [item for item in items if item["id"] not in proposed]
    return {
        "pitch_mean": round(mean(f.pitch_deg for f in meta.frames), 2),
        "openings": len(openings),
        **indicators(items, review),
        "checklist_sizes": sorted(map(len, batches)),
        "pairs_if_all_excluded": indicators(kept, {})["overlapping_pairs"],
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("metadata", nargs="+", type=Path)
    model = Assisted(Yolo())
    for path in parser.parse_args().metadata:
        print(json.dumps(trial(path, model)), flush=True)
