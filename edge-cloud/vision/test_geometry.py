from itertools import pairwise
from math import cos, radians, sin, tan
from types import SimpleNamespace

import pytest

from geometry import (
    SIZES,
    Detection,
    _camera,
    _suppress_furniture,
    _views,
    fuse,
    project,
)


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


@pytest.mark.parametrize("roll", [-90, -15, 15, 90])
def test_pixel_rays_follow_android_device_to_world_matrix(roll):
    # Portrait, rear camera facing north. Android sends atan2(R[6], R[7]).
    # Evaluate R @ [image right, image up, -1] independently of the projector.
    from math import atan2, hypot

    a = radians(roll)
    rows = ((cos(a), -sin(a), 0), (0, 0, -1), (sin(a), cos(a), 0))
    pose = SimpleNamespace(azimuth_deg=0, pitch_deg=0, roll_deg=roll)
    ray = _camera(pose, (800, 600), 90)
    for u, v in [(300, 400), (500, 300), (240, 512)]:
        camera = ((u - 300) / 300, (400 - v) / 300, -1)
        east, north, up = (sum(x * y for x, y in zip(row, camera)) for row in rows)
        assert ray(u, v) == pytest.approx(
            (atan2(east, north), atan2(up, hypot(east, north)))
        )


def synthetic(yaw, pitch, roll, fov, *objects):
    """Project upright front faces from a camera at the center of the room."""
    frame = SimpleNamespace(azimuth_deg=yaw, pitch_deg=pitch, roll_deg=roll)
    pitch, roll = radians(pitch), radians(roll)
    focal = 400 / tan(radians(fov / 2))
    detections = []
    for label, lateral, distance, width, base in objects:
        pixels = []
        for x in (lateral - width / 2, lateral + width / 2):
            for z in (base, base + SIZES[label][1]):
                up = z - 1.45
                forward = distance * cos(pitch) + up * sin(pitch)
                vertical = up * cos(pitch) - distance * sin(pitch)
                u = (x * cos(roll) + vertical * sin(roll)) / forward
                v = (-x * sin(roll) + vertical * cos(roll)) / forward
                pixels.append((400 + focal * u, 500 - focal * v))
        xs, ys = zip(*pixels)
        detections.append(Detection(label, 0.8, (min(xs), min(ys), max(xs), max(ys))))
    return frame, (1000, 800), detections


def check_bounds(items, width, depth):
    for index, item in enumerate(items, 1):
        assert item["id"] == f"F{index}"
        assert item["w_m"] > 0 and item["d_m"] > 0 and item["h_m"] > 0
        dx, dy = item["w_m"], item["d_m"]
        if item["wall_id"] in ("W2", "W4"):
            dx, dy = dy, dx
        assert dx / 2 - 0.001 <= item["x_m"] <= width - dx / 2 + 0.001
        assert dy / 2 - 0.001 <= item["y_m"] <= depth - dy / 2 + 0.001


@pytest.mark.parametrize("yaw", [0, 90, 180, 270, 360])
@pytest.mark.parametrize(
    "width,depth,pitch,roll,fov",
    [(10, 8, -15, 0, 60), (12, 14, -8, 4, 75), (8, 9, -22, -5, 85)],
)
def test_floor_projection(width, depth, yaw, pitch, roll, fov):
    scene = synthetic(yaw, pitch, roll, fov, ("student_desk", 0.45, 2.4, 0.8, 0))
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=width, depth=depth),
        capture_fov_deg=fov,
    )
    _, _, items = fuse(meta, [scene])
    check_bounds(items, width, depth)
    (item,) = items
    theta = radians(yaw)
    assert item["x_m"] == pytest.approx(
        width / 2 + 0.45 * cos(theta) + 2.65 * sin(theta), abs=0.15
    )
    assert item["y_m"] == pytest.approx(
        depth / 2 + 0.45 * sin(theta) - 2.65 * cos(theta), abs=0.15
    )
    assert item["w_m"] == pytest.approx(0.8, abs=0.15)
    assert item["d_m"] == 0.5


