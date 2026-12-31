"""Synthetic guided captures with known furniture and no model weights."""

from dataclasses import replace
from math import hypot
from types import SimpleNamespace

import numpy as np
import pytest

from apertures import refine
from compare_quality import indicators
from geometry import VisualHint, fuse
from quality import _limit, _rays, add_depth
from test_calibration import profile
from test_geometry import view


def capture(samples, count=16, classroom=False, guided=True):
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=4, depth=4),
        capture_fov_deg=80,
        calibration=profile(x_m=2, y_m=2, camera_height_m=1.45) if classroom else None,
    )
    observations = [view(i * 22.5) for i in range(count)]
    for index, sample in samples.items():
        observations[index] = sample
    for index, (frame, _, _) in enumerate(observations):
        frame.index = index
    review = {}
    _, openings, items = fuse(meta, observations, review=review, guided_openings=guided)
    assert [item["id"] for item in items] == [f"F{i + 1}" for i in range(len(items))]
    assert set(review) == {item["id"] for item in items}
    for item in items:
        entry = review[item["id"]]
        assert item["needs_review"]
        assert all(0 <= v <= 1 for v in entry["box"])
        assert any(
            det.label == item["type"]
            and [v / 640 for v in det.box] == pytest.approx(entry["box"])
            for det in observations[entry["frame"]][2]
        )
    return openings, items, review


def passage(yaw=0, prompt="open doorway", hint=None):
    hint = hint or VisualHint(beyond=True, scale=1)
    frame, shape, boxes = view(
        yaw, ("door", 0.8, -19, 20, 90, 600), ("chair", 0.8, -6, 6, 365, 520)
    )
    extra = [replace(boxes[0], label=prompt, confidence=0.4)] if prompt else []
    return (
        frame,
        shape,
        [*refine(boxes[:1], extra, shape), replace(boxes[1], hint=hint)],
    )


def storage(yaw, label, confidence, shift=0, vector=(1.0, 0.0)):
    center = round(yaw / 90) * 90 + shift
    frame, shape, boxes = view(
        yaw, (label, confidence, center - 10, center + 10, 140, 365)
    )
    hint = VisualHint(vote="cabinet", margin=0.05, vector=vector)
    return frame, shape, [replace(boxes[0], hint=hint)]


def test_synthetic_precision_recall_and_plan_overlap(monkeypatch):
    # The chair is in the next room. Two views name the same cabinet
    # differently. The desk and its chair share a legitimate footprint.
    samples = {
        0: passage(),
        4: view(90, ("desk", 0.9, 70, 110, 350, 565), ("chair", 0.8, 84, 96, 400, 560)),
        8: storage(180, "cabinet", 0.91),
        9: storage(202.5, "dresser", 0.7, 4),
    }
    truth = [("cabinet", 2, 3.75), ("chair", 3.75, 2), ("desk", 3.675, 2)]

    def score():
        openings, items, review = capture(samples)
        assert [o["type"] for o in openings] == ["door"]
        matches = sum(
            any(
                item["type"] == label and hypot(item["x_m"] - x, item["y_m"] - y) < 0.3
                for item in items
            )
            for label, x, y in truth
        )
        return (
            matches / len(items),
            matches / len(truth),
            indicators(items, review)["overlapping_pairs"],
        )

    assert score() == (1, 1, 1)
    monkeypatch.setattr(
        "guided_furniture.reconcile",
        lambda proposals, sources, distant, seams: (proposals, sources),
    )
    assert score() == (3 / 5, 1, 2)


def test_depth_and_visible_base_agree_beyond_an_open_passage():
    frame, shape, boxes = passage()
    u, v = np.meshgrid(np.arange(640), np.arange(640))
    z = _limit(
        SimpleNamespace(x=2, y=2, height=1.45), _rays(u, v, frame, shape, 80), 4, 4
    )
    z[365:520, 275:365] = 4
    meta = SimpleNamespace(
        calibration=None,
        declared_dimensions_m=SimpleNamespace(width=4, depth=4),
        capture_fov_deg=80,
    )
    detections = add_depth(boxes, z, frame, meta, passages=boxes[:1])
    assert detections[1].hint.beyond
    assert capture({0: (frame, shape, detections)})[1] == []
    z[365:520, 275:365] = 1.5
    detections = add_depth(boxes, z, frame, meta, passages=boxes[:1])
    assert len(capture({0: (frame, shape, detections)})[1]) == 1


