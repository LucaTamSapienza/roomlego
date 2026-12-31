"""Contract and geometry checks. All rendered rooms belong to validation."""

import csv
import io
import sys
import unittest
from collections import Counter
from contextlib import redirect_stdout
from math import cos, hypot, pi, radians, sin, tan
from types import SimpleNamespace
from unittest.mock import Mock, patch

import numpy as np
import walk_trials as bench
from walk_trials import Room, Solid


class LayoutTests(unittest.TestCase):
    def test_splits(self):
        validation, test = bench.SEEDS.values()
        self.assertEqual(len(validation), 24)
        self.assertEqual(len(test), 64)
        self.assertTrue(set(validation).isdisjoint(test))
        rooms = [bench.generate(seed) for seed in validation]
        self.assertEqual(
            Counter(r.family for r in rooms), dict.fromkeys(bench.FAMILIES, 6)
        )
        self.assertEqual(len({(r.width, r.depth) for r in rooms}), 24)
        self.assertEqual(rooms, [bench.generate(seed) for seed in validation])

    def test_plausible_plan_and_clear_walk(self):
        labels = set(bench.geometry.SIZES) | {"window", "door"}
        for seed in bench.SEEDS["validation"]:
            room = bench.generate(seed)
            w, d = room.width, room.depth
            self.assertTrue({"door", "window"} <= {obj.label for obj in room.items})
            furniture = [obj for obj in room.items if not obj.wall]
            self.assertTrue(furniture)
            if room.family == "corridor":
                self.assertLessEqual(len(furniture), 4)
            for i, obj in enumerate(furniture):
                self.assertIn(obj.label, labels)
                dx, dy = obj.extent
                self.assertTrue(dx / 2 <= obj.x <= w - dx / 2)
                self.assertTrue(dy / 2 <= obj.y <= d - dy / 2)
                self.assertFalse(
                    any(bench.intersection(obj, other) for other in furniture[:i])
                )
                rx, ry = (0.21, 0.08) if w >= d else (0.08, 0.21)
                strip = Solid("", w / 2, d / 2, 2 * rx * w + 0.64, 2 * ry * d + 0.64, 0)
                self.assertAlmostEqual(bench.intersection(obj, strip), 0)
            for obj in room.items:
                if obj.wall:
                    self.assertAlmostEqual(
                        (obj.y, w - obj.x, d - obj.y, obj.x)[obj.wall - 1], 0
                    )
                    offset, length = (obj.x, w) if obj.wall % 2 else (obj.y, d)
                    self.assertTrue(obj.w / 2 <= offset <= length - obj.w / 2)
        for group in bench.CONFUSIONS:
            self.assertTrue(set(group) <= labels)


class ProjectionTests(unittest.TestCase):
    def test_camera_convention(self):
        pose = SimpleNamespace(azimuth_deg=37, pitch_deg=-17, roll_deg=9)
        ray = bench.geometry._camera(pose, bench.SHAPE, bench.FOV)
        dx, dy, dz = bench.rays(37, -17, 9)
        for row, col in [(0, 0), (100, 91), (239, 179)]:
            yaw, pitch = ray((col + 0.5) * bench.STEP, (row + 0.5) * bench.STEP)
            expected = (sin(yaw) * cos(pitch), -cos(yaw) * cos(pitch), sin(pitch))
            direction = np.array([axis[row, col] for axis in (dx, dy, dz)])
            np.testing.assert_allclose(direction / np.linalg.norm(direction), expected)

    def test_occlusion_order_and_height(self):
        view = (2, 4, 1.45), (0, 0, 0)
        far = Solid("door", 2, 0, 1, 0.02, 2.2, wall=1)
        near = Solid("cabinet", 2, 2, 1.4, 0.4, 2.2)
        self.assertEqual([i for i, _, _ in bench.visible([far, near], *view)], [1])
        self.assertEqual([i for i, _, _ in bench.visible([near, far], *view)], [0])
        low = Solid("dresser", 2, 2, 1.4, 0.4, 1.5)
        _, box, fraction = next(bench.visible([far, low], *view))
        self.assertTrue(0.24 < fraction < 1)
        self.assertLess(box[3], 600)
        self.assertLess(box[3], next(bench.visible([far], *view))[1][3])

    def test_clipping_and_transparency(self):
        view = (2, 4, 1.45), (0, -15, 0)
        door = Solid("door", 2, 0, 1, 0.02, 2, wall=1)
        desk = Solid("desk", 2, 2, 2.3, 0.65, 0.75)
        visible = list(bench.visible([door, desk], *view))
        self.assertEqual(len(visible), 2)
        self.assertGreater(visible[0][2], 0.75)
        self.assertEqual(visible[1][1][::2], (0, 900))


class CaptureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.room = bench.generate(19000)
        cls.inputs = {
            method: bench.capture(cls.room, method) for method in bench.METHODS
        }

    def test_paired_poses_and_no_truth(self):
        center, static, walk = (self.inputs[m] for m in ("center", "static", "walk"))
        self.assertEqual(center[1], static[1])
        self.assertEqual(center[0].mode, "assisted")
        self.assertEqual(static[0].mode, "walk")
        self.assertEqual(walk[0].mode, "walk")
        self.assertEqual(static[0].declared_dimensions_m, walk[0].declared_dimensions_m)
        self.assertNotEqual(walk[1], static[1])
        for meta, observations in self.inputs.values():
            self.assertEqual(len(observations), 16)
            self.assertEqual(
                set(vars(meta)),
                {
                    "request_id",
                    "building_id",
                    "room_name",
                    "declared_dimensions_m",
                    "capture_fov_deg",
                    "mode",
                    "frames",
                },
            )
            self.assertEqual(set(vars(meta.declared_dimensions_m)), {"width", "depth"})
            for index, (frame, shape, dets) in enumerate(observations):
                self.assertIs(frame, meta.frames[index])
                self.assertEqual(frame.index, index)
                self.assertEqual(shape, bench.SHAPE)
                self.assertEqual(
                    set(vars(frame)),
                    {
                        "index",
                        "filename",
                        "azimuth_deg",
                        "pitch_deg",
                        "roll_deg",
                        "camera",
                    },
                )
                camera = frame.camera
                self.assertEqual(
                    set(vars(camera)),
                    {"x_m", "y_m", "height_m", "fx", "fy", "cx", "cy"},
                )
                self.assertTrue(
                    0 < camera.x_m < self.room.width
                    and 0 < camera.y_m < self.room.depth
                )
                self.assertAlmostEqual(camera.fx, 0.5 / tan(radians(bench.FOV / 2)))
                self.assertAlmostEqual(camera.fx * shape[1], camera.fy * shape[0])
                self.assertEqual((camera.cx, camera.cy), (0.5, 0.5))
                for det in dets:
                    self.assertIsInstance(det, bench.geometry.Detection)
                    self.assertIn(
                        det.label, set(bench.geometry.SIZES) | {"door", "window"}
                    )
                    x1, y1, x2, y2 = det.box
                    self.assertTrue(
                        0 <= x1 < x2 <= shape[1] and 0 <= y1 < y2 <= shape[0]
                    )
                    self.assertTrue(0 <= det.confidence <= 1)
                    self.assertIsNone(det.hint)
        for (a, _, _), (b, _, _) in zip(static[1], walk[1]):
            self.assertEqual(
                (a.azimuth_deg, a.pitch_deg, a.roll_deg),
                (b.azimuth_deg, b.pitch_deg, b.roll_deg),
            )
            self.assertGreater(
                hypot(a.camera.x_m - b.camera.x_m, a.camera.y_m - b.camera.y_m), 0.3
            )

    def test_render_uses_unreported_pose(self):
        with patch.object(bench, "detections", return_value=[]) as detect:
            _, observations = bench.capture(self.room, "walk")
        for (frame, _, _), call in zip(observations, detect.call_args_list):
            _, _, position, angles, _ = call.args
            camera = frame.camera
            self.assertNotEqual(position, (camera.x_m, camera.y_m, camera.height_m))
            self.assertNotEqual(angles[1:], (frame.pitch_deg, frame.roll_deg))

    def test_detector_noise(self):
        # A single large unoccluded door separates real and invented boxes by size.
        original = (200, 350, 400, 850)
        seen = set()
        with patch.object(bench, "visible", return_value=[(0, original, 1.0)]):
            for seed in bench.SEEDS["validation"]:
                room = bench.generate(seed)
                for index in range(16):
                    dets = bench.detections(room, index, None, None, 0.6)
                    real = [det for det in dets if det.box[3] - det.box[1] > 420]
                    if len(real) < len(dets):
                        seen.add("intruder")
                    if not real:
                        seen.add("miss")
                    elif real[0].label != "door":
                        seen.add("confusion")
                    elif real[0].box != original:
                        seen.add("jitter")
        self.assertEqual(seen, {"miss", "intruder", "confusion", "jitter"})

    def test_dispatch(self):
        with patch.object(bench.geometry, "fuse", return_value=({}, [], [])) as fuse:
            bench.solve("center", *self.inputs["center"])
            fuse.assert_called_once_with(*self.inputs["center"], guided_openings=True)
        for method in ("walk", "static"):
            engine = SimpleNamespace(reconstruct=Mock(return_value=({}, [], [])))
            with patch.dict(sys.modules, {"walk": engine}):
                bench.solve(method, *self.inputs[method])
                engine.reconstruct.assert_called_once_with(
                    *self.inputs[method], review={}
                )

    def test_csv_contract(self):
        output = io.StringIO()
        argv = ["walk_trials.py", "--split", "validation", "--method", "center"]
        with (
            patch.object(sys, "argv", argv),
            patch.object(bench, "capture", return_value=self.inputs["center"]),
            patch.object(bench.geometry, "fuse", return_value=({}, [], [])),
            redirect_stdout(output),
        ):
            bench.main()
        rows = list(csv.DictReader(io.StringIO(output.getvalue())))
        self.assertEqual(
            [int(row["seed"]) for row in rows], list(bench.SEEDS["validation"])
        )
        self.assertTrue(
            all(
                row["frames"] == "16" and row["openings_width_mae_m"] == ""
                for row in rows
            )
        )


