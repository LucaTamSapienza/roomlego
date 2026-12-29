"""One-to-one matching of the unedited proposal against measured wall offsets."""

from collections import defaultdict
from decimal import Decimal

LIMIT = Decimal("0.30")
WALLS = ("W1", "W2", "W3", "W4")


def offsets(items):
    groups = defaultdict(list)
    for item in items:
        label, wall, value = item["type"], item["wall_id"], item["offset_m"]
        if not isinstance(label, str) or not label.strip() or wall not in WALLS:
            raise ValueError("Classe o parete non valida")
        if type(value) not in (int, float):
            raise ValueError("Offset non numerico")
        distance = Decimal(str(value))
        if not distance.is_finite() or distance < 0:
            raise ValueError("Offset non valido")
        groups[label, wall].append(distance)
    return groups


def match(predicted, reference):
    """Maximize cardinality, then minimize total absolute error.

    Uncrossing pairs on a line never increases either the largest gap or the
    sum of gaps. A prefix DP therefore suffices for the optimal assignment.
    """
    reference = sorted(reference)
    previous = [(0, Decimal(0))] * (len(reference) + 1)
    for position in sorted(predicted):
        current = [previous[0]]
        for j, truth in enumerate(reference, 1):
            best = min(previous[j], current[-1])
            gap = abs(position - truth)
            if gap <= LIMIT:
                negative_count, error = previous[j - 1]
                best = min(best, (negative_count - 1, error + gap))
            current.append(best)
        previous = current
    negative_count, error = previous[-1]
    return -negative_count, error * 100


def quality(room, annotations):
    geometry = room["geometry"]
    width = Decimal(str(geometry["width_m"]))
    depth = Decimal(str(geometry["depth_m"]))
    predicted = list(room["openings"])
    for item in room["furniture"]:
        x, y = item["x_m"], item["y_m"]
        offset = {
            "W1": x,
            "W2": y,
            "W3": float(width - Decimal(str(x))),
            "W4": float(depth - Decimal(str(y))),
        }[item["wall_id"]]
        predicted.append(dict(item, offset_m=offset))
    actual, truth = offsets(predicted), offsets(annotations)
    counts = {}
    for label, wall in sorted(actual.keys() | truth.keys()):
        positions, references = actual[label, wall], truth[label, wall]
        tp, error = match(positions, references)
        count = counts.setdefault(label, dict(tp=0, fp=0, fn=0, offset_abs_cm_sum=0))
        count["tp"] += tp
        count["fp"] += len(positions) - tp
        count["fn"] += len(references) - tp
        count["offset_abs_cm_sum"] += error
    for count in counts.values():
        count["offset_abs_cm_sum"] = float(count["offset_abs_cm_sum"])
    return counts
