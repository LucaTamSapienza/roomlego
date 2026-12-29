"""Synthetic inputs for the offline decision rule only."""

import numpy as np
import pytest

from depth_review import WALLS, assess_depth
from spike import center


def synthetic_capture(name):
    distances = dict(zip(WALLS, [1.5, 2.1, 1.8, 2.2]))
    rows = []
    for index in range(8):
        meters = distances[WALLS[index // 2]] if index % 2 == 0 else 8.0
        rows.append(
            {
                "index": index,
                "angle": index * 45,
                "pitch_deg": 0,
                "roll_deg": 0,
                **center(np.full((100, 100), meters)),
            }
        )
    return {
        "capture_id": f"synthetic-{name}",
        "room_id": f"fixture-{name}",
        "reference": f"fixture-{name}-measurements",
        "distances_m": distances,
        "visibility": dict.fromkeys(WALLS, "clear"),
        "rows": rows,
    }


def test_two_rooms_and_cardinal_frames_only():
    first, second = synthetic_capture("a"), synthetic_capture("b")
    first["rows"][0].update(angle=359, median_center_m=1.3)
    second["rows"].reverse()
    result = assess_depth([first, second])
    assert result["decision"] == "candidate_for_review"
    report = result["captures"][0]
    assert [s["index"] for s in report["samples"]] == [0, 2, 4, 6]
    assert report["samples"][0]["absolute_error_cm"] == 20
    assert report["dimension_errors_cm"] == {"depth": -20, "width": 0}
    assert report["reference"] == first["reference"]


def test_repeated_or_incomplete_captures_fall_back():
    a, b = synthetic_capture("a"), synthetic_capture("b")
    for captures in ([], [a], [a, a], [a, dict(b, room_id=a["room_id"])]):
        assert assess_depth(captures)["decision"] == "insufficient_evidence"
    b["rows"][1]["index"] = 0
    assert "invalid_burst" in assess_depth([a, b])["captures"][1]["issues"]


@pytest.mark.parametrize(
    ("change", "reason"),
    [
        ({"angle": 96}, "off_axis"),
        ({"pitch_deg": 5.1}, "off_axis"),
        ({"roll_deg": -6}, "off_axis"),
        ({"valid_center_pixels": 399}, "masked_center"),
        ({"valid_center_pixels": 0}, "invalid_coverage"),
        ({"median_center_m": None}, "invalid_depth"),
        ({"median_center_m": float("inf")}, "invalid_depth"),
    ],
)
def test_ineligible_center_has_no_error(change, reason):
    a, b = synthetic_capture("a"), synthetic_capture("b")
    b["rows"][2].update(change)
    result = assess_depth([a, b])
    assert result["decision"] == "insufficient_evidence"
    sample = result["captures"][1]["samples"][1]
    assert sample["excluded"] == reason
    assert "error_cm" not in sample


def test_occlusion_and_missing_measurement():
    a, b = synthetic_capture("a"), synthetic_capture("b")
    b["visibility"]["W3"] = "occluded"
    del b["distances_m"]["W4"]
    result = assess_depth([a, b])
    assert result["decision"] == "insufficient_evidence"
    samples = result["captures"][1]["samples"]
    assert samples[2]["excluded"] == "wall_not_verified"
    assert samples[3]["excluded"] == "invalid_reference"


def test_error_and_instability_cannot_cancel_out():
    a, b = synthetic_capture("a"), synthetic_capture("b")
    a["rows"][0]["median_center_m"] = 1.71
    a["rows"][4]["median_center_m"] = 1.59
    b["rows"][2]["median_center_m"] = 2.22
    b["rows"][6]["median_center_m"] = 2.32
    result = assess_depth([a, b])
    assert result["decision"] == "assisted"
    assert "unstable_errors" in result["issues"]
    assert "wall_error" in result["captures"][0]["issues"]
    assert "dimension_error" in result["captures"][1]["issues"]


def test_incomplete_evidence_retains_measured_errors():
    a, b = synthetic_capture("a"), synthetic_capture("b")
    a["rows"][0]["median_center_m"] = 2
    b["rows"][2]["valid_center_pixels"] = 399
    result = assess_depth([a, b])
    assert result["decision"] == "insufficient_evidence"
    assert "inaccurate_capture" in result["issues"]
    assert "incomplete_capture" in result["issues"]
