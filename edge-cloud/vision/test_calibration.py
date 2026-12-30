"""Calibrated reconstruction without cameras, model weights or network access."""

from math import radians
from types import SimpleNamespace

import pytest

from app import Calibration
from geometry import Detection, _views, fuse, intersect
from positioning import Lens, lens_position


def profile(**changes):
    return Calibration(
        **({"x_m": 3, "y_m": 4, "camera_height_m": 1.55, "classroom": True} | changes)
    )


def frame(yaw=0, index=0):
    return SimpleNamespace(index=index, azimuth_deg=yaw, pitch_deg=0, roll_deg=0)


def meta(cal):
    return SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=10, depth=8),
        calibration=cal,
        capture_fov_deg=90,
    )


@pytest.mark.parametrize(
    ("yaw", "expected"),
    [
        (0, (0, 3)),
        (90, (1, 4)),
        (180, (2, 7)),
        (270, (3, 4)),
        (45, (0, 7)),
        (315, (3, 7)),
    ],
)
def test_wall_offset_measured_clockwise_from_corner(yaw, expected):
    lens = Lens(3, 4, 1.55)
    assert intersect(radians(yaw), 10, 8, lens) == pytest.approx(expected)


@pytest.mark.parametrize(
    ("yaw", "x", "y"), [(0, 3, 3.8), (90, 3.2, 4), (180, 3, 4.2), (270, 2.8, 4)]
)
def test_rotation_tracks_lens_not_body(yaw, x, y):
    assert lens_position(profile(radius_m=0.2), frame(yaw)) == pytest.approx(
        (x, y, 1.55)
    )


def test_opening_and_floor_measurements_share_off_center_origin():
    # 90 degree field, focal length 400 px. The opening is 3.8 m away;
    # the desk front is 2 m away, below a 1.55 m camera.
    cal = profile(classroom=False, radius_m=0.2)
    raw = [
        (
            frame(),
            (1000, 800),
            [
                Detection("door", 0.9, (350, 310, 450, 670)),
                Detection("desk", 0.8, (280, 660, 520, 810)),
            ],
        )
    ]
    _, (door,), (desk,) = fuse(meta(cal), raw)
    assert (door["offset_m"], door["width_m"]) == pytest.approx((3, 0.95))
    assert (desk["x_m"], desk["y_m"]) == pytest.approx((3, 1.475))
    assert desk["needs_review"]


def desk_box(x=0, bottom=970):
    # Width 0.80, depth 0.50, height 0.75. Near edge at 2 m, far at 2.5 m.
    # Known upper edge on the far face independent of the visible feet.
    left = min((x - 0.4) / 2, (x - 0.4) / 2.5)
    right = max((x + 0.4) / 2, (x + 0.4) / 2.5)
    return Detection(
        "student_desk", 0.8, (400 + 400 * left, 628, 400 + 400 * right, bottom)
    )


def desk_profile():
    return profile(desk={"width_m": 0.8, "depth_m": 0.5, "height_m": 0.75})


def test_top_recovers_hidden_base_and_measured_dimensions():
    scene = (
        frame(),
        (600, 800),
        [Detection("student_desk", 0.8, (320, 428, 480, 600))],
    )
    cal = desk_profile()
    (view,) = _views([scene], 90, 10, 8, calibration=cal)
    assert view.placement == "top"
    (desk,) = fuse(meta(cal), [scene])[2]
    assert desk["wall_id"] == "W3"
    assert (
        desk["x_m"],
        desk["y_m"],
        desk["w_m"],
        desk["d_m"],
        desk["h_m"],
    ) == pytest.approx((3, 1.75, 0.8, 0.5, 0.75))
    assert desk["needs_review"]


def test_repeated_frame_pairs_are_not_invented_rows():
    raw = [
        (frame(index=i), (1000, 800), [desk_box(-0.58, 810), desk_box(0.58, 810)])
        for i in range(2)
    ]
    result = fuse(meta(desk_profile()), raw)[2]
    assert len(result) == 2
    assert sorted(d["x_m"] for d in result) == pytest.approx([2.42, 3.58])
    assert result == fuse(meta(desk_profile()), raw[::-1])[2]


@pytest.mark.parametrize(
    "box",
    [(380, 0, 420, 810), (0, 628, 800, 810), (50, 628, 750, 810), (320, 628, 480, 984)],
)
def test_inconsistent_or_unobserved_top_does_not_override_base(box):
    raw = [(frame(), (1000, 800), [Detection("student_desk", 0.9, box)])]
    (v,) = _views(raw, 90, 10, 8, calibration=desk_profile())
    assert v.placement != "top"
    assert fuse(meta(desk_profile()), raw) == fuse(meta(profile(classroom=False)), raw)


def test_guided_track_keeps_rows_and_best_photo():
    from reprojection import associate

    cal = desk_profile()
    raw = [
        (frame(index=i), (1000, 800), [desk_box(-0.58, 810), desk_box(0.58, 810)])
        for i in range(16)
    ]
    views = list(_views(raw, 90, 10, 8, calibration=cal))
    tracks = associate(views, raw, 90)
    assert len(tracks) == 2
    for v in tracks:
        assert sorted(e.frame for e in v.evidence) == list(range(16))
    review = {}
    furniture = fuse(meta(cal), raw, review=review)[2]
    assert len(furniture) == len(review) == 2
    assert sorted(d["x_m"] for d in furniture) == pytest.approx([2.42, 3.58])
    assert furniture == fuse(meta(cal), raw[::-1])[2]


def test_projection_abstains_on_ambiguous_neighbours():
    from reprojection import associate

    raw = [
        (frame(index=0), (1000, 800), [desk_box(0, 810)]),
        (frame(index=1), (1000, 800), [desk_box(-0.1, 810), desk_box(0.1, 810)]),
    ]
    views = list(_views(raw, 90, 10, 8, calibration=desk_profile()))
    # Only the first frame supplies a trusted center.
    from dataclasses import replace

    views[1:] = [replace(v, placement="occluded") for v in views[1:]]
    assert associate(views, raw, 90) == views
