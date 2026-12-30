"""Generate an offline visual comparison from synthetic trials, with no photo inputs."""

import json
from math import hypot
from pathlib import Path

import numpy as np
from general import lounge
from room_trials import classroom, hall_trial, seminar
from scipy.optimize import linear_sum_assignment


def matches(items, proposals):
    # Same criterion as centers.compare(). Keep indices for the connecting lines.
    cost = np.full((len(items), len(proposals)), 1e4)
    for i, a in enumerate(items):
        for j, b in enumerate(proposals):
            if a["type"] == b["type"]:
                distance = hypot(a["x_m"] - b["x_m"], a["y_m"] - b["y_m"])
                if distance <= 0.30 + 1e-9:
                    cost[i, j] = distance
    return {
        int(j): int(i) for i, j in zip(*linear_sum_assignment(cost)) if cost[i, j] < 1e4
    }


def mark(item):
    w, d = item["w_m"], item["d_m"]
    if item["wall_id"] in ("W2", "W4"):
        w, d = d, w
    return [
        item["type"],
        *[round(float(x) * 100, 2) for x in (item["x_m"], item["y_m"], w, d)],
    ]


def cases():
    for name, scene, method in [
        ("Aula", classroom(), "measured"),
        ("Seminario", seminar(), "measured"),
        ("Soggiorno", lounge(0), "standard"),
    ]:
        (w, d), reference = scene
        runs = []
        for blocked in (True, False):
            for count, fit in [(8, False), (16, False), (16, True)]:
                case = hall_trial(
                    scene=scene,
                    method=method,
                    include_centers=True,
                    frames=count,
                    reproject=fit,
                    occlusion=blocked,
                    noise=0.01,
                    fov=54,
                    pitch=-12,
                    height=1.45,
                    radius=0.15,
                    seed=7300,
                    backrests=True,
                )
                proposals = case["centers"]
                paired = matches(reference, proposals)
                assert len(paired) == case["matched_30cm"]
                runs.append(
                    {
                        "marks": [
                            mark(p) + [paired.get(i)] for i, p in enumerate(proposals)
                        ]
                    }
                )
        yield {
            "name": name,
            "w": round(w * 100),
            "d": round(d * 100),
            "truth": list(map(mark, reference)),
            "runs": runs,
        }


if __name__ == "__main__":
    template = Path(__file__).with_suffix(".html.in").read_text()
    print(
        template.rstrip().replace(
            "/*DATA*/[]",
            json.dumps(list(cases()), separators=(",", ":"), allow_nan=False),
        )
    )