@pytest.mark.parametrize("label", ["student_desk", "lecture_seat", "chair"])
@pytest.mark.parametrize("yaw", [0, 90, 180, 270])
def test_rows_and_repeated_observations(label, yaw):
    objects = [
        (label, x, distance, 0.55, 0) for distance in (2.5, 4.2) for x in (-0.8, 0, 0.8)
    ]
    scene = synthetic(yaw, -15, 0, 80, *objects)
    items = plan(scene, scene, width=12, depth=12)[2]
    assert len(items) == len(objects)
    check_bounds(items, 12, 12)
    assert len({(i["x_m"], i["y_m"]) for i in items}) == len(objects)
    assert all(i["needs_review"] for i in items)


@pytest.mark.parametrize("label", ["chair", "student_desk"])
def test_aligned_rows_in_different_frames(label):
    scenes = [
        synthetic(0, -10, 0, 80, (label, 0, distance, 0.55, 0)) for distance in (4, 4.8)
    ]
    items = plan(*scenes, width=12, depth=14)[2]
    assert len(items) == 2
    assert abs(items[0]["y_m"] - items[1]["y_m"]) == pytest.approx(0.8)


@pytest.mark.parametrize("label", ["chair", "student_desk"])
def test_identical_fallback_footprints_do_not_erase_rows(label):
    scenes = [view(0, (label, 0.8, -5, 5, y, y + 80)) for y in (90, 195)]
    items = plan(*scenes, width=12, depth=14)[2]
    assert len(items) == 2 and all(item["needs_review"] for item in items)


@pytest.mark.parametrize(
    "box", [(0, 300, 410, 500), (230, 300, 410, 640), (230, 90, 410, 310)]
)
def test_unreliable_base_falls_back_to_wall(box):
    scene = (view(0)[0], (640, 640), [Detection("chair", 0.8, box)])
    (item,) = plan(scene, width=10, depth=10)[2]
    assert item["y_m"] == item["d_m"] / 2
    assert item["needs_review"]


def test_occluded_base_and_visible_alternative():
    scene = synthetic(0, -10, 0, 80, ("chair", 0, 3, 0.5, 0))
    x1, y1, x2, y2 = scene[2][0].box
    blocked = (
        scene[0],
        scene[1],
        scene[2] + [Detection("person", 0.9, (x1, y1, x2, y2 + 80))],
    )
    assert plan(blocked, width=10, depth=10)[2][0]["y_m"] == 0.25
    assert (
        plan(blocked, scene, width=10, depth=10)[2]
        == plan(scene, width=10, depth=10)[2]
    )


@pytest.mark.parametrize(
    "first,second",
    [
        ("chair", "office_chair"),
        ("desk", "student_desk"),
        ("table", "teacher_desk"),
        ("whiteboard", "blackboard"),
        ("cabinet", "wardrobe"),
        ("tv", "monitor"),
    ],
)
def test_cross_class_alternatives_and_openings(first, second):
    scene = view(
        0,
        (first, 0.7, -10, 10, 200, 470),
        (second, 0.9, -10, 10, 200, 470),
        ("window", 0.7, -10, 10, 200, 470),
        ("door", 0.8, 15, 30, 200, 500),
    )
    _, openings, items = plan(scene, width=8, depth=8)
    assert {o["type"] for o in openings} == {"window", "door"}
    (item,) = items
    assert item["type"] == second and item["needs_review"]
    assert item["h_m"] == SIZES[second][1]


def test_surface_items_and_wall_items_have_separate_planes():
    scene = synthetic(
        0,
        -10,
        0,
        80,
        ("desk", 0, 2.5, 1.4, 0),
        ("monitor", 0, 2.8, 0.5, 0.75),
        ("whiteboard", 0, 5, 2, 1),
    )
    items = {i["type"]: i for i in plan(scene, width=10, depth=10)[2]}
    assert items["desk"]["y_m"] == pytest.approx(2.175)
    assert items["monitor"]["y_m"] == pytest.approx(2.2 - SIZES["monitor"][0] / 2)
    assert items["whiteboard"]["y_m"] == 0.04


def test_monitor_without_visible_support_uses_wall_fallback():
    scene = synthetic(0, -10, 0, 80, ("monitor", 0, 2.8, 0.5, 0.75))
    (item,) = plan(scene, width=10, depth=10)[2]
    assert item["y_m"] == item["d_m"] / 2
    assert item["needs_review"]


