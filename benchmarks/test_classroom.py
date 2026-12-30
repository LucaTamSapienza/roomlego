"""Offline cross-component checks. No account or phone needed."""

import io
import json
import re
import runpy
import shlex
import subprocess
import tarfile
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "scripts"
EXPORT = runpy.run_path(str(TOOLS / "export-capture.py"))


def capture(key, missing=None, extra=None, video=False, count=8):
    stream = io.BytesIO()
    with tarfile.open(fileobj=stream, mode="w") as archive:
        manifest = {
            "request_id": key,
            "frames": [{"index": i, "filename": f"f{i}.jpg"} for i in range(count)],
        }
        if video:
            for frame in manifest["frames"]:
                frame["pose_source"] = "video"
        for name in EXPORT["FILES"][: count + 1] + ([extra] if extra else []):
            if name == missing:
                continue
            content = (
                json.dumps(manifest).encode()
                if name == "metadata.json"
                else b"\xff\xd8image"
            )
            if name == "sensors.csv":
                content = b"elapsed_ns,type,x,y,z,w,frame,variance\n"
            entry = tarfile.TarInfo(name)
            entry.size = len(content)
            archive.addfile(entry, io.BytesIO(content))
    return stream.getvalue()


class ClassroomTest(unittest.TestCase):
    def test_mobile_and_detector_have_the_same_vocabulary(self):
        labels = runpy.run_path(str(ROOT / "edge-cloud/vision/vocabulary.py"))[
            "CLASSES"
        ]
        path = ROOT / "android/app/src/main/java/it/roomlego/Furniture.kt"
        ids = re.findall(r'^    add\("([a-z_]+)"', path.read_text(), re.MULTILINE)
        self.assertEqual(len(ids), 40)
        self.assertEqual(set(ids), set(labels) - {"door", "window", "person"})
        room = runpy.run_path(str(TOOLS / "demo-classroom.py"))["classroom"]()
        items = room["furniture"]
        self.assertEqual(len({v["id"] for v in items}), len(items))
        self.assertTrue(all(v["type"] in ids for v in items))
        for kind in ("student_desk", "chair"):
            self.assertEqual(sum(v["type"] == kind for v in items), 24)

    def test_read_only_one_selected_private_capture(self):
        key = str(uuid4())
        folder = "a" * 64 + "/" + key
        archive = capture(key)
        adb = ["adb", "-s", "emulator-1234"]
        with patch(
            "subprocess.run",
            side_effect=[
                subprocess.CompletedProcess([], 0, stdout=(folder + "\n").encode()),
                subprocess.CompletedProcess([], 0, stdout=archive),
            ],
        ) as run:
            self.assertEqual(EXPORT["read_capture"](adb, key[:8]), (key, archive))
            first, second = [call.args[0] for call in run.call_args_list]
            for args in (first, second):
                self.assertEqual(args[:-1], [*adb, "exec-out"])
                self.assertEqual(
                    shlex.split(args[-1])[:-1], ["run-as", "it.roomlego", "sh", "-c"]
                )
            self.assertIn(f"*/{key[:8]}*", shlex.split(first[-1])[-1])
            command = shlex.split(second[-1])[-1]
            self.assertTrue(
                command.startswith(
                    f"cd no_backup/captures/{folder} && set -- metadata.json "
                )
            )
            self.assertIn("if test -f f8.jpg; then set -- $@ f8.jpg", command)
            self.assertIn("if test -f sensors.csv; then set -- $@ sensors.csv", command)
            self.assertTrue(command.endswith("tar -cf - $@"))
        with patch("subprocess.run") as run:
            run.return_value.stdout = ((folder + "\n") * 2).encode()
            with self.assertRaises(ValueError):
                EXPORT["read_capture"](adb, key[:8])
            self.assertEqual(run.call_count, 1)

    def test_reject_incomplete_or_unexpected_archives(self):
        key = str(uuid4())
        with tempfile.TemporaryDirectory() as d:
            for data in [
                capture(key, missing="f7.jpg"),
                capture(key, extra="../other.jpg"),
                capture(str(uuid4())),
                capture(key, extra="f6.jpg"),
            ]:
                with self.assertRaises(ValueError):
                    EXPORT["save_capture"](Path(d), key, data)
                self.assertEqual(list(Path(d).iterdir()), [])

    def test_optional_log_only_for_archived_video(self):
        key = str(uuid4())
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(ValueError):
                EXPORT["save_capture"](Path(d), key, capture(key, extra="sensors.csv"))
            target = EXPORT["save_capture"](
                Path(d), key, capture(key, extra="sensors.csv", video=True)
            )
            self.assertTrue((target / "sensors.csv").is_file())

    def test_dense_video_and_legacy_video_archives(self):
        for n in (8, 16):
            key = str(uuid4())
            with tempfile.TemporaryDirectory() as d:
                target = EXPORT["save_capture"](
                    Path(d), key, capture(key, video=True, count=n)
                )
                self.assertEqual(len(list(target.glob("*.jpg"))), n)
        with tempfile.TemporaryDirectory() as d:
            for data in [
                capture(key, video=True, count=12),
                capture(key, count=16),
                capture(key, video=True, count=16, missing="f15.jpg"),
            ]:
                with self.assertRaises(ValueError):
                    EXPORT["save_capture"](Path(d), key, data)
                self.assertEqual(list(Path(d).iterdir()), [])

    def test_copy_and_refuse_overwrite(self):
        key = str(uuid4())
        with tempfile.TemporaryDirectory() as d:
            target = EXPORT["save_capture"](Path(d), key, capture(key))
            self.assertEqual(target, Path(d) / key)
            self.assertEqual(
                {p.name for p in target.iterdir()}, set(EXPORT["FILES"][:9])
            )
            with self.assertRaises(FileExistsError):
                EXPORT["save_capture"](Path(d), key, capture(key))
