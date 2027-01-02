import asyncio
import json
import time
from types import SimpleNamespace
from unittest.mock import Mock

import cv2
import httpx
import numpy as np
import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient
from google.auth.exceptions import RefreshError

from app import LIMIT, app, decode, retry
from geometry import Detection, fuse, project
from sync import Cloud

HEADERS = {"Authorization": "Bearer demo-luca"}
CTRACE = (
    bytes(range(256)) * 4
    + bytes(range(172))
    + bytes.fromhex("ac0400006374726163650000")
)


def scene():
    # Synthetic door at (200, 80)-(440, 560), against a light wall.
    image = np.full((640, 640, 3), 230, np.uint8)
    cv2.rectangle(image, (0, 560), (640, 639), (192, 165, 130), -1)
    cv2.rectangle(image, (200, 80), (440, 560), (55, 96, 142), -1)
    cv2.rectangle(image, (200, 80), (440, 560), (20, 25, 30), 8)
    cv2.rectangle(image, (229, 110), (411, 320), (45, 80, 120), 6)
    cv2.rectangle(image, (229, 353), (411, 530), (45, 80, 120), 6)
    cv2.circle(image, (405, 337), 11, (30, 180, 230), -1)
    return image


def burst(n=8):
    jpeg = cv2.imencode(".jpg", scene())[1].tobytes()
    frames = [
        {
            "index": i,
            "filename": f"f{i}.jpg",
            "azimuth_deg": i * 360 / n,
            "pitch_deg": 0,
            "wall_hint": "W2",
        }
        for i in range(n)
    ]
    meta = {
        "request_id": "burst_1",
        "building_id": "bldg_casa_demo",
        "room_name": "Studio",
        "mode": "assisted",
        "capture_fov_deg": 60,
        "declared_dimensions_m": {"width": 4, "depth": 3},
        "frames": frames,
    }
    files = [("files", (f["filename"], jpeg, "image/jpeg")) for f in reversed(frames)]
    return meta, files


def submit(client, meta, files, headers=HEADERS):
    return client.post(
        "/v1/reconstruct",
        data={"metadata": json.dumps(meta)},
        files=files,
        headers=headers,
    )


@pytest.fixture
def demo(monkeypatch, tmp_path):
    monkeypatch.setenv("ROOMLEGO_DEMO", "1")
    monkeypatch.setenv("DEPLOY_MODE", "edge")
    monkeypatch.setenv("OUTBOX_PATH", str(tmp_path / "outbox.db"))
    monkeypatch.setenv("CLOUD_API_URL", "http://api:8080")
    monkeypatch.setenv("VISION_BACKEND", "opencv")
    monkeypatch.delenv("ROOMLEGO_BENCHMARK", raising=False)


def test_decode_ctrace():
    jpeg = cv2.imencode(".jpg", scene())[1].tobytes()
    np.testing.assert_array_equal(decode(jpeg + CTRACE), decode(jpeg))


@pytest.mark.parametrize(
    "suffix",
    [
        b"garbage",
        CTRACE[:-8] + b"badtag\x00\x00",
        CTRACE[:-12] + (1195).to_bytes(4, "little") + CTRACE[-8:],
        CTRACE[1:],
        b"extra" + CTRACE,
        CTRACE + b"extra",
    ],
)
def test_decode_rejects_invalid_trailer(suffix):
    jpeg = cv2.imencode(".jpg", scene())[1].tobytes()
    with pytest.raises(HTTPException) as exc:
        decode(jpeg + suffix)
    assert exc.value.status_code == 422


