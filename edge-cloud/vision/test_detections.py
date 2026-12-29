from types import SimpleNamespace

import numpy as np
import pytest

from detections import reconcile
from geometry import SIZES, Detection, _weak_conflict
from models import Yolo
from vocabulary import CLASSES, STRUCTURE


def box(label, score=0.8, x=10, y=10, size=20):
    return Detection(label, score, (x, y, x + size, y + size))


def test_vocabulary_matches_editable_plans():
    assert len(CLASSES) == len(set(CLASSES)) == 43
    assert set(CLASSES) == set(SIZES) | {"window", "door", "person"}


def test_competing_labels_are_order_independent():
    desk, chair = box("desk"), box("chair", 0.83)
    candidates = [
        desk,
        chair,
        box("cabinet", 0.4),
        box("student_desk", 0.6),
        box("office_chair", 0.55),
    ]
    assert reconcile(candidates) == reconcile(candidates[::-1]) == [chair, desk]


def test_nested_objects_and_neighboring_seats():
    objects = [
        box("desk", 0.9, size=120),
        box("monitor", 0.8),
        box("chair", 0.7, x=40),
        box("lecture_seat", 0.65, x=55),
        box("blackboard", 0.6, x=190),
    ]
    assert reconcile(objects) == objects


def test_screens_of_different_sizes():
    screens = [box("tv", 0.9, size=200)] + [box("tv", x=i * 30) for i in range(3)]
    assert reconcile(screens) == screens
    result = reconcile(screens + [box("monitor", x=100)])
    assert [d.label for d in result].count("monitor") == 4
    assert result[0] == screens[0]


def test_roles_need_context():
    objects = [box("teacher_desk"), box("lecture_seat", x=70)]
    assert {d.label for d in reconcile(objects)} == {"desk", "chair"}
    assert {d.label for d in reconcile(objects + [box("lectern", x=155)])} == {
        "lectern",
        "teacher_desk",
        "lecture_seat",
    }


def test_weak_conflict_protects_supported_views_and_rows():
    weak = {"type": "cabinet", "confidence": 0.27}
    strong = {"type": "table", "confidence": 0.85}
    blind = SimpleNamespace(frame=1, distance=None)
    assert _weak_conflict(weak, strong, [blind])
    assert not _weak_conflict(
        weak, strong, [blind, SimpleNamespace(frame=2, distance=None)]
    )
    assert not _weak_conflict(weak, strong, [SimpleNamespace(frame=1, distance=1.6)])
    for name in ("chair", "lecture_seat", "monitor", "whiteboard", "student_desk"):
        assert not _weak_conflict(dict(weak, type=name), strong, [blind])


class StubWorld:
    def __init__(self):
        self.model = SimpleNamespace(model=[SimpleNamespace(nc=0)])
        self.predictor = None

    def predict(self, image, **kwargs):
        self.predictor = object()
        assert self.model.model[-1].nc == len(self.model.names)
        if self.model.names == list(CLASSES):
            index = CLASSES.index("window")
            coords = [65, 12, 95, 55]
        else:
            assert self.model.txt_feats == "structure"
            index = STRUCTURE.index("window")
            coords = [5, 12, 35, 55]
        return [
            SimpleNamespace(
                boxes=SimpleNamespace(
                    xyxy=np.array([coords]),
                    conf=np.array([0.75]),
                    cls=np.array([index]),
                )
            )
        ]


@pytest.mark.parametrize("fail", [False, True])
def test_dual_pass_restores_coordinates_and_state(fail):
    detector = Yolo.__new__(Yolo)
    detector.world = StubWorld()
    detector.catalog = "main"
    detector.openings = "invalid" if fail else "structure"
    detector._use(CLASSES, detector.catalog)
    image = np.zeros((80, 100, 3), dtype=np.uint8)
    if fail:
        with pytest.raises(AssertionError):
            detector(image)
    else:
        expected = [Detection("window", 0.75, (65, 12, 95, 55))]
        assert detector(image) == detector(image) == expected
    assert detector.world.predictor is None
    assert detector.world.model.names == list(CLASSES)
    assert detector.world.model.txt_feats == "main"
