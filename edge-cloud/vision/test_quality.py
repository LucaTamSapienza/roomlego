"""Synthetic tests for the optional quality profile. No personal captures or weights."""

from dataclasses import replace
from types import SimpleNamespace
from unittest.mock import Mock

import numpy as np
import pytest
from fastapi.testclient import TestClient

import geometry as g
import quality as q
from app import Metadata, app
from geometry import Detection, VisualHint
from positioning import Lens
from test_app import HEADERS, burst, demo, submit  # noqa: F401


def sample():
    return Metadata.model_validate(burst()[0])


def test_depth_accepts_only_consistent_visible_surfaces():
    frame = sample().frames[0]
    lens = Lens(2, 2, 1.45)
    u, v = np.meshgrid(np.arange(160), np.arange(240))
    rays = q._rays(u, v, frame, (240, 160), 60)
    z = q._limit(lens, rays, 4, 4) / 0.75
    det = Detection("wardrobe", 0.82, (55, 80, 105, 240))
    z[80:, 55:105] = 1.2 / 0.75
    scale = q._scale(z, [det], lens, frame, 60, 4, 4)
    assert scale == pytest.approx(0.75, abs=0.01)

    def surface(obj=det, others=()):
        return q._surface(z, obj, [obj, *others], lens, frame, 60, 4, 4, scale)

    point, far = surface()
    assert point == pytest.approx((2, 0.8), abs=0.015) and not far
    assert surface(replace(det, label="tv")) == (None, False)
    assert surface(others=[replace(det, label="person")]) == (None, False)
    z[80:, 55:80] = 0.45
    assert surface() == (None, False)
    z[80:, 55:105] = 6
    assert surface() == (None, True)
    z[:] = np.nan
    assert q._scale(z, [], lens, frame, 60, 4, 4) is None
    assert q._wall_ratio(z, det, lens, frame, 60, 4, 4) is None


def test_nested_crops_keep_rows_different_classes_and_neighbors():
    a = Detection("wardrobe", 0.8, (2, 20, 86, 120))
    b = replace(a, confidence=0.5, box=(4, 20, 80, 95))
    c = replace(b, box=(80, 25, 130, 130))
    d = replace(b, label="bookshelf")
    assert q._nested([b, c, d, a]) == [c, d, a]
    seats = [replace(v, label="lecture_seat") for v in (a, b)]
    assert q._nested(seats) == seats


def pair():
    m = sample()
    hint = VisualHint(vote="cabinet", margin=0.05, vector=(0.0, 1.0))
    a = Detection("dresser", 0.8, (200, 300, 640, 640), hint=hint)
    b = Detection("wardrobe", 0.7, (0, 300, 420, 640), hint=hint)
    return [(m.frames[0], (640, 640), [a]), (m.frames[1], (640, 640), [b])]


def test_complementary_crops_require_multiple_independent_cues():
    obs = pair()
    review = {}
    _, _, items = g.fuse(sample(), obs, review=review)
    assert [i["type"] for i in items] == ["cabinet"]
    assert review["F1"]["frame"] == 0 and review["F1"]["alternative"] == "dresser"
    assert review["F1"]["placement"] == "shared_outline"
    _, _, single = g.fuse(sample(), obs[:1])
    assert [i["type"] for i in single] == ["dresser"]
    b = obs[1][2][0]
    for hint in (
        None,
        replace(b.hint, vector=(1.0, 0.0)),
        replace(b.hint, vote="table"),
    ):
        obs[1][2][0] = replace(b, hint=hint)
        assert all(i["type"] != "cabinet" for i in g.fuse(sample(), obs)[2])
    obs[1][2][:] = [b, b]
    assert all(i["type"] != "cabinet" for i in g.fuse(sample(), obs)[2])


def test_background_warning_requires_several_reference_views_and_floor_outliers():
    views = list(g._views(pair(), 60, 4, 3))

    def make(frame, label, scale, ratio=None):
        v = views[0]
        ev = replace(
            v.evidence[0],
            frame=frame,
            label=label,
            hint=VisualHint(scale=scale, wall_ratio=ratio),
        )
        return replace(
            v, frame=frame, label=label, placement="outside_room", evidence=(ev,)
        )

    good = [make(i, "desk", 0.8) for i in range(3)]
    distant = [make(4, label, None, 3) for label in ("desk", "chair", "monitor")]
    near = make(4, "plant", None, 1)

    def flagged(views):
        return [v.label for v in g._background(views) if v.evidence[0].hint.background]

    assert flagged(good + distant + [near]) == ["desk", "chair", "monitor"]
    assert not flagged(good[:2] + distant)
    assert not flagged(good + distant[:1] + [near])
    assert not flagged(good + [distant[0]] * 3)


def test_depth_cannot_replace_known_position_or_cross_boundary():
    v = next(iter(g._views(pair(), 60, 4, 3)))

    def move(pt, **kwargs):
        ev = replace(v.evidence[0], hint=VisualHint(point=pt))
        return g._surface_position(replace(v, evidence=(ev,), **kwargs), 4, 3)

    assert move((2, 0.9)).placement == "depth"
    assert move((-1, 0.9)).placement != "depth"
    assert move((2, 2.1)).placement != "depth"
    assert move((2, 0.9), distance=1, placement="floor").placement == "floor"
    assert move((2, 0.9), placement="outside_room").placement == "outside_room"


def test_classroom_keeps_the_calibrated_detector():
    det = [Detection("chair", 0.8, (2, 2, 70, 100))]
    detector = SimpleNamespace(detector=lambda frame: det)
    meta = SimpleNamespace(calibration=SimpleNamespace(classroom=True))
    assert q.Assisted.analyze(detector, None, None, meta) == det


@pytest.mark.usefixtures("demo")
def test_evidence_stays_on_direct_response_and_benchmark_keeps_baseline(monkeypatch):
    monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    with TestClient(app) as client:
        enhanced = Mock()
        enhanced.analyze.return_value = [Detection("chair", 0.9, (80, 120, 350, 630))]
        app.state.assisted = enhanced
        app.state.outbox.submit = Mock(side_effect=lambda room, digest: room)
        reply = submit(client, *burst()).json()
        assert reply["review"]["F1"]["frame"] in range(8)
        assert "review" not in app.state.outbox.submit.call_args.args[0]
        assert enhanced.analyze.call_count == 8
        app.state.outbox.submit = Mock(return_value={"furniture": []})
        assert "review" not in submit(client, *burst()).json()
        enhanced.reset_mock()
        res = submit(client, *burst(), {**HEADERS, "X-RoomLego-Benchmark": "1"})
        assert res.status_code == 200 and "review" not in res.json()
        enhanced.analyze.assert_not_called()


def test_overlap_count_uses_world_axes_and_smaller_area():
    from compare_quality import indicators

    a = {"x_m": 1.0, "y_m": 1.0, "w_m": 2.0, "d_m": 0.4, "wall_id": "W2"}
    b = {"x_m": 1.0, "y_m": 2.0, "w_m": 0.4, "d_m": 0.4, "wall_id": "W1"}
    review = {"a": {"placement": "depth"}, "b": {"placement": "background"}}
    assert indicators([a, b], review) == {
        "items": 2,
        "overlapping_pairs": 1,
        "depth_positions": 1,
        "possible_background": 1,
    }
    assert indicators([{**a, "wall_id": "W3"}, b], review)["overlapping_pairs"] == 0
