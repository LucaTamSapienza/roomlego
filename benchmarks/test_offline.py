import csv
import io
import json
import subprocess
import sys
import unittest
from itertools import product
from pathlib import Path
from unittest.mock import patch

from html_report import render
from matching import quality
from protocol import TARGETS, audit
from report import accuracy, groups, report
from test_report import LOCAL


def grid():
    """In-memory protocol fixtures, without experimental measurements."""
    return [
        dict(
            burst_id=burst,
            network=network,
            target=target,
            repeat=str(repeat),
            run_id=str(i),
            status="200",
            origin="reale",
            backend="yolo",
            capture_sha256=burst * 64,
            resize_source="phone",
        )
        for i, (burst, network, repeat, target) in enumerate(
            product("abc", ["wifi", "hotspot"], range(1, 6), TARGETS)
        )
    ]


class ProtocolTests(unittest.TestCase):
    def test_grid_and_separate_eligibility(self):
        rows = grid()
        rows[0]["status"] = "503"
        self.assertEqual(audit(rows, 0, "cloud-run")[:2], (True, True))
        self.assertEqual(audit(rows, 0)[:2], (True, False))
        self.assertFalse(audit(rows, 0, "cloud-run", ["wifi", "other"])[0])
        self.assertFalse(audit(rows, 1, "cloud-run")[0])
        self.assertFalse(audit(rows[:-1], 0, "cloud-run")[0])
        for field, value in [
            ("origin", "sintetico"),
            ("deployment", "local"),
            ("resize_source", "pc"),
            ("backend", "opencv"),
        ]:
            with self.subTest(field=field):
                changed = grid()
                changed[2][field] = value
                self.assertFalse(audit(changed, 0, "cloud-run")[1])

    def test_full_android_export_keeps_synthetic_exploratory(self):
        data = io.StringIO()
        writer = csv.DictWriter(
            data,
            fieldnames="burst_id run_id repeat target network status backend synthetic".split(),
            extrasaction="ignore",
        )
        writer.writeheader()
        for row in grid():
            writer.writerow(dict(row, synthetic="true"))
        with patch.object(Path, "open", return_value=io.StringIO(data.getvalue())):
            output = render(
                *groups([("Android", "wifi", "fixture.csv")], True), "cloud-run"
            )
        self.assertIn("Griglia completa", output)
        self.assertIn("Prove esplorative", output)
        self.assertIn("0 / 90 prove dichiarate reali", output)
        self.assertNotIn("Requisiti CSV soddisfatti", output)

    def test_count_alone_does_not_prove_coverage(self):
        for field, value in [
            ("repeat", "2"),
            ("repeat", "6"),
            ("network", "wifi"),
            ("target", "edge"),
            ("target", "extra"),
            ("burst_id", "a"),
            ("capture_sha256", "a" * 64),
        ]:
            with self.subTest(field=field):
                rows = grid()
                rows[-1][field] = value
                self.assertFalse(audit(rows, 0, "cloud-run")[0])
        rows = grid()
        for row in rows:
            row["capture_sha256"] = "a" * 64
        self.assertFalse(audit(rows, 0, "cloud-run")[0])

    def test_html_example_is_reproducible_and_local(self):
        output = render(*groups(LOCAL, False))
        self.assertIn("45 celle vuote", output)
        self.assertIn("Prove esplorative", output)
        self.assertIn("Cloud simulato", output)
        self.assertIn("-180490 B inviati", output)
        self.assertIn("più veloce in 0/5 serie", output)
        self.assertEqual(output.count("<circle "), 45)
        self.assertNotIn("loopback", output)
        self.assertNotIn("usb-locale", output)
        self.assertNotIn("336af773", output)
        self.assertEqual(
            output + "\n", (LOCAL[0][2].parents[1] / "report.html").read_text()
        )

    def test_cli_returns_incomplete_with_report(self):
        result = subprocess.run(
            [
                sys.executable,
                Path(__file__).with_name("report.py"),
                "--html",
                "--check-protocol",
                "--android",
                "usb-locale",
                LOCAL[0][2],
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 1)
        self.assertIn("Prove esplorative", result.stdout)

    def test_privacy_errors_and_partial_coverage(self):
        data = io.StringIO()
        writer = csv.writer(data)
        writer.writerow(
            "burst_id run_id repeat target network status total_ms quality backend".split()
        )
        private = "private<script>"
        counts = json.dumps({private: dict(tp=1, fp=0, fn=0, offset_abs_cm_sum=8)})
        writer.writerow([private, "r1", 1, "edge", private, "200", 12, counts, "yolo"])
        writer.writerow(
            [private, "r2", 1, "cloud_raw", private, "503", 8000, counts, "yolo"]
        )
        writer.writerow([private, "r3", 2, "edge", private, "200", "", "", "yolo"])
        inputs = [("Replay", "reale", "private.csv")]
        with patch.object(
            Path, "open", side_effect=lambda *a, **kw: io.StringIO(data.getvalue())
        ):
            output = render(*groups(inputs, False))
            markdown = report(inputs)
        for text in (output, markdown):
            self.assertNotIn("private", text)
            self.assertIn("12.0 (1/2)", text)
            self.assertIn("8.00", text)
            self.assertNotIn("8000", text)
        self.assertIn("503 × 1", output)
        self.assertIn("Nessun confronto appaiato", output)


class MatchingTests(unittest.TestCase):
    def test_maximum_cardinality_and_inclusive_boundary(self):
        def door(x):
            return dict(type="door", wall_id="W1", offset_m=x)

        room = dict(
            geometry=dict(width_m=4, depth_m=3),
            furniture=[],
            openings=[door(1.3), door(1.6)],
        )
        result = quality(room, [door(1), door(1.4)])
        self.assertEqual(result["door"], dict(tp=2, fp=0, fn=0, offset_abs_cm_sum=50))
        room["openings"].append(door(1.39))
        result = quality(room, [door(1.4), door(1)])
        self.assertEqual(result["door"], dict(tp=2, fp=1, fn=0, offset_abs_cm_sum=31))

    def test_furniture_offsets_and_class_wall_isolation(self):
        furniture = [
            dict(type="chair", wall_id=f"W{i}", x_m=1, y_m=1) for i in range(1, 5)
        ]
        room = dict(
            geometry=dict(width_m=4, depth_m=3), furniture=furniture, openings=[]
        )
        truth = [
            dict(type="chair", wall_id=f"W{i}", offset_m=v)
            for i, v in enumerate([1, 1.1, 3.2, 2.3], 1)
        ]
        truth.append(dict(type="door", wall_id="W1", offset_m=1))
        truth.append(dict(type="chair", wall_id="W1", offset_m=3))
        scores = quality(room, truth)
        self.assertEqual(scores["chair"], dict(tp=4, fp=0, fn=1, offset_abs_cm_sum=60))
        self.assertEqual(scores["door"]["fn"], 1)

    def test_legacy_and_weighted_error(self):
        rows = [
            {"quality": json.dumps({"door": dict(tp=n, fp=0, fn=0, **extra)})}
            for n, extra in [
                (1, {}),
                (2, {"offset_abs_cm_sum": 10}),
                (1, {"offset_abs_cm_sum": 20}),
            ]
        ]
        self.assertEqual(next(accuracy(rows))[-1], "10.00 (3/4)")
        self.assertEqual(next(accuracy(rows[:1]))[-1], "—")
        rows[-1]["quality"] = json.dumps(
            {"door": dict(tp=1, fp=0, fn=0, offset_abs_cm_sum=31)}
        )
        with self.assertRaises(ValueError):
            list(accuracy(rows))
