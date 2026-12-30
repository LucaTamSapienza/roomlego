"""Paired geometric trials. Ground truth comes from independent solid projection."""

import argparse
import csv
import sys
from random import Random

from room_trials import classroom, hall_trial, seminar


def trials(repeats):
    for name, scene in (("classroom", classroom()), ("seminar", seminar())):
        for i in range(repeats):
            rng = Random(4000 + i)
            sample = {
                "scene": scene,
                "method": "measured",
                "fov": rng.uniform(51, 62),
                "pitch": rng.uniform(-15, -6),
                "height": rng.uniform(1.3, 1.6),
                "offset": rng.uniform(-0.45, 0.45),
                "radius": rng.uniform(0.08, 0.30),
                "noise": 0.01,
                "fov_error": rng.uniform(-1.5, 1.5),
                "backrests": True,
                "seed": 13000 + i,
            }
            for occlusion in (False, True):
                for frames in (8, 12, 16, 24):
                    for mode in (False, True):
                        result = hall_trial(
                            **sample, frames=frames, reproject=mode, occlusion=occlusion
                        )
                        yield dict(
                            scene=name,
                            trial=i,
                            occlusion=int(occlusion),
                            frames=frames,
                            reproject=int(mode),
                            **result,
                        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repeats", type=int, default=30)
    args = parser.parse_args()
    writer = None
    for row in trials(args.repeats):
        if not writer:
            writer = csv.DictWriter(sys.stdout, fieldnames=row, lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
