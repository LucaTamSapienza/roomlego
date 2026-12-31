from math import radians, tan
from types import SimpleNamespace
from unittest.mock import Mock

import pytest

from apertures import refine
from geometry import Detection, fuse
from models import Yolo
from test_geometry import view


def sweep(*samples):
    data = list(samples) + [view(180)] * (16 - len(samples))
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=5.34289, depth=4),
        capture_fov_deg=80,
    )
    return fuse(meta, data, guided_openings=True)[1]


def test_visual_confuser_does_not_remove_a_neighbour():
    painting = Detection("picture frame", 0.8, (200, 60, 520, 260))
    false = Detection("window", 0.5, (195, 60, 525, 260))
    real = Detection("window", 0.5, (550, 50, 720, 260))
    assert refine([false, real], [painting], (640, 800)) == [real]


def test_window_seen_through_passage_and_sliver_at_top():
    far = Detection("window", 0.73, (250, 90, 390, 185))
    sliver = Detection("window", 0.36, (40, 0, 180, 60))
    door = Detection("open doorway", 0.39, (200, 15, 450, 480))
    got = refine([far, sliver], [door], (640, 800))
    assert [o.label for o in got] == ["door"]


def test_virtual_plane_and_corner_bounds():
    result = sweep(view(30, ("door", 0.9, 27, 65, 20, 600)))
    assert len(result) == 1
    o = result[0]
    length = 5.34289 if o["wall_id"] == "W1" else 4
    assert o["width_m"] / 2 <= min(o["offset_m"], length - o["offset_m"]) + 1e-8


def test_two_partial_views_across_origin_recover_full_opening():
    parts = sweep(
        view(330, ("window", 0.65, 342, 370, 120, 400)),
        view(30, ("window", 0.72, -10, 18, 120, 400)),
    )
    assert len(parts) == 1 and parts[0]["wall_id"] == "W1"
    assert parts[0]["width_m"] == pytest.approx(4 * tan(radians(18)), abs=0.0002)
    assert parts[0]["needs_review"] and not parts[0]["confirmed"]


def test_separate_jambs_visible_together_cannot_be_joined():
    result = sweep(
        view(0, ("door", 0.7, -30, -12, 75, 550), ("door", 0.72, -10, 9, 80, 540)),
        view(8, ("door", 0.65, -9, 10, 75, 535)),
    )
    assert len(result) == 2
    assert result[0]["offset_m"] < result[1]["offset_m"]


def test_featureless_wall_and_weak_single_window():
    assert sweep() == []
    assert sweep(view(0, ("window", 0.18, -10, 15, 200, 350))) == []


def test_restores_original_vocabulary_after_prediction_error():
    detector = Mock()
    detector._predict.side_effect = RuntimeError()
    with pytest.raises(RuntimeError):
        Yolo.aperture_pass(detector, object(), object(), ("door",))
    assert detector._use.call_args.args[1] is detector.catalog
    assert detector.world.predictor is None


@pytest.mark.parametrize("classroom", [True, False])
def test_guided_empty_room_still_searches_for_openings(classroom):
    from quality import Assisted

    detector = Mock(return_value=[])
    detector.aperture_pass.return_value = [
        Detection("open doorway", 0.6, (200, 125, 450, 600))
    ]
    model = SimpleNamespace(detector=detector, aperture_tensor=object())
    image = SimpleNamespace(shape=(640, 800, 3))
    meta = SimpleNamespace(
        calibration=SimpleNamespace(classroom=True) if classroom else None,
        frames=range(16),
    )
    result = Assisted.analyze(model, image, None, meta)
    assert [o.label for o in result] == ["door"]
    detector.aperture_pass.assert_called_once()
    meta.frames = range(8)
    assert Assisted.analyze(model, image, None, meta) == []
    detector.aperture_pass.assert_called_once()


def test_repeated_crop_at_top_still_requires_review():
    def pair(y):
        return sweep(
            view(0, ("door", 0.8, -8, 10, y, 560)),
            view(4, ("door", 0.8, -8, 10, y, 560)),
        )

    complete = pair(75)
    clipped = pair(0)
    assert len(complete) == len(clipped) == 1
    assert not complete[0]["needs_review"]
    assert clipped[0]["needs_review"]
