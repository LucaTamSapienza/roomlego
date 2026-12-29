"""Opt-in integration test using an isolated Docker Compose project."""

import io
import json
import os
import subprocess
import time
from pathlib import Path
from uuid import uuid4

import pytest

pytestmark = pytest.mark.skipif(
    os.environ.get("ROOMLEGO_E2E") != "1", reason="Requires Docker Compose"
)
ROOT = Path(__file__).resolve().parents[1]
BUILDING = "bldg_casa_demo"
URL = f"/v1/buildings/{BUILDING}"


@pytest.fixture
def compose(tmp_path):
    override = tmp_path / "ports.yaml"
    override.write_text("""services:
  api:
    ports: !override
      - "127.0.0.1::8080"
  vision:
    ports: !override
      - "127.0.0.1::8000"
  benchmark:
    ports: !override
      - "127.0.0.1::8000"
""")
    project = "roomlego-e2e-" + uuid4().hex[:12]
    command = [
        "docker",
        "compose",
        "--env-file",
        "/dev/null",
        "-p",
        project,
        "--profile",
        "benchmark",
        "-f",
        str(ROOT / "compose.yaml"),
        "-f",
        str(override),
    ]
    env = dict(
        os.environ,
        VISION_BACKEND="opencv",
        ROOMLEGO_BENCHMARK="1",
        ROOMLEGO_BIND="127.0.0.1",
    )

    def run(*args):
        return subprocess.run(
            [*command, *args],
            env=env,
            check=True,
            stdout=subprocess.PIPE,
            text=True,
        ).stdout.strip()

    try:
        run("up", "--build", "-d", "--wait", "--wait-timeout", "180")
        yield run
    finally:
        run("down", "-v", "--rmi", "local")


def headers(user):
    return {"Authorization": f"Bearer demo-{user}"}


def capture(client, vision, user, request_id, *, benchmark=False):
    from PIL import Image, ImageDraw

    frames, files = [], []
    for index in range(8):
        image = Image.new("RGB", (320, 240), "white")
        if index == 1:
            # At 45 degrees this synthetic rectangle crosses the corner.
            ImageDraw.Draw(image).rectangle((60, 35, 260, 205), fill="black")
        jpeg = io.BytesIO()
        image.save(jpeg, format="JPEG")
        name = f"f{index}.jpg"
        files.append(("files", (name, jpeg.getvalue(), "image/jpeg")))
        frames.append(
            {
                "filename": name,
                "index": index,
                "azimuth_deg": index * 45,
                "pitch_deg": 0,
            }
        )
    metadata = {
        "request_id": request_id,
        "building_id": BUILDING,
        "room_name": request_id,
        "mode": "assisted",
        "declared_dimensions_m": {"width": 4, "depth": 3},
        "capture_fov_deg": 62,
        "frames": frames,
    }
    auth = headers(user)
    if benchmark:
        auth["X-RoomLego-Benchmark"] = "1"
    return client.post(
        vision + "/v1/reconstruct",
        headers=auth,
        files=files,
        data={"metadata": json.dumps(metadata)},
    )


def test_two_users_offline_reconciliation_and_layout(compose):
    import httpx

    def address(service, port):
        return "http://" + compose("port", service, port)

    api = address("api", "8080")
    vision = address("vision", "8000")
    cloud = address("benchmark", "8000")
    with httpx.Client(timeout=20, trust_env=False) as client:
        assert client.get(api + "/health").json()["status"] == "ok"
        assert client.get(vision + "/health").json() == {
            "status": "ok",
            "backend": "opencv",
            "mode": "edge",
        }
        assert client.get(cloud + "/health").json() == {
            "status": "ok",
            "backend": "opencv",
            "mode": "cloud",
        }
        assert capture(client, cloud, "luca", "replay").status_code == 403
        for endpoint, mode in [(vision, "edge"), (cloud, "cloud")]:
            response = capture(client, endpoint, "luca", "replay", benchmark=True)
            result = response.raise_for_status().json()
            assert result["processed_on"] == mode
            assert result["sync_status"] == "PENDING_SYNC"
            assert result["telemetry"]["cloud_json_bytes"] == 0
        assert client.get(api + URL, headers=headers("luca")).json()["rooms"] == []
        assert client.get(api + URL, headers=headers("outsider")).status_code == 403
        assert capture(client, vision, "outsider", "forbidden").status_code == 403
        first = capture(client, vision, "luca", "studio").raise_for_status().json()
        assert first["sync_status"] == "SYNCED"
        assert any(item.get("needs_review") for item in first["openings"])

        compose("stop", "api")
        second = capture(client, vision, "giovanni", "cucina").raise_for_status().json()
        assert second["sync_status"] == "PENDING_SYNC"
        compose("start", "--wait", "--wait-timeout", "60", "api")
        api = address("api", "8080")
        deadline = time.monotonic() + 30
        while True:
            building = (
                client.get(api + URL, headers=headers("luca")).raise_for_status().json()
            )
            rooms = {r["room_id"]: r for r in building["rooms"]}
            if second["room_id"] in rooms:
                break
            assert time.monotonic() < deadline, (
                "La proposta offline non è stata riconciliata"
            )
            time.sleep(0.25)

        assert len(building["rooms"]) == 2
        assert rooms[first["room_id"]]["openings"] == first["openings"]
        assert rooms[second["room_id"]]["sync_status"] == "SYNCED"
        replay = capture(client, vision, "giovanni", "cucina").raise_for_status().json()
        assert replay["sync_status"] == "SYNCED"
        assert replay["room_id"] == second["room_id"]

        placements = []
        for author, wall, x in [("luca", "W2", 0), ("giovanni", "W4", 4)]:
            room = next(item for item in rooms.values() if item["author_uid"] == author)
            room["openings"] = [
                {
                    "id": "D1",
                    "type": "door",
                    "wall_id": wall,
                    "offset_m": 1.5,
                    "width_m": 0.9,
                    "confirmed": True,
                    "confidence": 1.0,
                }
            ]
            endpoint = f"{api}{URL}/rooms/{room['room_id']}/confirm"
            body = {"base_version": 0, "room": room}
            other = "giovanni" if author == "luca" else "luca"
            assert (
                client.post(endpoint, json=body, headers=headers(other)).status_code
                == 403
            )
            saved = (
                client.post(endpoint, json=body, headers=headers(author))
                .raise_for_status()
                .json()
            )
            assert saved["confirmed"] and saved["version"] == 1
            assert (
                client.post(endpoint, json=body, headers=headers(author)).status_code
                == 409
            )
            placements.append(
                {
                    "room_id": room["room_id"],
                    "origin_x_m": x,
                    "origin_y_m": 0,
                    "rotation_deg": 0,
                }
            )

        layout = {
            "building_id": BUILDING,
            "members": building["members"],
            "name": building["name"],
            "version": 0,
            "rooms": placements,
            "total_area_m2": 24,
            "connections": [
                {
                    "from_room_id": first["room_id"],
                    "from_door_id": "D1",
                    "to_room_id": second["room_id"],
                    "to_door_id": "D1",
                }
            ],
        }
        body = {"base_layout_version": 0, "layout": layout}
        saved = (
            client.put(api + URL + "/layout", json=body, headers=headers("giovanni"))
            .raise_for_status()
            .json()
        )
        assert saved == dict(layout, version=1)
        assert (
            client.put(
                api + URL + "/layout", json=body, headers=headers("luca")
            ).status_code
            == 409
        )
        final = client.get(api + URL, headers=headers("luca")).raise_for_status().json()
        assert len(final["rooms"]) == 2
        assert final["layout"] == saved
