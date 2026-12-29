from itertools import pairwise
from math import radians, tan
from types import SimpleNamespace

import pytest

from geometry import Detection, _suppress_furniture, _views, fuse, project


def view(yaw, *boxes, fov=80):
    frame = SimpleNamespace(azimuth_deg=yaw, pitch_deg=0, roll_deg=0)
    focal = 320 / tan(radians(fov / 2))

    def pixel(angle):
        return 320 + focal * tan(radians(angle - yaw))

    detections = [
        Detection(label, score, (pixel(left), top, pixel(right), bottom))
        for label, score, left, right, top, bottom in boxes
    ]
    return frame, (640, 640), detections


def plan(*views, width=4, depth=4):
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=width, depth=depth),
        capture_fov_deg=80,
    )
    return fuse(meta, views)


def test_adjacent_frames_across_zero_and_clipped_edge():
    first = view(315, ("sofa", 0.9, 337, 358, 180, 470))
    second = view(360, ("sofa", 0.7, 336, 359, 180, 470))
    _, openings, items = plan(first, second)
    assert not openings
    assert len(items) == 1
    assert items[0]["confidence"] == 0.9
    assert items[0]["wall_id"] == "W1"
    assert items[0]["w_m"] == plan(second)[2][0]["w_m"]
    assert plan(second, first) == plan(first, second)


def test_oblique_center_is_midpoint_of_projected_wall_segment():
    frame, shape, detections = view(45, ("door", 0.9, 20, 40, 100, 500))
    wall, center, span, corner = project(detections[0].box, frame, shape, 80, 4, 4)
    assert wall == 0 and not corner
    start, end = (2 + 2 * tan(radians(angle)) for angle in (20, 40))
    assert center == pytest.approx((start + end) / 2)
    assert span == pytest.approx(end - start)


@pytest.mark.parametrize("margin, clipped", [(2, True), (3, True), (4, False)])
@pytest.mark.parametrize("left", [True, False])
def test_near_horizontal_edge_is_clipped(margin, clipped, left):
    x1, x2 = (margin, 180) if left else (460, 640 - margin)
    box = Detection("door", 0.9, (x1, 100, x2, 500))
    observation = (view(0)[0], (640, 640), [box])
    assert next(_views([observation], 80, 4, 4)).clipped is clipped


def test_corner_changes_wall_and_exact_vertex_survives():
    left = view(35, ("cabinet", 0.6, 32, 54, 100, 450))
    right = view(60, ("cabinet", 0.8, 36, 58, 105, 445))
    assert [plan(v)[2][0]["wall_id"] for v in (left, right)] == ["W1", "W2"]
    _, _, items = plan(left, right)
    assert len(items) == 1
    assert items[0]["wall_id"] == "W2"
    assert items[0]["needs_review"]
    frame = view(45)[0]
    _, offset, span, corner = project((250, 100, 390, 400), frame, (640, 640), 80, 4, 4)
    assert corner and span > 0
    assert min(offset, 4 - offset) == pytest.approx(span / 2)


def test_distinct_chairs_in_two_views_and_duplicate_in_one():
    chairs = [
        ("chair", 0.8, 5, 15, 250, 450),
        ("chair", 0.7, 13, 23, 250, 450),
    ]
    duplicate = ("chair", 0.5, 5.2, 15.1, 252, 447)
    first = view(0, *chairs, duplicate)
    second = view(40, *chairs)
    _, _, items = plan(first, second)
    assert len(items) == 2
    assert items[0]["x_m"] < items[1]["x_m"]
    assert plan(second, first) == plan(first, second)


def test_no_chain():
    views = [
        view(yaw, ("chair", 0.7, start, start + 20, 200, 400))
        for yaw, start in [(0, 0), (10, 7), (20, 14)]
    ]
    assert len(plan(*views)[2]) == 2


def test_same_image_partial_overlap_preserves_distinct_centers():
    scene = view(
        0,
        ("chair", 0.8, -10, 10, 200, 400),
        ("chair", 0.7, -2, 18, 200, 400),
    )
    assert len(plan(scene)[2]) == 2


