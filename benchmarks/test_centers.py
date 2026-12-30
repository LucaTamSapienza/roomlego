import unittest
from importlib.util import find_spec

from centers import compare


def chair(x, y, wall="W1"):
    return {"type": "chair", "x_m": x, "y_m": y, "wall_id": wall}


@unittest.skipUnless(
    find_spec("scipy"), "install the Vision yolo dependencies for matching"
)
class CenterTests(unittest.TestCase):
    def test_depth_error_and_wall_independence(self):
        actual = [chair(1, 0.25), chair(2, 1, "W2")]
        expected = [chair(1, 1.5), chair(2, 1.3)]
        result = compare(actual, expected)
        self.assertEqual(result["per_type"]["chair"], {"tp": 1, "fp": 1, "fn": 1})
        self.assertEqual(result["matched_mean_cm"], 30)

    def test_no_double_counting_or_greedy_mismatches(self):
        actual = [chair(1.11, 1), chair(0.82, 1), chair(1.1, 1)]
        expected = [chair(1, 1), chair(1.4, 1)]
        result = compare(actual, expected)
        self.assertEqual(result["per_type"]["chair"], {"tp": 2, "fp": 1, "fn": 0})
        self.assertEqual(result["matched_mean_cm"], 19.5)
        self.assertEqual(compare(list(reversed(actual)), expected), result)

    def test_unmatched_and_invalid(self):
        obj = chair(1, 1)
        result = compare([obj], [dict(obj, type="desk")])
        self.assertEqual(result["tp"], 0)
        self.assertIsNone(result["matched_mean_cm"])
        for bad in [True, -1, float("nan")]:
            with self.assertRaises(ValueError):
                compare([chair(bad, 0)], [])

    def test_wider_tolerance_retains_depth_errors(self):
        actual, expected = [chair(2, 1)], [chair(2, 1.6)]
        self.assertEqual(compare(actual, expected)["tp"], 0)
        self.assertEqual(compare(actual, expected, 0.6)["tp"], 1)
        with self.assertRaises(ValueError):
            compare(actual, expected, 0)
