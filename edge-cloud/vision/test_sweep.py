"""Drift, repeated textures, missing seams, camera sanity and identity of retries."""

from unittest.mock import Mock

import numpy as np
import pytest

import heading
import sweep
from app import Metadata, process
from test_app import burst


def data():
    manifest, parts = burst(16)
    return Metadata.model_validate(manifest), {p[0]: p[1] for _, p in parts}


def test_drift_closes_at_the_first_image():
    frames = data()[0].frames
    pairs = [(-0.6, None, None)] * 15 + [(9, None, None)]
    delta = sweep.corrections([p[0] for p in pairs])
    assert delta == pytest.approx(-np.arange(16) * 0.6)
    expensive = Mock()
    poses, mode = sweep.refine(frames, pairs, delta, expensive)
    assert mode == "sift"
    assert poses[-1].azimuth_deg == pytest.approx(328.5)
    assert frames[-1].azimuth_deg == 337.5
    expensive.assert_not_called()


@pytest.mark.parametrize(
    "steps", [[0.5] * 16, [0] * 16, [None] * 16, [1.1] * 15 + [-16.5]]
)
def test_broken_loop_abstains(steps):
    assert sweep.corrections(steps) is None


def test_empty_texture_and_false_camera_fix():
    blank = sweep.extract(np.zeros((400, 300, 3), np.uint8))
    assert sweep._matches(blank, blank) == []
    frames = data()[0].frames
    pairs = [(0, None, None)] * 15 + [None]
    expensive = Mock()
    assert sweep.refine(frames, pairs, None, expensive) == (frames, "imu")
    expensive.assert_not_called()
    pairs = [(-0.6, None, None)] * 15 + [(9, None, None)]
    pairs[3] = None
    proposal = [
        f.model_copy(update={"azimuth_deg": f.azimuth_deg - 0.5 * i})
        for i, f in enumerate(frames)
    ]
    assert sweep.refine(frames, pairs, None, lambda: proposal) == (proposal, "omega")
    pairs[-1] = (-9, None, None)
    assert sweep.refine(frames, pairs, None, lambda: proposal) == (frames, "imu")
    assert sweep.refine(frames, pairs, None, lambda: None) == (frames, "imu")


def test_gravity_and_focal_checks():
    frames = data()[0].frames
    ex = []
    for i, f in enumerate(frames):
        angle = np.deg2rad(f.azimuth_deg - i * 0.5)
        c, s = np.cos(angle), np.sin(angle)
        ex.append([[c, 0, -s, 0], [0, 1, 0, 0], [s, 0, c, 0]])
    ex = np.array(ex)
    k = np.stack([np.diag([np.sqrt(3) * 100, np.sqrt(3) * 100, 1])] * 16)
    result = heading.corrected(frames, ex, k, 200, 60)
    assert result[-1].azimuth_deg == pytest.approx(337.5 - 0.75 * 7.5)
    assert heading.corrected(frames, ex, k, 200, 40) is frames
    ex[3, 1, 1] = -1
    assert heading.corrected(frames, ex, k, 200, 60) is frames


def test_guided_correction_is_transient_and_ordinary_photos_bypass_it(monkeypatch):
    meta, files = data()
    predict = Mock()
    predict.analyze.return_value = []
    original = meta.model_dump_json()
    frames = [
        f.model_copy(update={"azimuth_deg": f.azimuth_deg * 0.99}) for f in meta.frames
    ]
    apply = Mock(return_value=(frames, "sift"))
    monkeypatch.setattr(sweep, "guided", apply)
    _, digest = process(meta, files.copy(), 1, "u", "edge", predict)
    assert meta.model_dump_json() == original
    assert predict.analyze.call_args.args[1] == frames[-1]
    apply.side_effect = ValueError()
    assert digest == process(meta, files, 1, "u", "edge", predict)[1]
    assert predict.analyze.call_args.args[1] == meta.frames[-1]
    meta, files = data()
    meta.frames = meta.frames[:8]
    process(meta, files, 1, "u", "edge", predict)
    assert apply.call_count == 2


def test_moving_lens_removes_shared_bias_and_never_chases_wall_distance():
    motion = [2 + (-1) ** i * 0.35 for i in range(16)]
    assert sweep.corrections(motion) is None
    motion = [v + (-0.6 if i < 15 else 9) for i, v in enumerate(motion)]
    assert sweep.corrections(motion) == pytest.approx(np.linspace(0, -8.65, 16))
    assert sweep.corrections([2] * 14 + [7, -3]) is None
    frames = data()[0].frames
    pairs = [(3.5, None, None)] * 15 + [(4, None, None)]
    pairs[3] = None
    expensive = Mock()
    assert sweep.refine(frames, pairs, None, expensive) == (frames, "imu")
    expensive.assert_not_called()


@pytest.mark.parametrize(
    "pressure,allowed", [("34%", True), ("18%", False), ("unknown", False)]
)
def test_memory_pressure(monkeypatch, pressure, allowed):
    monkeypatch.setattr("subprocess.check_output", lambda *a, **k: pressure)
    assert heading.has_headroom() == allowed