@pytest.mark.parametrize("yaw", [22, 38, 55, 121, 215, 308, 349])
def test_oblique_bearing_in_rectangular_room(yaw):
    scene = synthetic(yaw, -12, 0, 80, ("armchair", 0, 2.7, 0.85, 0))
    (item,) = plan(scene, width=10, depth=12)[2]
    theta = radians(yaw)
    x, y = 5 + 2.7 * sin(theta), 6 - 2.7 * cos(theta)
    if item["wall_id"] in ("W1", "W3"):
        y -= 0.425 if item["wall_id"] == "W1" else -0.425
    else:
        x += 0.425 if item["wall_id"] == "W2" else -0.425
    assert (item["x_m"], item["y_m"]) == pytest.approx((x, y), abs=0.01)


def test_distinct_chair_and_desk_even_with_overlapping_boxes():
    scene = view(0, ("chair", 0.8, -9, 9, 200, 470), ("desk", 0.7, -10, 10, 200, 480))
    items = plan(scene, width=10, depth=10)[2]
    assert {item["type"] for item in items} == {"chair", "desk"}
    assert all(item["needs_review"] for item in items)


@pytest.mark.parametrize("label", sorted(SIZES))
def test_each_furniture_type_fits_even_near_corner(label):
    scene = view(45, (label, 0.9, 36, 54, 100, 440))
    items = plan(scene, width=3.123456, depth=3.123456)[2]
    check_bounds(items, 3.123456, 3.123456)
    assert items[0]["type"] == label


def test_furniture_limit_keeps_strongest_and_stable_ids():
    scene = view(0)
    for i in range(520):
        x = 5 + i % 26 * 24
        y = 5 + i // 26 * 30
        scene[2].append(Detection("chair", (i + 1) / 520, (x, y, x + 20, y + 26)))
    items = plan(scene, width=20, depth=20)[2]
    assert len(items) == 512
    assert min(i["confidence"] for i in items) == round(9 / 520, 4)
    check_bounds(items, 20, 20)
    assert items == plan((scene[0], scene[1], scene[2][::-1]), width=20, depth=20)[2]


@pytest.mark.parametrize("yaw", [0, 90, 180, 270])
@pytest.mark.parametrize("label", ["student_desk", "lecture_seat"])
def test_occluded_rows_use_shared_top_height(yaw, label):
    width = 0.8 if label == "student_desk" else 0.55
    # The nearest row is visible. The others have feet hidden by another row.
    objects = [(label, x, r, width, 0) for r in (2.6, 3.8, 5.0) for x in (-0.9, 0, 0.9)]
    scene = synthetic(yaw, 0, 0, 60, *objects)
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=12, depth=12), capture_fov_deg=60
    )
    items = fuse(meta, [scene])[2]
    check_bounds(items, 12, 12)
    assert len(items) == 9
    for _, x, r, _, _ in objects:
        angle = radians(yaw)
        r += SIZES[label][0] / 2
        expected_x = 6 + x * cos(angle) + r * sin(angle)
        expected_y = 6 + x * sin(angle) - r * cos(angle)
        assert any(
            abs(item["x_m"] - expected_x) < 0.06
            and abs(item["y_m"] - expected_y) < 0.06
            for item in items
        )


def test_row_inference_requires_consistent_scale():
    scene = synthetic(
        0, 0, 0, 80, ("student_desk", 0, 2.6, 1.3, 0), ("student_desk", 0, 3.8, 0.55, 0)
    )
    items = plan(scene, width=12, depth=12)[2]
    assert len(items) == 2
    assert min(i["y_m"] for i in items) == 0.25


def test_slight_heading_error_in_overlapping_frames():
    first = synthetic(0, 0, 0, 80, ("chair", 0, 4, 0.5, 0))
    second = synthetic(4, 0, 0, 80, ("chair", 0, 4, 0.5, 0))
    assert len(plan(first, second, width=12, depth=12)[2]) == 1
    adjacent = synthetic(8, 0, 0, 80, ("chair", 0, 4, 0.5, 0))
    assert len(plan(first, adjacent, width=12, depth=12)[2]) == 2


