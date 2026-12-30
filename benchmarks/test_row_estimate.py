import unittest
from importlib.util import find_spec
from types import SimpleNamespace as Record


@unittest.skipUnless(
    find_spec("numpy") and find_spec("positioning"),
    "install the Vision dependencies for projection",
)
class RowTests(unittest.TestCase):
    def setUp(self):
        self.pose = Record(index=0, azimuth_deg=0, pitch_deg=0, roll_deg=0)
        self.shape = (1200, 900)
        self.camera = (4.5, 4, 1.45)
        self.size = (0.8, 0.5, 0.75)
        # 90 degrees, focal 450 px, center 3 m in front and 0.6 m to the right.
        # Min x is on the far face and max x is on the near face.
        self.box = (
            450 + 450 * 0.2 / 3.25,
            600 + 450 * 0.7 / 3.25,
            450 + 450 / 2.75,
            600 + 450 * 1.45 / 2.75,
        )

    def test_exact_furniture_with_hidden_feet(self):
        from row_estimate import from_top

        for bottom in (750, self.box[3]):
            x, y = from_top(
                (*self.box[:3], bottom),
                self.shape,
                self.pose,
                90,
                self.size,
                self.camera,
            )
            self.assertAlmostEqual(x, 5.1)
            self.assertAlmostEqual(y, 1.0)

    def test_abstain_without_top_or_sides(self):
        from row_estimate import from_top

        for box in ((500, 5, 700, 460), (0, 710, 900, 930), (180, 600, 680, 820)):
            self.assertIsNone(
                from_top(box, self.shape, self.pose, 90, self.size, self.camera)
            )

    @unittest.skipUnless(
        find_spec("geometry") and find_spec("cv2"), "set PYTHONPATH=edge-cloud/vision"
    )
    def test_input_calibration_and_duplicate_observations(self):
        from row_estimate import predict

        meta = Record(
            declared_dimensions_m=Record(width=9, depth=8), capture_fov_deg=90
        )
        desk = Record(label="student_desk", box=self.box)
        frame = (self.pose, self.shape, [desk])
        second = (Record(**(vars(self.pose) | {"index": 1})), self.shape, [desk])
        (obj,) = predict(meta, [frame, second], measured={"student_desk": self.size})
        self.assertAlmostEqual(obj["x_m"], 5.1)
        self.assertEqual(len(predict(meta, [(self.pose, self.shape, [desk, desk])])), 2)
        for kwargs in (
            {"offset": 4.5},
            {"radius": -1},
            {"measured": {"chair": [1, 0, 1]}},
        ):
            with self.assertRaises(ValueError):
                predict(meta, [frame], **kwargs)

    @unittest.skipUnless(
        all(find_spec(name) for name in ("geometry", "cv2", "scipy")),
        "set PYTHONPATH=edge-cloud/vision and install Vision dependencies",
    )
    def test_seminar_with_empty_seats_and_noisy_boxes(self):
        from room_trials import hall_trial, seminar_case

        def trial(method):
            return hall_trial(54, method=method, **seminar_case())

        standard = trial("standard")
        guided = trial("guided")
        measured = trial("measured")
        self.assertEqual(measured["objects"], 25)
        self.assertGreater(guided["matched_30cm"], standard["matched_30cm"])
        self.assertGreater(measured["matched_30cm"], guided["matched_30cm"])
        self.assertGreaterEqual(measured["matched_30cm"], 20)
        self.assertLessEqual(measured["proposals"], 32)
        self.assertLess(measured["wrong_desk_axis"], standard["wrong_desk_axis"])
