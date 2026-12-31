"""Summarise the frozen one-to-one matches. Bootstrap whole rooms in pairs."""

import csv
from pathlib import Path

import numpy as np
from walk_trials import FAMILIES, SEEDS

ROOT = Path(__file__).parent / "results/walk"
METHODS = ("center", "static", "walk", "short")
CATEGORIES = ("furniture", "openings")


def write(path, rows):
    with path.open("w", newline="") as out:
        writer = csv.DictWriter(out, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def counts(rows, name):
    return np.array(
        [
            [int(row[f"{name}_{metric}"]) for metric in ("tp", "fp", "fn")]
            for row in rows
        ]
    )


def f1(numbers):
    t, p, n = numbers.T
    return 2 * t / (2 * t + p + n)


def aggregate(rows):
    result = {"rooms": len(rows)}
    for name in CATEGORIES:
        a = counts(rows, name)
        totals = a.sum(axis=0)
        for key, value in zip(("tp", "fp", "fn"), totals, strict=True):
            result[f"{name}_{key}"] = int(value)
        result[name + "_f1"] = round(float(f1(totals)), 5)
        for field in rows[0]:
            if field.startswith(name + "_") and field.endswith("_mae_m"):
                weighted = sum(
                    int(r[f"{name}_tp"]) * float(r[field] or 0) for r in rows
                )
                result[field] = (
                    round(weighted / int(totals[0]), 5) if totals[0] else None
                )
    result["overlaps"] = sum(int(r["furniture_strong_overlaps"]) for r in rows)
    return result


def compare(samples):
    rng = np.random.default_rng(19000)
    count = len(samples["short"])
    draws = rng.integers(0, count, (5000, count))
    out = []
    for category in CATEGORIES:
        scores = {m: counts(rows, category) for m, rows in samples.items()}
        for ref in ("center", "static", "walk"):

            def sample(method, scores=scores):
                return f1(scores[method][draws].sum(axis=1))

            diff = f1(scores["short"].sum(axis=0)) - f1(scores[ref].sum(axis=0))
            lo, hi = np.quantile(sample("short") - sample(ref), [0.025, 0.975])
            out.append(
                {
                    "category": category,
                    "method": "short",
                    "reference": ref,
                    "delta_f1": round(float(diff), 5),
                    "lower": round(float(lo), 5),
                    "upper": round(float(hi), 5),
                }
            )
    return out


def by_room(samples):
    pairs = []
    for family in ("all", *FAMILIES):
        for name in CATEGORIES:
            values = [
                float(a[name + "_f1"]) - float(b[name + "_f1"])
                for a, b in zip(samples["short"], samples["center"], strict=True)
                if family == "all" or a["family"] == family
            ]
            pairs.append(
                {
                    "family": family,
                    "category": name,
                    "rooms": len(values),
                    "mean_short_minus_center": round(float(np.mean(values)), 5),
                    "improved": sum(v > 0 for v in values),
                    "tied": values.count(0),
                    "declined": sum(v < 0 for v in values),
                }
            )
    return pairs


def main():
    samples = {}
    out = []
    for method in METHODS:
        with (ROOT / f"test-{method}.csv").open() as f:
            rows = list(csv.DictReader(f))
        if [int(r["seed"]) for r in rows] != list(SEEDS["test"]) or any(
            r["split"] != "test" or r["method"] != method for r in rows
        ):
            raise ValueError(f"Unpaired rooms for {method}")
        samples[method] = rows
        for family in ("all", *FAMILIES):
            subset = [r for r in rows if family == "all" or r["family"] == family]
            out.append(
                {
                    "method": method,
                    "family": family,
                    **aggregate(subset),
                    "api_valid": sum(row["valid"] == "True" for row in subset),
                }
            )
    write(ROOT / "test-summary.csv", out)
    write(ROOT / "differences.csv", compare(samples))
    write(ROOT / "by-room.csv", by_room(samples))


if __name__ == "__main__":
    main()
