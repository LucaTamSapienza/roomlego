"""Evaluate furniture centers independently of their initial wall orientation."""

import argparse
import json
from collections import defaultdict
from math import hypot, isfinite
from pathlib import Path

TOLERANCE_M = 0.30


def _by_type(items):
    result = defaultdict(list)
    for item in items:
        label = item["type"]
        x, y = item["x_m"], item["y_m"]
        if (
            not isinstance(label, str)
            or not label.strip()
            or any(
                type(n) not in (float, int) or not isfinite(n) or n < 0 for n in (x, y)
            )
        ):
            raise ValueError("Invalid furniture type or center")
        result[label].append((x, y))
    return result


def compare(predictions, reference, tolerance=TOLERANCE_M):
    """Maximize within-tolerance matches, then minimize total Euclidean error."""
    from scipy.optimize import linear_sum_assignment

    if not isfinite(tolerance) or tolerance <= 0:
        raise ValueError("Expected positive tolerance in metres")

    pred, truth = _by_type(predictions), _by_type(reference)
    errors = []
    per_type = {}
    for label in sorted(pred.keys() | truth.keys()):
        points, targets = pred[label], truth[label]
        matched = []
        if points and targets:
            # One rejected pair must cost more than all admissible pairs together.
            penalty = (min(len(points), len(targets)) + 1) * tolerance
            cost = []
            for x, y in points:
                row = []
                for a, b in targets:
                    distance = hypot(x - a, y - b)
                    row.append(distance if distance <= tolerance + 1e-9 else penalty)
                cost.append(row)
            i, j = linear_sum_assignment(cost)
            matched = [cost[a][b] for a, b in zip(i, j) if cost[a][b] < penalty]
        errors.extend(matched)
        per_type[label] = {
            "tp": len(matched),
            "fp": len(points) - len(matched),
            "fn": len(targets) - len(matched),
        }
    return {
        "tolerance_cm": round(tolerance * 100, 4),
        "tp": len(errors),
        "fp": len(predictions) - len(errors),
        "fn": len(reference) - len(errors),
        "matched_mean_cm": round(100 * sum(errors) / len(errors), 2)
        if errors
        else None,
        "per_type": per_type,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("proposal", type=Path)
    parser.add_argument("reference", type=Path)
    parser.add_argument("--tolerance-m", type=float, default=TOLERANCE_M)
    args = parser.parse_args()
    print(
        json.dumps(
            compare(
                json.loads(args.proposal.read_text())["furniture"],
                json.loads(args.reference.read_text())["furniture"],
                args.tolerance_m,
            ),
            indent=2,
            allow_nan=False,
        )
    )