@pytest.mark.parametrize(
    ("first", "second"),
    [
        (("desk", 0.7, 6, 26, 100, 450), ("desk", 0.8, 13, 22, 220, 350)),
        (("chair", 0.7, 4, 22, 100, 450), ("chair", 0.8, 6, 18, 220, 350)),
    ],
)
def test_plan_supports_unequal_boxes_only_between_frames(first, second):
    a, b = view(0, first), view(45, second)
    _, _, items = plan(a, b)
    assert len(items) == 1 and items[0]["needs_review"]
    assert plan(b, a) == plan(a, b)
    _, _, together = plan(view(0, first, second))
    assert len(together) == 2 and all(item["needs_review"] for item in together)


def test_fragment_does_not_shrink_complete_estimate():
    full = view(0, ("sofa", 0.7, 5, 30, 150, 450))
    fragment = view(45, ("sofa", 0.8, 5, 12, 175, 450))
    _, _, items = plan(full, fragment)
    assert len(items) == 1 and items[0]["needs_review"]
    assert items[0]["w_m"] == plan(full)[2][0]["w_m"]


def test_corner_fallback_uses_rotated_footprints():
    a = view(30, ("cabinet", 0.7, 37, 48, 100, 450))
    b = view(60, ("cabinet", 0.8, 40, 52, 225, 370))
    assert [plan(v)[2][0]["wall_id"] for v in (a, b)] == ["W1", "W2"]
    _, _, items = plan(a, b)
    assert len(items) == 1 and items[0]["needs_review"]


def test_broad_box_does_not_absorb_two_chairs_seen_together():
    chairs = view(
        0,
        ("chair", 0.8, 4, 14, 200, 400),
        ("chair", 0.7, 15, 25, 200, 400),
    )
    broad = view(45, ("chair", 0.9, 4, 25, 180, 420))
    _, _, items = plan(chairs, broad)
    assert len(items) >= 2
    assert all(item["needs_review"] for item in items)
    assert plan(broad, chairs) == plan(chairs, broad)


def test_distinct_footprints_in_separate_vertical_bands_are_reviewed():
    a = view(0, ("chair", 0.7, 6, 26, 30, 160))
    b = view(45, ("chair", 0.8, 10, 22, 350, 600))
    _, _, items = plan(a, b)
    assert len(items) == 2 and all(item["needs_review"] for item in items)


@pytest.mark.parametrize("yaw", [0, 90, 180, 270])
def test_four_cabinet_bands_keep_the_strongest_footprint(yaw):
    boxes = [
        ("cabinet", score, yaw - 10 + shift, yaw + 10 + shift, top, top + 90)
        for score, shift, top in [
            (0.7, 0, 40),
            (0.9, 1, 150),
            (0.5, -1, 260),
            (0.8, 0.5, 370),
        ]
    ]
    expected = plan(view(yaw, boxes[1]))[2][0]
    items = plan(view(yaw, *boxes))[2]
    assert items == [dict(expected, needs_review=True)]
    assert items == plan(view(yaw, *reversed(boxes)))[2]


def test_overlapping_beds_keep_stronger_and_stable_ids():
    a = view(0, ("bed", 0.85, 6, 26, 100, 240))
    b = view(45, ("bed", 0.18, 7, 27, 350, 600))
    other = view(0, ("desk", 0.6, 6, 26, 100, 240))
    items = plan(a, b, other)[2]
    assert items == plan(other, b, a)[2]
    assert [(item["type"], item["id"]) for item in items] == [
        ("bed", "F1"),
        ("desk", "F2"),
    ]
    assert items[0] == dict(plan(a)[2][0], needs_review=True)


def test_equal_confidence_is_stable_when_detection_order_changes():
    a = ("cabinet", 0.8, -10, 10, 30, 160)
    b = ("cabinet", 0.8, -9, 11, 350, 600)
    items = plan(view(0, a, b))[2]
    assert items == plan(view(0, b, a))[2]
    assert len(items) == 1 and items[0]["needs_review"]


def test_identical_footprints_on_different_walls_remain_distinct():
    proposals = [
        ({"type": "chair", "wall_id": wall, "confidence": 0.8}, (0.25, 0.25, 0.5, 0.5))
        for wall in ("W1", "W4")
    ]
    items = _suppress_furniture(proposals)
    assert len(items) == 2 and all(item["needs_review"] for item in items)


