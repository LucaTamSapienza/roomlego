"""Integrity checks for the synthetic gallery and room-level comparisons."""

import csv
import json
import unittest

from walk_contract import valid
from walk_summary import METHODS, ROOT, aggregate, by_room, compare
from walk_trials import SEEDS, capture, generate, solve


def read(name):
    with (ROOT / name).open() as source:
        return list(csv.DictReader(source))


class WalkReportTests(unittest.TestCase):
    def test_gallery_matches_validation_only(self):
        html = (ROOT / "compare.html").read_text()
        data = json.loads(html.split('id="samples">', 1)[1].split("</script>", 1)[0])
        self.assertEqual([s["seed"] for s in data], list(SEEDS["validation"]))
        summary = read("validation.csv")
        for method in METHODS:
            variant = "1" if method == "center" else "22"
            row = next(
                r for r in summary if r["variant"] == variant and r["method"] == method
            )
            for name in ("openings", "furniture"):
                count = 0
                for room in data:
                    ids = [
                        o[-1]
                        for o in room[method]
                        if o[-1] >= 0 and bool(o[1]) == (name == "openings")
                    ]
                    self.assertEqual(len(ids), len(set(ids)))
                    for index in ids:
                        self.assertLess(index, len(room["ref"]))
                    count += len(ids)
                self.assertEqual(count, int(row[name + "_tp"]))

    def test_bootstrap_reproduces_published_intervals(self):
        samples = {method: read(f"test-{method}.csv") for method in METHODS}
        for method, rows in samples.items():
            self.assertEqual([int(row["seed"]) for row in rows], list(SEEDS["test"]))
            entry = next(
                r
                for r in read("test-summary.csv")
                if r["family"] == "all" and r["method"] == method
            )
            for key, number in aggregate(rows).items():
                self.assertEqual(float(entry[key]), number)
        for actual, filename in [
            (compare(samples), "differences.csv"),
            (by_room(samples), "by-room.csv"),
        ]:
            self.assertEqual(
                [{k: str(v) for k, v in row.items()} for row in actual], read(filename)
            )

    def test_mobile_path_and_api_confirmation(self):
        room = generate(19001)
        meta, frames = capture(room, "short")
        self.assertEqual(len(frames), 16)
        self.assertLess(
            abs(meta.frames[0].camera.x_m - meta.frames[4].camera.x_m), 0.20
        )
        a, b = meta.frames[0].camera, meta.frames[8].camera
        self.assertAlmostEqual(
            ((b.x_m - a.x_m) ** 2 + (b.y_m - a.y_m) ** 2) ** 0.5, 0.80, delta=0.20
        )
        floor, openings, items = solve("short", meta, frames)
        self.assertTrue(valid(floor, openings, items))
        self.assertTrue(items)
        items[0]["x_m"] = -1
        self.assertFalse(valid(floor, openings, items))