def test_seam_sliver_in_adjacent_frame_does_not_make_a_wall_ghost():
    whole = synthetic(0, 0, 0, 80, ("chair", 0.10, 3, 0.5, 0))
    # Project the two visible edges at 5° (left frame boundary) and 6.65°.
    frame = SimpleNamespace(azimuth_deg=45, pitch_deg=0, roll_deg=0)
    focal = 400 / tan(radians(40))
    z = 3 * cos(radians(45)) + 0.31 * sin(radians(45))
    right = 400 + focal * tan(radians(6.65 - 45))
    fragment = (
        frame,
        (1000, 800),
        [
            Detection(
                "chair", 0.6, (0, 500 + focal * 0.55 / z, right, 500 + focal * 1.45 / z)
            )
        ],
    )
    assert (
        plan(whole, fragment, width=12, depth=12)[2]
        == plan(whole, width=12, depth=12)[2]
    )


def test_placement_records_the_reason_for_a_wall_guess():
    scene = synthetic(0, 0, 0, 80, ("chair", 0, 3.2, 0.5, 0))
    dets = scene[2]
    dets.extend(
        [
            Detection("desk", 0.9, (50, 720, 390, 1000)),
            Detection("wardrobe", 0.8, (0, 130, 170, 500)),
            Detection("monitor", 0.7, (560, 130, 720, 240)),
            Detection("whiteboard", 0.9, (420, 160, 730, 420)),
        ]
    )
    views = list(_views([scene], 80, 10, 10))
    assert [v.placement for v in views] == [
        "floor",
        "bottom_cut",
        "side_cut",
        "no_support",
        "wall_mounted",
    ]
    assert all("placement" not in item for item in plan(scene, width=10, depth=10)[2])


def split_face(label, heading, distance, center, width, fov=60):
    """Visible interval on a north-facing vertical face, in a portrait JPEG."""
    yaw = radians(heading)
    left = max(center - width / 2, distance * tan(yaw - radians(fov / 2)))
    right = min(center + width / 2, distance * tan(yaw + radians(fov / 2)))
    assert right > left
    focal = 450 / tan(radians(fov / 2))
    points = []
    for x in (left, right):
        z = distance * cos(yaw) + x * sin(yaw)
        for h in (0, SIZES[label][1]):
            points.append(
                (
                    450 + focal * (x * cos(yaw) - distance * sin(yaw)) / z,
                    600 + focal * (1.45 - h) / z,
                )
            )
    xs, ys = zip(*points)
    box = max(0, min(xs)), min(ys), min(900, max(xs)), min(1200, max(ys))
    frame = SimpleNamespace(azimuth_deg=heading % 360, pitch_deg=0, roll_deg=0)
    return frame, (1200, 900), [Detection(label, 0.8, box)]


@pytest.mark.parametrize("kind,width", [("sofa", 2.4), ("desk", 1.65), ("bed", 1.8)])
def test_complementary_side_cuts_recover_one_center(kind, width):
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=10, depth=10), capture_fov_deg=60
    )
    pair = [split_face(kind, yaw, 2.9, 0.12, width) for yaw in (-22.5, 22.5)]
    items = fuse(meta, pair)[2]
    assert items == fuse(meta, pair[::-1])[2]
    (item,) = items
    assert item["x_m"] == pytest.approx(5.12, abs=0.01)
    assert item["y_m"] == pytest.approx(5 - 2.9 - SIZES[kind][0] / 2, abs=0.01)
    assert item["w_m"] == pytest.approx(width, abs=0.01)
    assert item["needs_review"]


def test_seam_rejects_occlusion_conflicts_and_missing_bases():
    from geometry import _join_fragments

    left = split_face("sofa", -22.5, 3, 0, 2.4)
    right = split_face("sofa", 22.5, 3, 0, 2.4)

    def joined(*frames):
        return list(_join_fragments(list(_views(frames, 60, 10, 10)), 10, 10))

    assert len(joined(left, right)) == 1
    assert len(joined(left, right, right)) == 3
    assert len(joined(left, split_face("sofa", 22.5, 3.8, 0, 2.4))) == 2
    assert len(joined(left, split_face("sofa", 22.5, 1.8, 0, 2.4))) == 2
    person = Detection("person", 0.9, (0, 100, 800, 1190))
    assert len(joined(left, (right[0], right[1], right[2] + [person]))) == 2
    assert len(joined(left, split_face("desk", 22.5, 3, 0, 1.6))) == 2


