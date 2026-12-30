from types import SimpleNamespace

import numpy as np
import pytest

from depth_hints import depth_hints
from geometry import Detection, fuse
from test_geometry import split_face

META = SimpleNamespace(
    capture_fov_deg=60, declared_dimensions_m=SimpleNamespace(width=10, depth=10)
)


def hints(scene, z):
    frame, shape, dets = scene
    return frame, shape, depth_hints(frame, shape, dets, z, 60, 10, 10)


def test_close_chair_recovers_only_with_consistent_depth():
    scene = split_face("chair", 0, 1.55, 0.28, 0.5)
    z = np.full(scene[1], 1.55)
    (original,) = fuse(META, [scene])[2]
    assert original["y_m"] == 0.25
    enriched = hints(scene, z)
    (item,) = fuse(META, [enriched])[2]
    assert item["x_m"] == pytest.approx(5.28, abs=0.02)
    assert item["y_m"] == pytest.approx(5 - 1.55 - 0.25, abs=0.02)
    assert item["needs_review"] and "normal_hint" not in item
    assert scene[2][0].normal_hint is None


@pytest.mark.parametrize("bad", [0.0, -1.0, 0.3, 3, 30, float("nan"), float("inf")])
def test_bad_depth_leaves_wall_fallback_unchanged(bad):
    scene = split_face("chair", 0, 1.55, 0.28, 0.5)
    hinted = hints(scene, np.full(scene[1], bad))
    assert hinted == scene


def test_rejects_occlusion_discontinuity_and_ambiguous_shape():
    scene = split_face("chair", 0, 1.55, 0, 0.5)
    z = np.full(scene[1], 1.55)
    z[:, 450:] = 2.8
    assert hints(scene, z) == scene
    z[:] = 1.55
    assert hints(scene, z[::2]) == scene
    scene[2].append(Detection("person", 0.9, (250, 650, 650, 1200)))
    assert hints(scene, z) == scene


@pytest.mark.parametrize("label", ["whiteboard", "monitor", "tv", "window", "person"])
def test_wall_and_tabletop_items_are_never_moved(label):
    frame, shape, boxes = split_face("chair", 0, 1.55, 0, 0.5)
    scene = frame, shape, [Detection(label, 0.8, boxes[0].box)]
    assert hints(scene, np.full(shape, 1.55)) == scene


def test_never_overrides_an_observed_base():
    scene = split_face("desk", 0, 3.0, 0.4, 1.4)
    assert hints(scene, np.full(scene[1], 1.8)) == scene