@pytest.mark.parametrize("trailer", [b"", CTRACE])
def test_decode_rejects_truncated_jpeg(trailer):
    jpeg = cv2.imencode(".jpg", scene())[1].tobytes()
    for truncated in (jpeg[:-2], jpeg[: len(jpeg) // 2], jpeg[:20] + b"\xff\xd9"):
        with pytest.raises(HTTPException) as exc:
            decode(truncated + trailer)
        assert exc.value.status_code == 422


def test_api_ctrace(demo, monkeypatch):
    monkeypatch.setattr(Cloud, "put", lambda self, room, payload: True)
    meta, files = burst()
    uploads = [
        (field, (name, jpeg + CTRACE, mime)) for field, (name, jpeg, mime) in files
    ]
    with TestClient(app) as client:
        response = submit(client, meta, uploads)
        assert response.status_code == 200
        assert response.json()["telemetry"]["input_bytes"] == len(
            response.request.content
        )
        assert submit(client, meta, uploads).status_code == 200
        assert submit(client, meta, files).status_code == 409


def test_api(demo, monkeypatch):
    sent = []

    def handler(req):
        assert req.headers["authorization"] == "Bearer demo-edge"
        assert req.url.path == "/v1/buildings/bldg_casa_demo/proposals/burst_1"
        sent.append(req.content)
        return httpx.Response(200)

    with TestClient(app) as client:
        app.state.cloud.client = httpx.Client(transport=httpx.MockTransport(handler))
        assert client.get("/health").json()["backend"] == "opencv"
        meta, files = burst()
        response = submit(client, meta, files)
        assert response.status_code == 200
        room = response.json()
        assert room["author_uid"] == "luca" and room["sync_status"] == "SYNCED"
        assert room["version"] == 0 and not room["confirmed"]
        assert room["geometry"]["area_m2"] == 12
        assert (
            room["openings"][0]["type"] == "door"
            and room["openings"][0]["wall_id"] == "W1"
        )
        assert room["telemetry"]["cloud_json_bytes"] == len(sent[0])
        assert room["telemetry"]["input_bytes"] == len(response.request.content)
        assert submit(client, meta, files).status_code == 200
        assert len(sent) == 1
        meta["room_name"] = "Altra"
        assert submit(client, meta, files).status_code == 409


def test_health_reports_login_needed_until_retry_succeeds(demo, monkeypatch):
    delivery = Mock(side_effect=RefreshError("sensitive details"))
    monkeypatch.setattr(Cloud, "put", delivery)
    header = "X-RoomLego-Outbox-Error"
    with TestClient(app) as client:
        assert header not in client.get("/health").headers
        assert submit(client, *burst(6)).json()["sync_status"] == "PENDING_SYNC"
        health = client.get("/health")
        assert health.headers[header] == "authentication"
        assert health.headers["X-RoomLego-Outbox-Pending"] == "1"
        delivery.side_effect = None
        delivery.return_value = True
        app.state.outbox.retry()
        assert header not in client.get("/health").headers
        assert delivery.call_args_list[0].args[1] == delivery.call_args.args[1]


def test_offline_restart(demo, monkeypatch):
    received = []

    def lost_ack(self, room, payload):
        received.append(payload)
        raise httpx.ReadTimeout("offline")

    monkeypatch.setattr(Cloud, "put", lost_ack)
    with TestClient(app) as client:
        assert submit(client, *burst(6)).json()["sync_status"] == "PENDING_SYNC"
    monkeypatch.setattr(
        Cloud, "put", lambda self, room, payload: received.append(payload) or True
    )
    with TestClient(app) as client:
        app.state.outbox.retry()
        assert submit(client, *burst(6)).json()["sync_status"] == "SYNCED"
        assert len(received) == 2 and received[0] == received[1]


def test_rejection(demo):
    with TestClient(app) as client:
        meta, files = burst(7)
        assert submit(client, meta, files, {}).status_code == 401
        assert (
            submit(
                client, meta, files, {"Authorization": "Bearer demo-outsider"}
            ).status_code
            == 403
        )
        assert (
            submit(
                client, meta, files, {**HEADERS, "X-RoomLego-Benchmark": "1"}
            ).status_code
            == 403
        )
        assert submit(client, meta, files[:-1]).status_code == 422
        assert (
            submit(
                client,
                meta,
                files[:-1]
                + [("files", ("f0.jpg", b"\xff\xd8fake\xff\xd9", "image/jpeg"))],
            ).status_code
            == 422
        )
        meta["frames"][0]["azimuth_deg"] = -1
        assert submit(client, meta, files).status_code == 422
        assert (
            client.post(
                "/v1/reconstruct", headers={**HEADERS, "content-length": str(LIMIT + 1)}
            ).status_code
            == 413
        )
        stream = iter(
            [
                b'--X\r\nContent-Disposition: form-data; name="files"; filename="f.jpg"\r\n\r\n',
                b"a" * LIMIT,
            ]
        )
        assert (
            client.post(
                "/v1/reconstruct",
                headers={**HEADERS, "content-type": "multipart/form-data; boundary=X"},
                content=stream,
            ).status_code
            == 413
        )


def test_auth_time_and_rejection_headers(demo, monkeypatch):
    clock = Mock(side_effect=[10, 10.001, 50, 50.002])
    monkeypatch.setattr(
        "app.time", SimpleNamespace(perf_counter=clock, monotonic=time.monotonic)
    )
    with TestClient(app) as client:
        app.state.cloud.client = httpx.Client(
            transport=httpx.MockTransport(
                lambda req: httpx.Response(422, text="private details")
            )
        )
        response = submit(client, *burst())
        assert response.headers["X-RoomLego-Auth-Ms"] == "3.000"
        assert response.json()["sync_status"] == "PENDING_SYNC"
        assert "private details" not in response.text
        health = client.get("/health")
        assert health.headers["X-RoomLego-Outbox-Pending"] == "0"
        assert health.headers["X-RoomLego-Outbox-Rejected"] == "1"
        assert health.json() == {"status": "ok", "backend": "opencv", "mode": "edge"}
        assert "burst_1" not in str(health.headers)


def test_retry_survives_failed_scan(monkeypatch, caplog):
    outbox = Mock()
    outbox.retry.side_effect = [RuntimeError("private details"), None]

    async def sleep(seconds):
        assert seconds == 5
        if outbox.retry.call_count == 2:
            raise asyncio.CancelledError

    monkeypatch.setattr("app.asyncio.sleep", sleep)
    with pytest.raises(asyncio.CancelledError):
        asyncio.run(retry(outbox))
    assert "private details" not in caplog.text


def test_benchmark(demo, monkeypatch):
    monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    monkeypatch.setenv("DEPLOY_MODE", "cloud")
    with TestClient(app) as client:
        assert submit(client, *burst()).status_code == 403
        response = submit(client, *burst(), {**HEADERS, "X-RoomLego-Benchmark": "1"})
        assert response.json()["processed_on"] == "cloud"
        assert float(response.headers["X-RoomLego-Auth-Ms"]) >= 0
        assert response.json()["telemetry"]["cloud_json_bytes"] == 0


def test_geometry():
    frame = SimpleNamespace(azimuth_deg=360, pitch_deg=0, roll_deg=0)
    assert project((230, 100, 410, 500), frame, (640, 640), 60, 4, 3)[
        :2
    ] == pytest.approx((0, 2))
    frame.azimuth_deg = 54
    assert project((230, 100, 410, 500), frame, (640, 640), 60, 4, 3)[3]
    frame.azimuth_deg = 180
    meta = SimpleNamespace(
        declared_dimensions_m=SimpleNamespace(width=4, depth=3), capture_fov_deg=60
    )
    objects = [
        Detection("desk", 0.7, (240, 100, 410, 500)),
        Detection("door", 0.9, (80, 100, 200, 500)),
        Detection("person", 0.8, (1, 1, 620, 600)),
    ]
    _, doors, furniture = fuse(meta, [(frame, (640, 640), objects)] * 2)
    assert len(doors) == len(furniture) == 1
    assert doors[0]["wall_id"] == furniture[0]["wall_id"] == "W3"
    assert doors[0]["offset_m"] < 2 and furniture[0]["y_m"] > 2


def test_production_denies_http(demo, monkeypatch):
    monkeypatch.delenv("ROOMLEGO_DEMO")
    with pytest.raises(ValueError):
        Cloud()


def test_production_membership(monkeypatch):
    monkeypatch.delenv("ROOMLEGO_DEMO", raising=False)
    monkeypatch.setenv("CLOUD_API_URL", "https://api.example")
    monkeypatch.setenv("DEPLOY_MODE", "cloud")
    monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    monkeypatch.setenv("FIREBASE_PROJECT_ID", "test-project")
    import firebase_admin

    monkeypatch.setattr(firebase_admin, "initialize_app", lambda **kwargs: None)
    cloud = Cloud()
    with pytest.raises(HTTPException) as exc:
        cloud.verify("demo-luca")
    assert exc.value.status_code == 401
    cloud.client = httpx.Client(
        transport=httpx.MockTransport(
            lambda req: httpx.Response(200, json={"members": ["luca"]})
        )
    )
    cloud.authorize("luca", "test", "bldg_casa_demo")
    with pytest.raises(HTTPException) as exc:
        cloud.authorize("outsider", "test", "bldg_casa_demo")
    assert exc.value.status_code == 403


def test_calibration_in_request_only(demo, monkeypatch):
    from app import Metadata

    monkeypatch.setattr(Cloud, "put", lambda self, room, payload: True)
    with TestClient(app) as client:
        meta, files = burst()
        old = Metadata.model_validate(meta)
        # Reproduce the exact pre-calibration serialization of a queued burst.
        assert old.model_dump_json(exclude={"calibration"}) == old.model_dump_json(
            exclude_none=True
        )
        old_result = submit(client, meta, files)
        assert old_result.status_code == 200
        meta["calibration"] = {
            "camera_height_m": 1.5,
            "x_m": 1.25,
            "y_m": 1.5,
            "radius_m": 0.2,
            "classroom": True,
            "desk": {"width_m": 0.8, "depth_m": 0.47, "height_m": 0.74},
        }
        assert submit(client, meta, files).status_code == 409
        meta["request_id"] = "calibrated"
        updated = submit(client, meta, files)
        assert updated.status_code == 200
        assert set(old_result.json()) == set(updated.json())
        assert "calibration" not in updated.text
        assert (
            submit(client, meta, files).json()["room_id"] == updated.json()["room_id"]
        )
        meta["calibration"]["radius_m"] = 0.3
        assert submit(client, meta, files).status_code == 409


@pytest.mark.parametrize(
    "invalid",
    [
        {"camera_height_m": 0.2},
        {"camera_height_m": float("inf")},
        {"x_m": 0.2, "radius_m": 0.2},
        {"y_m": 2.8, "radius_m": 0.2},
        {"x_m": -0.1},
        {"radius_m": 0.81},
        {"camera_height_m": "1.45"},
        {"classroom": 1},
        {"other": True},
        {"desk": {"width_m": 1, "depth_m": 0.5, "height_m": 0.75}},
        {"classroom": True, "chair": {"width_m": 0.6, "depth_m": 0.5}},
        {"classroom": True, "desk": {"width_m": 0.6, "depth_m": 0.5, "height_m": 1.5}},
    ],
)
def test_bad_calibration_rejected_before_detection(demo, invalid):
    meta, files = burst()
    meta["calibration"] = {"camera_height_m": 1.5, "x_m": 2, "y_m": 1.5} | invalid
    with TestClient(app) as client:
        app.state.detect = Mock(side_effect=AssertionError)
        assert submit(client, meta, files).status_code == 422
        app.state.detect.assert_not_called()


def test_guided_sweep_only_on_edge(demo, monkeypatch):
    monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    monkeypatch.setattr(Cloud, "put", lambda *args: True)
    meta, files = burst(16)
    with TestClient(app) as client:
        assert client.get("/health").headers["X-RoomLego-Max-Frames"] == "16"
        assert submit(client, *burst(15)).status_code == 422
        assert submit(client, *burst(17)).status_code == 400
        assert submit(client, meta, files[:-1]).status_code == 422
        assert (
            submit(
                client, meta, files, {**HEADERS, "X-RoomLego-Benchmark": "1"}
            ).status_code
            == 400
        )
        response = submit(client, meta, files)
        assert response.status_code == 200
        assert response.json()["sync_status"] == "SYNCED"
        assert submit(client, meta, files).status_code == 200
        meta["frames"][-1]["index"] = 14
        assert submit(client, meta, files).status_code == 422
