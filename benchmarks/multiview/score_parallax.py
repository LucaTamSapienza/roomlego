"""Re-score the same measured seams under the original and revised policies."""

import csv
import json
import sys

import numpy as np
from sweep import corrections, refine


def original(steps):
    if None in steps:
        return None
    a = np.array(steps)
    if abs(a.sum()) > 4 or max(abs(a)) > 15:
        return None
    offset = np.cumsum(a - a.mean())
    if not 1.5 <= max(abs(offset)) <= 15:
        return None
    return np.roll(offset, 1)


def results(rows):
    for line in rows:
        meta = json.loads(line)
        steps = meta.pop("steps")
        noise = np.linspace(0, meta["drift"], len(steps))

        def error(delta, noise=noise):
            return round(
                float(abs(noise + (delta if delta is not None else 0)).mean()), 4
            )

        legacy = original(steps)
        fit = corrections(steps)
        pairs = [(x, None, None) if x is not None else None for x in steps]
        attempted = []
        if fit is None:
            refine([], pairs, None, lambda attempted=attempted: attempted.append(True))
        yield dict(
            **meta,
            supported=sum(x is not None for x in steps),
            old_worker=int(
                legacy is None
                and steps[-1] is not None
                and abs(steps[-1]) >= 3
                and steps.count(None) <= 8
            ),
            worker=int(bool(attempted)),
            old_mae=error(legacy),
            mae=error(fit),
        )


if __name__ == "__main__":
    writer = None
    for row in results(sys.stdin):
        if not writer:
            writer = csv.DictWriter(sys.stdout, fieldnames=row, lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