def test_wide_silhouette_with_both_bases_missing_is_one_unmeasured_guess():
    from geometry import _join_fragments

    pair = [split_face("sofa", yaw, 1.9, 0, 2.1) for yaw in (-22.5, 22.5)]

    def results(frames):
        return list(_join_fragments(list(_views(frames, 60, 10, 10)), 10, 10))

    (joined,) = results(pair)
    assert joined.placement == "shared_outline" and joined.distance is None
    assert joined.footprint[0] == pytest.approx(5, abs=0.01)
    assert joined.footprint[1] == pytest.approx(0.45)
    assert results(pair[::-1])[0].footprint == joined.footprint
    assert len(results([pair[0], pair[1], pair[1]])) == 3


def test_repeated_desk_rows_and_adjacent_wide_objects_do_not_form_a_chain():
    from geometry import _join_fragments

    parallel = [
        split_face("desk", yaw, 1.6, x, 1.2)
        for yaw in (-22.5, 22.5)
        for x in (-0.7, 0.7)
    ]
    frames = [
        (parallel[i][0], parallel[i][1], parallel[i][2] + parallel[i + 1][2])
        for i in (0, 2)
    ]
    assert len(list(_join_fragments(list(_views(frames, 60, 10, 10)), 10, 10))) >= 2
    seats = [split_face("student_desk", yaw, 1.6, 0, 0.8) for yaw in (-22.5, 22.5)]
    assert len(list(_join_fragments(list(_views(seats, 60, 10, 10)), 10, 10))) == 2


@pytest.mark.parametrize(
    "headings,cut", [((0, 45), -1), ((315, 0), 1), ((315, 0, 45), 0)]
)
def test_full_frame_crop_can_match_when_one_endpoint_is_unobserved(headings, cut):
    from geometry import _join_fragments

    frames = [split_face("sofa", a, 1.55, 0, 2.4) for a in headings]
    views = list(_views(frames, 60, 10, 10))
    (joined,) = list(_join_fragments(views, 10, 10))
    assert joined.placement == "shared_outline" and joined.distance is None
    assert joined.cut == cut and joined.clipped == bool(cut)
    assert list(_join_fragments(views[::-1], 10, 10)) == [joined]


@pytest.mark.parametrize("scale", [1, 2])
def test_relative_margin_is_optional_and_cannot_trigger_a_join(scale):
    frame = synthetic(0, 0, 0, 80, ("chair", 0, 3.2, 0.5, 0))[0]
    scene = (
        frame,
        (1000 * scale, 800 * scale),
        [Detection("desk", 0.9, tuple(x * scale for x in (8, 540, 315, 750)))],
    )
    (view,) = _views([scene], 80, 10, 10, margin=0.015)
    assert view.placement == "near_edge" and view.distance is None
    assert not view.clipped and view.cut == 0
    (regular,) = _views([scene], 80, 10, 10)
    assert regular.placement == "floor"


@pytest.mark.parametrize(
    ("elevation", "room", "top", "reason"),
    [
        (0.1, 10, 0.3, "above_horizon"),
        (-0.01, 10, 0.1, "out_of_range"),
        (-0.4, 4, -0.2, "outside_room"),
        (-0.4, 10, 0.5, "implausible_height"),
    ],
)
def test_wall_fallback_diagnostics(elevation, room, top, reason):
    from geometry import _placement

    _, distance, source = _placement(
        "desk", 0, 2, 1, (-0.2, 0.2), (elevation, top), (0, elevation), 0, room, room
    )
    assert distance is None and source == reason


def test_seam_ablation_keeps_original_wall_guess():
    frames = [split_face("desk", yaw, 3.2, 0, 1.35) for yaw in (337.5, 22.5)]
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=10, depth=10), capture_fov_deg=60
    )
    (measured,) = fuse(meta, frames)[2]
    (guess,) = fuse(meta, frames, join_fragments=False)[2]
    assert measured["y_m"] == pytest.approx(5 - 3.2 - 0.65 / 2)
    assert guess["y_m"] == pytest.approx(0.65 / 2)
