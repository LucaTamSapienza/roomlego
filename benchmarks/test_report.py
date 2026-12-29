import io
import unittest
from pathlib import Path
from unittest.mock import patch

from report import report

ROOT = Path(__file__).parent / "results"
LOCAL = [
    ("Android", "usb-locale", ROOT / "huawei-local/huawei.csv"),
    ("Replay", "panorama", ROOT / "local/lebombo.csv"),
    ("Replay", "panorama", ROOT / "local/artist_workshop.csv"),
]


class ReportTests(unittest.TestCase):
    def test_existing_exports(self):
        text = report(LOCAL)
        self.assertIn("45 prove uniche", text)
        self.assertIn("Android · sintetico · usb-locale · yolo", text)
        self.assertEqual(text.count("Replay · panorama · loopback · yolo"), 2)
        self.assertIn(
            "| cloud_resized | Tutte | 5 | 0 | 0 | 2224.4 | 87.4 | 362.8 | 15.8 | 1795.2 | 213458 | 742 |",
            text,
        )
        self.assertIn("| cloud_raw | Tutte | 5 | 0 | 1 | 1622.7 | 272.8 |", text)
        self.assertNotIn("Precision", text)

    def test_split_first(self):
        text = report(LOCAL, split_first=True)
        self.assertIn("| cloud_raw | Prima | 1 | 0 | 1 | 3227.7 | — |", text)
        self.assertIn("| cloud_raw | Successiva | 4 | 0 | 0 | 1569.3 | 154.5 |", text)

    def test_duplicate_exports(self):
        text = report(LOCAL + LOCAL)
        self.assertIn("45 prove uniche** · 45 duplicati", text)
        with self.assertRaisesRegex(ValueError, "discordanti"):
            report([LOCAL[0], ("Android", "wifi", LOCAL[0][2])])

    def test_android_mixed_bursts_and_errors(self):
        data = io.StringIO(
            "burst_id,run_id,repeat,target,synthetic,backend,status,total_ms,resize_ms\n"
            "a,x,1,edge,true,yolo,200,45,0\n"
            "a,y,2,edge,false,yolo,200,100,\n"
            "a,z,3,edge,false,yolo,503,50,5\n"
            "a,w,4,edge,false,,TimeoutError,10,\n"
        )
        with patch.object(Path, "open", return_value=data):
            text = report([("Android", "hotspot", "export.csv")])
        self.assertIn("Android · sintetico · hotspot · yolo", text)
        self.assertIn("Android · reale · hotspot · yolo", text)
        self.assertIn("| edge | Tutte | 3 | 2 | — | 100.0 | — | — |", text)

    def test_replay_quality_and_missing_metrics(self):
        data = io.StringIO(
            "burst_id,run_id,repeat,target,network,status,quality,inference_ms\n"
            'a,x,1,edge,wifi,200,"{""door"":{""tp"":1,""fp"":0,""fn"":1}}",20\n'
            'a,y,2,edge,wifi,200,"{""door"":{""tp"":2,""fp"":1,""fn"":0},""chair"":{""tp"":0,""fp"":0,""fn"":1}}",\n'
            "a,z,3,edge,wifi,200,,\n"
        )
        with patch.object(Path, "open", return_value=data):
            text = report([("Replay", "reale", "replay.csv")])
        self.assertIn("20.0 (1/3)", text)
        self.assertIn(
            "| edge | Tutte | 2/3 | door | 1 | 0 | 1 | 100.0% | 50.0% |", text
        )
        self.assertNotIn("chair", text)

    def test_missing_network_and_malformed_rows(self):
        with self.assertRaisesRegex(ValueError, "rete"):
            report([("Android", "", LOCAL[0][2])])
        data = io.StringIO(
            "burst_id,run_id,repeat,target,network,status\na,x,1,edge,wifi\n"
        )
        with (
            patch.object(Path, "open", return_value=data),
            self.assertRaisesRegex(ValueError, "incompleta"),
        ):
            report([("Replay", "reale", "replay.csv")])

    def test_failures_with_no_success_for_target_and_ambiguous_backend(self):
        csv_text = (
            "burst_id,run_id,repeat,target,synthetic,backend,status\n"
            "a,x,1,edge,false,yolo,200\n"
            "a,y,1,cloud_raw,false,,TimeoutError\n"
        )
        inputs = [("Android", "hotspot", "export.csv")]
        with patch.object(Path, "open", return_value=io.StringIO(csv_text)):
            text = report(inputs)
        self.assertEqual(text.count("## Android"), 1)
        self.assertIn("| cloud_raw | Tutte | 1 | 1 |", text)
        data = io.StringIO(csv_text + "a,z,2,edge,false,opencv,200\n")
        with patch.object(Path, "open", return_value=data):
            text = report(inputs)
        self.assertIn("Android · reale · hotspot · —", text)
