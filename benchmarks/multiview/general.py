"""Evaluate ordinary room matching on independent solids projected at 8 and 16 bearings."""

import csv
import sys
from random import Random
from unittest.mock import patch

import geometry
import room_trials
from link import associate_general


def lounge(seed):
    r = Random(seed)
    objects = []
    for label, x, y, w, d, h, wall in (
        ("sofa", 3, 4.35, 2.1, 0.86, 0.85, 3),
        ("coffee_table", 3, 3.55, 1.1, 0.50, 0.48, 3),
        ("chair", 1.3, 1.35, 0.48, 0.49, 0.9, 1),
        ("chair", 2, 1.35, 0.48, 0.49, 0.9, 1),
        ("chair", 2.7, 1.35, 0.48, 0.49, 0.9, 1),
        ("desk", 2, 0.55, 2, 0.65, 0.75, 1),
        ("wardrobe", 5.55, 1.7, 1.4, 0.64, 2.1, 2),
        ("bookshelf", 0.30, 2.6, 1.1, 0.35, 1.8, 4),
        ("armchair", 0.9, 4, 0.8, 0.76, 0.92, 4),
        ("armchair", 5.0, 4, 0.8, 0.76, 0.92, 2),
    ):
        assert label in geometry.SIZES, label
        objects.append(
            {
                "id": str(len(objects)),
                "type": label,
                "wall_id": f"W{wall}",
                "x_m": x + r.uniform(-0.1, 0.1),
                "y_m": y + r.uniform(-0.1, 0.1),
                "w_m": w,
                "d_m": d,
                "h_m": h,
            }
        )
    return (6, 5), objects


def linked(meta, obs, **kwargs):
    original = geometry._groups

    def matching(views):
        return associate_general(original(views), obs, meta.capture_fov_deg)

    with patch.object(geometry, "_groups", matching):
        return geometry.fuse(meta, obs, **kwargs)


def cuboids(meta, obs, **kwargs):
    kwargs["reproject"] = True
    return geometry.fuse(meta, obs, **kwargs)


def trials(n):
    for i in range(n):
        for name, scene in [("lounge", lounge(i)), ("rows", room_trials.seminar())]:
            r = Random(3412 + i)
            sample = {
                "scene": scene,
                "method": "standard",
                "height": r.uniform(1.38, 1.52),
                "pitch": r.uniform(-20, -8),
                "offset": r.uniform(-0.2, 0.2),
                "radius": r.uniform(0, 0.25),
                "noise": 0.01,
                "fov": r.uniform(49, 62),
                "fov_error": r.uniform(-1, 1),
                "seed": 734 + i,
                "backrests": True,
            }
            for occlusion in (False, True):
                for frames, pairs in ((8, 0), (16, 0), (16, 1), (16, 2)):
                    with patch.object(
                        room_trials, "fuse", [geometry.fuse, linked, cuboids][pairs]
                    ):
                        row = room_trials.hall_trial(
                            **sample, frames=frames, occlusion=occlusion
                        )
                    yield dict(
                        scene=name,
                        trial=i,
                        occlusion=int(occlusion),
                        frames=frames,
                        paired=pairs,
                        **row,
                    )


if __name__ == "__main__":
    writer = None
    for row in trials(100):
        if not writer:
            writer = csv.DictWriter(sys.stdout, fieldnames=row, lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
