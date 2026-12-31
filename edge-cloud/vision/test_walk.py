"""Contract, projection and end-to-end proposal tests for translated cameras."""

from itertools import product

import numpy as np
import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app import Metadata, app
from geometry import Detection
from quality import _rays
from sync import Cloud
from test_app import burst, demo, submit  # noqa: F401
from walk import Camera, reconstruct


def manifest(n=10):
    data, files = burst(n)
    data["mode"] = "walk"
    for i, frame in enumerate(data["frames"]):
        frame.update(
            azimuth_deg=0.0,
            pitch_deg=-10.0,
            roll_deg=0.0,
            camera={
                "x_m": 1.72 + 0.56 * i / (n - 1),
                "y_m": 2.8,
                "height_m": 1.45,
                "fx": 0.72,
                "fy": 0.70,
                "cx": 0.51,
                "cy": 0.49,
            },
        )
    return data, files


@pytest.mark.parametrize(
    "bad",
    [
        "assisted",
        "missing",
        "outside",
        "invalid",
        "stationary",
        "two-systems",
        "height",
        "infinite",
    ],
)
def test_contract(bad):
    data, _ = manifest(8)
    if bad == "missing":
        del data["frames"][0]["camera"]
    if bad == "assisted":
        data["mode"] = "assisted"
    if bad == "outside":
        data["frames"][0]["camera"]["y_m"] = 3.1
    if bad == "height":
        data["frames"][0]["camera"]["height_m"] = 0.0
    if bad == "invalid":
        data["frames"][0]["camera"]["fx"] = 0.0
    if bad == "infinite":
        data["frames"][0]["camera"]["cy"] = float("nan")
    if bad == "stationary":
        for f in data["frames"]:
            f["camera"]["x_m"] = 1.0
    if bad == "two-systems":
        data["calibration"] = {"camera_height_m": 1.4, "x_m": 2.0, "y_m": 1.5}
    with pytest.raises(ValidationError):
        Metadata.model_validate(data)


def test_roll_and_offset_intrinsics_agree_with_depth():
    data, _ = manifest()
    data["frames"][0].update(azimuth_deg=323.0, pitch_deg=-15.0, roll_deg=-8.0)
    frame = Metadata.model_validate(data).frames[0]
    c = Camera.from_frame(frame)
    for u, v in [(0.0, 1.0), (0.2, 0.8), (0.51, 0.49)]:
        ray = c.ray(u, v)
        np.testing.assert_allclose(ray, _rays(u * 720, v * 960, frame, (960, 720), 60))
        assert ray @ c.front == pytest.approx(1.0)


def project(camera, x, y, width, depth, height):
    points = np.array(
        list(
            product(
                [x - width / 2, x + width / 2],
                [y - depth / 2, y + depth / 2],
                [0.0, height],
            )
        )
    )
    local = points - camera.origin
    z = local @ camera.front
    k = camera.intrinsics
    u = k.cx + k.fx * (local @ camera.right) / z
    v = k.cy - k.fy * (local @ camera.up) / z
    return tuple(np.clip([u.min(), v.min(), u.max(), v.max()], 0, 1) * 640)


def test_two_nearby_chairs_remain_distinct_and_have_local_evidence():
    meta = Metadata.model_validate(manifest()[0])
    frames = []
    for f in meta.frames:
        camera = Camera.from_frame(f)
        boxes = [
            Detection("chair", 0.8, project(camera, x, 1.0, 0.47, 0.5, 0.9))
            for x in (1.60, 2.4)
        ]
        frames.append((f, (640, 640), boxes))
    review = {}
    _, doors, items = reconstruct(meta, frames, review)
    assert doors == [] and len(items) == 2 and len(review) == 2
    for item, x in zip(sorted(items, key=lambda item: item["x_m"]), (1.6, 2.4)):
        assert item["x_m"] == pytest.approx(x, abs=0.05)
        assert item["y_m"] == pytest.approx(1.0, abs=0.05)
        assert item["id"] in review


def test_translated_opening_offsets_and_type():
    meta = Metadata.model_validate(manifest()[0])
    frames = []
    for f in meta.frames:
        camera = Camera.from_frame(f)
        door = Detection(
            "door", 0.8, project(camera, 1.7, 0.0, 0.9, 0.0, 2.1), open_passage=True
        )
        frames.append((f, (640, 640), [door]))
    _, doors, items = reconstruct(meta, frames)
    assert items == [] and len(doors) == 1
    assert doors[0]["profile"] == "passage"
    assert doors[0]["offset_m"] == pytest.approx(1.7, abs=0.06)
    assert doors[0]["width_m"] == pytest.approx(0.90, abs=0.08)


@pytest.mark.parametrize("n", [6, 11, 16])
def test_local_upload_no_camera_export(demo, monkeypatch, n):  # noqa: F811
    data, files = manifest(n)
    monkeypatch.setattr(Cloud, "put", lambda self, room, payload: True)
    with TestClient(app) as client:
        assert client.get("/health").headers["X-RoomLego-Walk"] == "1"
        result = submit(client, data, files)
        assert result.status_code == 200
        assert "camera" not in result.text and "fx" not in result.text
        assert result.json()["geometry"]["width_m"] == 4
        data["frames"][1]["camera"]["fx"] += 0.01
        assert submit(client, data, files).status_code == 409


def test_reject_even_short_benchmark_walk(demo, monkeypatch):  # noqa: F811
    data, files = manifest(6)
    monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    with TestClient(app) as client:
        assert (
            submit(
                client,
                data,
                files,
                headers={
                    "Authorization": "Bearer demo-luca",
                    "X-RoomLego-Benchmark": "1",
                },
            ).status_code
            == 422
        )


def test_sill_resolves_conflicting_opening_classes_without_duplicate():
    meta = Metadata.model_validate(manifest(6)[0])
    frames = []
    for frame, label in zip(meta.frames, ("door", "window"), strict=False):
        camera = Camera.from_frame(frame)
        l, t, r, _ = project(camera, 2, 0, 1.3, 0, 2.1)
        bottom = project(camera, 2, 0, 1.3, 0, 0.94)[1]
        frames.append((frame, (640, 640), [Detection(label, 0.8, (l, t, r, bottom))]))
    _, doors, _ = reconstruct(meta, frames)
    assert len(doors) == 1 and doors[0]["type"] == "window" and doors[0]["needs_review"]


def test_reject_small_low_wall_patch_and_outward_ray_at_wall():
    meta = Metadata.model_validate(manifest(6)[0])
    frame = meta.frames[0]
    camera = Camera.from_frame(frame)
    low = Detection("door", 0.7, project(camera, 2, 0, 1.0, 0, 0.47))
    assert not reconstruct(meta, [(frame, (640, 640), [low])])[1]
    frame.camera.y_m = 0.0
    assert not reconstruct(
        meta, [(frame, (640, 640), [Detection("window", 0.9, (321, 12, 510, 400))])]
    )[1]


def test_aperture_rounding_preserves_clearance():
    meta = Metadata.model_validate(manifest(6)[0])
    frames = []
    for frame in meta.frames:
        camera = Camera.from_frame(frame)
        frames.append(
            (
                frame,
                (640, 640),
                [
                    Detection("door", 0.8, project(camera, x, 0, 1.1, 0, 2.1))
                    for x in (1.45, 2.51236)
                ],
            )
        )
    _, doors, _ = reconstruct(meta, frames)
    assert len(doors) == 2
    left, right = doors
    assert (
        right["offset_m"] - left["offset_m"] + 1e-9
        >= (right["width_m"] + left["width_m"]) / 2
    )
