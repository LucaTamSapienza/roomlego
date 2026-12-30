"""Two neighbouring desks projected independently of the inverse solver."""

from math import cos, radians, sin

import pytest

from geometry import Detection, _views, fuse
from solids import associate
from test_calibration import frame, meta


def desks():
    observations = []
    for i in range(16):
        angle = i * 22.5
        c, s = cos(radians(angle)), sin(radians(angle))
        detections = []
        for x in (-0.6, 0.6):
            pixels = []
            for east in (x - 0.45, x + 0.45):
                for north in (2.5, 3):
                    z = east * s + north * c
                    if z < 0.05:
                        continue
                    for drop in (1.45, 0.7):
                        pixels.append(
                            (
                                400 + 400 * (east * c - north * s) / z,
                                500 + 400 * drop / z,
                            )
                        )
            if not pixels:
                continue
            u, v = zip(*pixels)
            box = (max(0, min(u)), max(0, min(v)), min(800, max(u)), min(1000, max(v)))
            if box[2] - box[0] > 25 and box[3] - box[1] > 25:
                detections.append(Detection("student_desk", 0.85, box))
        observations.append((frame(angle, i), (1000, 800), detections))
    return observations


def test_two_desks_stay_distinct_across_zero_and_keep_ground_centers():
    obs = desks()
    views = associate(list(_views(obs, 90, 10, 8)), obs, 90, 10, 8)
    assert len(views) == 2
    for v in views:
        assert v.solid_fit
        assert len({e.frame for e in v.evidence}) == len(v.evidence) == 4
        assert v.footprint[1:] == pytest.approx((1.25, 0.9, 0.5))
    review = {}
    result = fuse(meta(None), obs, review=review)[2]
    assert len(result) == len(review) == 2
    assert sorted(d["x_m"] for d in result) == pytest.approx([4.4, 5.6])
    assert sorted(d["y_m"] for d in result) == pytest.approx([1.25, 1.25])


def test_missing_or_ambiguous_neighbour_cannot_support_a_fit():
    obs = desks()
    single = [
        (pose, shape, boxes if pose.index == 0 else []) for pose, shape, boxes in obs
    ]
    views = list(_views(single, 90, 10, 8))
    assert associate(views, single, 90, 10, 8) == views
    doubled = [(pose, shape, boxes * 2) for pose, shape, boxes in obs]
    views = list(_views(doubled, 90, 10, 8))
    assert associate(views, doubled, 90, 10, 8) == views


def test_photo_path_keeps_the_legacy_estimate(monkeypatch):
    def unused(*args):
        pytest.fail("unexpected video association")

    monkeypatch.setattr("solids.associate", unused)
    assert fuse(meta(None), desks()[::2])[2]


def test_review_offers_only_unverified_singleton_crops_on_guided_capture():
    partial = [Detection("chair", 0.7, (0, 510, 160, 880))]
    obs = [
        (frame(i * 22.5, i), (1000, 800), partial if i == 0 else []) for i in range(16)
    ]
    review = {}
    assert fuse(meta(None), obs, review=review) == fuse(meta(None), obs)
    assert review["F1"]["placement"] == "isolated_crop"
    assert fuse(meta(None), obs[::2], review=review)[2]
    assert review["F1"]["placement"] == "side_cut"
