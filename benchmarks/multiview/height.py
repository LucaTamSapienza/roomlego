"""Measure identical desk rows under occlusion with lens height and tape errors."""

import argparse
import csv
import sys
from random import Random

from room_trials import classroom, hall_trial, seminar


def trials(repeats):
    for name, scene in (("classroom", classroom()), ("seminar", seminar())):
        for i in range(repeats):
            rng = Random(88000 + i)
            fixed = {
                "scene": scene,
                "method": "measured",
                "fov": rng.uniform(51, 62),
                "offset": rng.uniform(-0.45, 0.45),
                "radius": rng.uniform(0.08, 0.30),
                "noise": 0.01,
                "fov_error": rng.uniform(-1.5, 1.5),
                "backrests": True,
                "frames": 16,
                "reproject": True,
                "occlusion": True,
                "count_visible": True,
                "seed": 75000 + i,
            }
            for pitch in (-10, -20):
                for h in (145, 180, 210):
                    for error in (0, -10, -5, 5, 10):
                        report = hall_trial(
                            **fixed,
                            pitch=pitch,
                            height=h / 100,
                            height_error=error / 100,
                        )
                        yield {
                            "scene": name,
                            "trial": i,
                            "pitch": pitch,
                            "lens_cm": h,
                            "error_cm": error,
                            **report,
                        }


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
