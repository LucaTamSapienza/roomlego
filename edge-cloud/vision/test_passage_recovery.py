"""Synthetic camera rays and detector outputs. No checkpoints or captures."""

from dataclasses import replace
from types import SimpleNamespace
from unittest.mock import Mock

import numpy as np
import pytest

import passage_recovery as recovery
import quality
from geometry import Detection, fuse
from positioning import Lens
from test_geometry import view


def metadata(count=16, classroom=False):
    return SimpleNamespace(
        frames=range(count),
        declared_dimensions_m=SimpleNamespace(width=5, depth=4),
        capture_fov_deg=80,
        calibration=SimpleNamespace(classroom=True) if classroom else None,
    )


def sample(
    yaw=0, *, occluded=False, flat=False, confuser=None, enabled=True, meta=None
):
    meta = meta or metadata()
    frame, shape, (proposal,) = view(yaw, ("open doorway", 0.32, -14, 14, 200, 640))
    x, y, r, b = proposal.box
    proposal = replace(proposal, box=(max(0, x), y, min(640, r), b))
    u, v = np.meshgrid(np.arange(640), np.arange(640))
    rays = quality._rays(u, v, frame, shape, 80)
    lens = Lens(2.5, 2, 1.45)
    depth = quality._limit(lens, rays, 5, 4)
    if not flat:
        inside = quality._inside(u, v, proposal.box)
        # A distant wall behind the opening, with the floor still visible.
        depth[inside] = quality._limit(Lens(2.5, 6, 1.45), rays, 5, 8)[inside]
    detections = []
    if occluded:
        person = Detection("person", 0.9, (x, 440, r, 640))
        detections.append(person)
        depth[quality._inside(u, v, person.box)] = 1.1
        proposal = replace(proposal, box=(x, y, r, 470))
    detector = Mock(return_value=detections)
    detector.aperture_pass.side_effect = [
        [replace(proposal, label=confuser)] if confuser else [],
        [proposal],
    ]
    model = SimpleNamespace(
        detector=detector,
        aperture_tensor=object(),
        passage_tensor=object() if enabled else None,
        depth=Mock(),
    )
    model.depth.unmasked.return_value = depth / 0.8
    image = np.zeros((*shape, 3), dtype=np.uint8)
    result = quality.Assisted.analyze(model, image, frame, meta)
    return frame, shape, result


def openings(*samples, guided=True):
    observations = list(samples) + [view(180)] * (16 - len(samples))
    return fuse(metadata(), observations, guided_openings=guided)[1]


@pytest.mark.parametrize("angles", [(0, 22.5), (-31, 31), (337.5, 0)])
def test_multiple_views_recover_one_unconfirmed_door(angles):
    first, second = map(sample, angles)
    assert openings(first) == []
    assert openings(first, second) == openings(second, first)
    (door,) = openings(first, second)
    assert door["type"] == "door" and door["wall_id"] == "W1"
    assert door["profile"] == "passage"
    assert door["offset_m"] == pytest.approx(2.5, abs=0.001)
    assert door["width_m"] == pytest.approx(1, abs=0.01)
    assert door["needs_review"] and not door["confirmed"]


def test_foreground_at_threshold_and_cropped_view():
    first = sample(occluded=True)
    assert openings(first, sample(31))[0]["type"] == "door"
    assert openings(sample(31), sample(32)) == []


@pytest.mark.parametrize(
    "label", ["mirror", "painting", "picture frame", "bookshelf", "closed door", "wall"]
)
def test_confuser_veto_even_with_apparent_depth(label):
    assert all(d.passage_edges is None for d in sample(confuser=label)[2])


def test_depth_and_profile_gates():
    assert sample(flat=True)[2] == []
    assert sample(enabled=False)[2] == []
    assert sample(meta=metadata(8))[2] == []
    assert sample(meta=metadata(classroom=True))[2] == []
    assert openings(sample(), sample(22.5), guided=False) == []


def test_same_frame_or_conflicting_jambs_do_not_corroborate():
    frame, shape, (candidate,) = sample()
    assert openings((frame, shape, [candidate, candidate])) == []
    shifted = replace(candidate, box=(220, 200, 480, 640))
    assert openings((frame, shape, [candidate]), (frame, shape, [shifted])) == []


def test_ambiguous_chain_and_missing_depth_abstain():
    frame, shape, (candidate,) = sample()
    x, y, r, b = candidate.box
    chain = [
        (frame, shape, [replace(candidate, box=(x + dx, y, r + dx, b))])
        for dx in (0, 25, 50)
    ]
    assert openings(*chain) == []
    assert openings(*reversed(chain)) == []
    assert (
        recovery.validate([candidate], [], np.full(shape, np.nan), frame, metadata())
        == []
    )


def test_existing_opening_wins_and_neighbour_survives():
    original = view(0, ("door", 0.8, -14, 14, 200, 615))
    assert openings(original, sample(), sample(22.5)) == openings(original)
    neighbor = view(0, ("window", 0.8, 20, 33, 100, 370))
    assert len(openings(neighbor, sample(), sample(22.5))) == 2


def test_small_background_window_is_compatible_but_large_window_is_not():
    box = Detection(recovery.OPEN[0], 0.3, (200, 100, 430, 580))
    window = Detection("window", 0.8, (250, 120, 380, 240))
    assert recovery.select([box], [], [window], (640, 640)) == [box]
    assert recovery.select([box], [], [replace(window, box=box.box)], (640, 640)) == []