@pytest.mark.parametrize("prompt", [None, "closed door", "window frame"])
def test_ambiguous_opening_preserves_the_object(prompt):
    _, items, review = capture({0: passage(prompt=prompt)})
    assert len(items) == 1 and review["F1"]["placement"] == "outside_room"


def test_no_deletion_on_single_weak_depth_or_foreground_evidence():
    weak = passage(hint=VisualHint(wall_ratio=2.2))
    assert len(capture({0: weak})[1]) == 1
    near = passage(22.5, hint=VisualHint(scale=1, point=(2, 0.6)))
    assert len(capture({0: passage(), 1: near})[1]) == 1
    frame, shape, boxes = passage()
    boxes[1] = replace(boxes[1], box=(160, 365, 300, 520))
    assert len(capture({0: (frame, shape, boxes)})[1]) == 1


def test_cross_view_storage_needs_visual_support_and_an_unambiguous_pair():
    first = storage(0, "cabinet", 0.91)
    second = storage(22.5, "dresser", 0.7, 4)
    _, items, review = capture({0: first, 1: second})
    assert [v["type"] for v in items] == ["cabinet"]
    assert review["F1"]["frame"] == 0
    unlike = storage(22.5, "dresser", 0.7, 4, vector=(0.0, 1.0))
    assert len(capture({0: first, 1: unlike})[1]) == 2
    pair = storage(0, "cabinet", 0.9)
    pair[2].extend(storage(0, "cabinet", 0.8, 8)[2])
    assert len(capture({0: pair, 1: second})[1]) == 3
    first[2].extend(storage(0, "dresser", 0.7, 4)[2])
    assert len(capture({0: first})[1]) == 2


def test_same_label_drift_keeps_the_best_observation():
    first = view(0, ("wardrobe", 0.9, -5, 5, 360, 620))
    second = view(22.5, ("wardrobe", 0.65, 1, 11, 360, 620))
    samples = {0: first, 1: second}
    assert len(capture(samples)[1]) == 2
    for _, _, boxes in samples.values():
        boxes[0] = replace(boxes[0], hint=VisualHint(vector=(1.0, 0.0)))
    _, items, review = capture(samples)
    assert len(items) == 1
    assert items[0]["x_m"] == 2 and review["F1"]["frame"] == 0


def test_borrowed_scale_requires_multiple_views_and_stable_references():
    weak = VisualHint(wall_ratio=2.2)
    samples = {0: passage(hint=weak), 1: passage(22.5, hint=weak)}
    assert len(capture(samples)[1]) == 1
    for index in (4, 8, 12):
        sample = storage(index * 22.5, "cabinet", 0.9)
        sample[2][0] = replace(sample[2][0], hint=VisualHint(scale=1))
        samples[index] = sample
    assert {item["type"] for item in capture(samples)[1]} == {"cabinet"}
    samples[1] = passage(22.5, hint=VisualHint(wall_ratio=1.0))
    assert {item["type"] for item in capture(samples)[1]} == {"chair", "cabinet"}


def test_tv_and_cabinet_in_distinct_views_are_compatible():
    samples = {
        0: view(0, ("cabinet", 0.9, -18, 18, 360, 560)),
        1: view(22.5, ("tv", 0.8, -15, 15, 154, 345)),
    }
    _, items, review = capture(samples)
    assert {v["type"] for v in items} == {"tv", "cabinet"}
    assert indicators(items, review)["overlapping_pairs"] == 1


@pytest.mark.parametrize(
    "count,classroom,guided", [(8, False, True), (16, True, True), (16, False, False)]
)
def test_legacy_profiles_preserve_furniture(count, classroom, guided):
    samples = {0: passage(), 4: storage(90, "cabinet", 0.91)}
    _, items, review = capture(samples, count, classroom, guided)
    assert {item["type"] for item in items} == {"chair", "cabinet"}
    assert (items, review) == capture(samples, count, classroom, False)[1:]
