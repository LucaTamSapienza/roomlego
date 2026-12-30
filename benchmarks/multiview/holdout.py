"""Different sizes and rooms, missed observations, angular noise and class errors."""

import csv
import sys
from dataclasses import replace
from functools import partial
from random import Random
from unittest.mock import patch

import geometry
import room_trials
from general import lounge


def simulated(meta, observations, *, seed, **kwargs):
    r = Random(321000 + seed)
    noisy = []
    alternatives = {
        "coffee_table": "table",
        "armchair": "chair",
        "desk": "table",
        "wardrobe": "cabinet",
        "student_desk": "desk",
        "chair": "office_chair",
    }
    for pose, shape, boxes in observations:
        pose.azimuth_deg = (pose.azimuth_deg + r.uniform(-1.5, 1.5)) % 360
        pose.pitch_deg += r.uniform(-1, 1)
        pose.roll_deg += r.uniform(-1, 1)
        kept = []
        for box in boxes:
            if r.random() < 0.20:
                continue
            if r.random() < 0.1:
                box = replace(box, label=alternatives.get(box.label, box.label))
            kept.append(box)
        noisy.append((pose, shape, kept))
    return geometry.fuse(meta, noisy, **kwargs)


def trials(only_solid=False):
    for i in range(100):
        for name, scene in [
            ("mixed", lounge(123000 + i)),
            ("theatre", room_trials.classroom()),
        ]:
            r = Random(240000 + i)
            dims, items = scene
            for obj in items:
                obj["d_m"] *= r.uniform(0.8, 1.2)
                obj["w_m"] *= r.uniform(0.85, 1.15)
                obj["h_m"] *= r.uniform(0.85, 1.15)
            sample = {
                "scene": (dims, items),
                "method": "standard",
                "height": r.uniform(1.3, 1.6),
                "pitch": r.uniform(-20, -6),
                "offset": r.uniform(-0.4, 0.4),
                "radius": r.uniform(0.05, 0.35),
                "noise": 0.015,
                "fov": r.uniform(46, 66),
                "fov_error": r.uniform(-2, 2),
                "seed": 54678 + i,
                "backrests": True,
            }
            for occlusion in (False, True):
                for frames, active in [(8, 0), (16, 0), (16, 1)]:
                    if only_solid and not active:
                        continue

                    with patch.object(room_trials, "fuse", partial(simulated, seed=i)):
                        row = room_trials.hall_trial(
                            **sample,
                            frames=frames,
                            reproject=bool(active),
                            occlusion=occlusion,
                        )
                    yield dict(
                        scene=name,
                        trial=i,
                        occlusion=int(occlusion),
                        frames=frames,
                        solid=active,
                        **row,
                    )


if __name__ == "__main__":
    writer = None
    for row in trials():
        if not writer:
            writer = csv.DictWriter(sys.stdout, fieldnames=row, lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
