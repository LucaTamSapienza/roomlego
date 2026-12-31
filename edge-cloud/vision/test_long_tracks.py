from dataclasses import replace
from math import radians

import numpy as np
import pytest

from geometry import Detection, VisualHint, _intersection_area, _views
from long_tracks import _corner, associate, shared_features
from test_calibration import frame


def view(i, label="sofa", point=None, wall=0):
    det = Detection(label, 0.9, (100, 240, 900, 740), hint=VisualHint(point=point))
    v = next(iter(_views([(frame(0, i), (1000, 1000, 3), [det])], 60, 9, 7)))
    return replace(v, wall=wall, distance=None)


def crops(label="sofa"):
    # A 76 degree angular extent across the last-first boundary.
    for i, angle, x0, x1, start, end in [
        (15, -20, 0.27, 1, -38, 10),
        (0, 0, 0, 1, -30, 30),
        (1, 20, 0, 0.72, -10, 38),
    ]:
        v = view(i, label)
        yield replace(
            v,
            azimuth=radians((start + end) / 2),
            sides=[radians((start - end) / 2), radians((end - start) / 2)],
            levels=[-0.5, 0.1],
            evidence=(replace(v.evidence[0], box=(x0, 0.24, x1, 0.74)),),
        )


def test_wrapped_outline_needs_both_ends_and_continuous_unique_views():
    a, b, c = crops()
    (joined,) = associate([b, c, a], 16, 9, 7)
    assert joined.placement == "shared_outline"
    assert [e.frame for e in joined.evidence] == [15, 0, 1]
    assert joined.sides == pytest.approx([radians(-38), radians(38)])
    for rows in (
        [a, b],
        [a, c],
        [a, b, b, c],
        [a, replace(b, levels=[0.2, 0.7]), c],
        list(crops("desk")),
    ):
        assert associate(rows, 16, 9, 7) == rows


@pytest.mark.parametrize("wall", range(4))
def test_corner_tracks_lie_inside_the_room_and_touch_without_intersection(wall):
    length, _across = (9, 7) if wall % 2 == 0 else (7, 9)

    def world(u, v):
        return ((u, v), (9 - v, u), (9 - u, 7 - v), (v, 7 - u))[wall]

    first = [
        view(i, point=world(length - x, 0.6), wall=wall)
        for i, x in enumerate((2.6, 1.9, 1.2))
    ]
    last = [
        view(i + 3, point=world(length - 0.7, y), wall=(wall + 1) % 4)
        for i, y in enumerate((1.1, 1.6, 2.1))
    ]
    a, b = _corner(first + last, 9, 7)
    assert _intersection_area(a.footprint, b.footprint) == pytest.approx(0)
    axis = 1 - wall % 2
    assert abs(a.footprint[axis] - b.footprint[axis]) == pytest.approx(
        (a.footprint[axis + 2] + b.footprint[axis + 2]) / 2
    )
    for section in (a, b):
        x, y, w, d = section.footprint
        assert w / 2 <= x <= 9 - w / 2 and d / 2 <= y <= 7 - d / 2
        assert section.placement == "corner_section"
        assert len(section.evidence) == 3
    assert _corner(first + last[:2], 9, 7) is None
    assert _corner(first + [view(3, wall=(wall + 1) % 4)] + last[1:], 9, 7) is None
    assert _corner(first + last[::-1], 9, 7) is None


def test_local_features_require_mutual_unambiguous_spread_and_exclude_rows():
    points = np.array([[0.15, 0.3], [0.3, 0.52], [0.55, 0.59], [0.8, 0.66]])
    seam = {15: (-10, points, points)}
    a, b = view(15, "floor_lamp"), view(0, "floor_lamp")
    a = replace(a, azimuth=radians(-10))
    (joined,) = shared_features([b, a], 16, seam)
    assert [e.frame for e in joined.evidence] == [15, 0]
    for rows in (
        [a, b, b],
        [a, replace(b, wall=1)],
        [view(15, "chair"), view(0, "chair")],
        [view(15, "student_desk"), view(0, "student_desk")],
    ):
        assert shared_features(rows, 16, seam) == rows
    for wrong in (
        {},
        {15: (-10, points, points * 0 + 0.45)},
        {15: (-10, points, points + 1)},
        {15: (80, points, points)},
    ):
        assert shared_features([a, b], 16, wrong) == [a, b]


def test_corrected_headings_do_not_count_the_same_shift_twice(monkeypatch):
    import sweep
    from app import decode
    from test_sweep import data

    meta, files = data()
    pairs = [(3, None, None)] * 16
    monkeypatch.setattr(sweep, "inspect_sweep", lambda *args: (pairs, np.arange(16)))
    seams = {}
    _, source = sweep.guided(meta, files, decode, None, seams=seams)
    assert source == "sift"
    assert seams[1][0] == pytest.approx(2)
    assert seams[15][0] % 360 == pytest.approx(18)