class MetricTests(unittest.TestCase):
    def test_maximum_cardinality_and_minimum_distance(self):
        def chair(x):
            return Solid("chair", x, 0, 1, 1, 1)

        truth = [chair(0), chair(0.4)]
        predicted = [chair(0.15), chair(-0.2)]
        self.assertEqual(
            bench.matches(truth, predicted),
            [(truth[0], predicted[1]), (truth[1], predicted[0])],
        )
        self.assertEqual(bench.matches(truth, [chair(0.15)]), [(truth[0], chair(0.15))])
        self.assertEqual(len(bench.matches([chair(0)], [chair(0.3)])), 1)
        self.assertFalse(bench.matches([chair(0)], [chair(0.301)]))
        self.assertFalse(bench.matches([chair(0)], [Solid("desk", 0, 0, 1, 1, 1)]))
        self.assertEqual(bench.scores([], [])[0]["f1"], 1)

    def test_wall_offsets_duplicates_and_sizes(self):
        truth = (
            Solid("door", 0, 3.8, 1, 0.02, 2, wall=4),
            Solid("window", 5, 5, 2, 0.02, 1, wall=3),
            Solid("desk", 2, 2, 1.2, 0.6, 0.8, pi / 2),
        )
        room = Room(19000, "living", "ordinary", 6, 5, truth)
        openings = [
            {"type": "door", "wall_id": "W4", "width_m": 0.9, "offset_m": 1.2},
            {"type": "window", "wall_id": "W3", "width_m": 1.7, "offset_m": 1},
            {"type": "door", "wall_id": "W1", "width_m": 1, "offset_m": 0.1},
        ]
        desk = {
            "type": "desk",
            "wall_id": "W2",
            "x_m": 2,
            "y_m": 2,
            "w_m": 1.1,
            "d_m": 0.7,
            "h_m": 0.9,
        }
        prediction = bench.proposals(room, openings, [desk, desk])
        result = bench.evaluate(room, prediction)
        self.assertEqual(result["furniture_tp"], 1)
        self.assertEqual(result["furniture_fp"], 1)
        self.assertEqual(result["furniture_strong_overlaps"], 1)
        self.assertAlmostEqual(result["furniture_f1"], 2 / 3)
        self.assertEqual(result["openings_fp"], 1)
        self.assertEqual(result["openings_tp"], 2)
        self.assertAlmostEqual(result["openings_width_mae_m"], 0.2)
        for key in ("x_size", "y_size", "height"):
            self.assertAlmostEqual(result[f"furniture_{key}_mae_m"], 0.1)
        a = Solid("door", 0.1, 0, 1, 0, 0, wall=1)
        b = Solid("door", 0, 0.1, 1, 0, 0, wall=4)
        self.assertFalse(bench.matches([a], [b]))

    def test_overlap_threshold(self):
        a = Solid("chair", 0, 0, 1, 1, 1)
        b = Solid("desk", 0.5, 0, 1, 1, 1)
        self.assertEqual(bench.strong_overlaps([a, b]), 0)
        self.assertEqual(bench.strong_overlaps([a, Solid("desk", 0.49, 0, 1, 1, 1)]), 1)


if __name__ == "__main__":
    unittest.main()