@pytest.mark.parametrize(("width", "count"), [(0.75, 1), (0.7499, 2)])
def test_footprint_iou_boundary_and_raw_confidence(width, count):
    weak = {"type": "chair", "wall_id": "W1", "confidence": 0.70001}
    strong = dict(weak, confidence=0.70002)
    items = _suppress_furniture(
        [
            (weak, (1, 0.25, 1, 0.5)),
            (strong, (1, 0.25, width, 0.5)),
        ]
    )
    assert len(items) == count
    assert all(item["needs_review"] for item in items)
    assert items[-1] is strong


def test_suppressed_middle_footprint_cannot_remove_a_third():
    proposals = [
        ({"type": "chair", "wall_id": "W1", "confidence": score}, (x, 0.25, 1, 0.5))
        for score, x in [(0.9, 1), (0.8, 1.14), (0.7, 1.28)]
    ]
    items = _suppress_furniture(proposals)
    assert [item["confidence"] for item in items] == [0.9, 0.7]


def test_off_center_containment_is_not_enough_for_complete_boxes():
    broad = view(0, ("desk", 0.8, 0, 30, 180, 400))
    narrow = view(45, ("desk", 0.7, 21, 28, 180, 400))
    _, _, items = plan(broad, narrow)
    assert len(items) == 2 and all(item["needs_review"] for item in items)


def test_perpendicular_footprints_alone_do_not_merge():
    a = view(20, ("cabinet", 0.7, 37, 45, 100, 450))
    b = view(70, ("cabinet", 0.8, 46, 53, 100, 450))
    _, _, items = plan(a, b)
    assert {item["wall_id"] for item in items} == {"W1", "W2"}
    assert all(item["needs_review"] for item in items)


def test_crossing_north_west_corner():
    left = view(300, ("window", 0.6, 302, 324, 100, 450))
    right = view(345, ("window", 0.8, 306, 328, 105, 445))
    assert [plan(v)[1][0]["wall_id"] for v in (left, right)] == ["W4", "W1"]
    _, windows, furniture = plan(left, right)
    assert not furniture and len(windows) == 1
    assert windows[0]["needs_review"] and not windows[0]["confirmed"]


def test_openings_fit_and_touch_without_changing_labels():
    scene = view(
        0,
        ("window", 0.9, -35, -5, 100, 400),
        ("door", 0.7, -15, 15, 100, 500),
        ("window", 0.6, 5, 35, 100, 400),
        ("door", 0.4, -35, -5, 100, 400),
    )
    _, openings, _ = plan(scene, width=3.123456)
    assert [o["id"] for o in openings] == ["WIN1", "D1", "WIN2"]
    for item in openings:
        assert not item["confirmed"] and item["needs_review"]
        assert item["width_m"] / 2 <= min(item["offset_m"], 3.123456 - item["offset_m"])
    for a, b in pairwise(openings):
        assert b["offset_m"] - a["offset_m"] >= (a["width_m"] + b["width_m"]) / 2 - 1e-9


def test_nearly_coincident_openings_keep_stronger_proposal():
    scene = view(
        0,
        ("window", 0.8, -10, 10, 100, 400),
        ("door", 0.7, -9, 11, 100, 500),
    )
    _, openings, _ = plan(scene)
    assert len(openings) == 1
    assert openings[0]["type"] == "window" and openings[0]["needs_review"]
    assert openings[0]["width_m"] > 0.5


@pytest.mark.parametrize("yaw", [0, 90, 180, 270])
def test_footprints_in_small_room_and_malformed_boxes(yaw):
    frame, shape, dets = view(yaw, ("bed", 0.9, yaw - 32, yaw + 32, 120, 450))
    dets.extend(
        [
            Detection("chair", 0.5, (10, 10, 10, 50)),
            Detection("chair", 0.5, (float("nan"), 10, 30, 50)),
            Detection("person", 0.8, (0, 0, 640, 640)),
        ]
    )
    w, d = 0.35276, 0.24123
    _, openings, items = plan((frame, shape, dets), width=w, depth=d)
    assert not openings and len(items) == 1
    item = items[0]
    dx, dy = item["w_m"], item["d_m"]
    if yaw in (90, 270):
        dx, dy = dy, dx
    for center, size, limit in [(item["x_m"], dx, w), (item["y_m"], dy, d)]:
        assert size > 0
        assert min(center, limit - center) >= size / 2 - 0.001
