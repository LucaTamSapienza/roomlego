"""Measure the impact of hiding unsupported fragments on complete reconstructions."""

import csv
import sys
from contextlib import contextmanager
from math import pi, radians, remainder
from unittest.mock import patch

import geometry
import holdout


def repeated(v, groups):
    for group, _ in groups:
        if v.label != group[0].label or any(
            e.frame == v.frame for a in group for e in a.evidence
        ):
            continue
        for other in group:
            if other.label != v.label or other.clipped:
                continue
            shift = remainder(other.azimuth - v.azimuth, 2 * pi)
            if abs(shift) > radians(35):
                continue
            if geometry._overlap(v.sides, other.sides, shift) < 0.6 * geometry._extent(
                v.sides
            ):
                continue
            if geometry._overlap(v.levels, other.levels) >= 0.65 * max(
                geometry._extent(v.levels), geometry._extent(other.levels)
            ):
                return True
    return False


def visible(groups, blanket):
    groups = list(groups)
    for group, flag in groups:
        v = group[0]
        if (
            len(group) == 1
            and v.clipped
            and len(v.evidence) == 1
            and v.footprint
            and v.distance is None
            and (blanket or repeated(v, groups))
        ):
            continue
        yield group, flag


@contextmanager
def filtered(blanket):
    orig = geometry._groups
    with patch.object(geometry, "_groups", lambda views: visible(orig(views), blanket)):
        yield


if __name__ == "__main__":
    writer = None
    for blanket in (False, True):
        with filtered(blanket):
            for row in holdout.trials(only_solid=True):
                row["blanket"] = int(blanket)
                if not writer:
                    writer = csv.DictWriter(
                        sys.stdout, fieldnames=row, lineterminator="\n"
                    )
                    writer.writeheader()
                writer.writerow(row)
