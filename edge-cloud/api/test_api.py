from concurrent.futures import ThreadPoolExecutor

import main
import pytest
from fastapi.testclient import TestClient

B = "bldg_casa_demo"
URL = f"/v1/buildings/{B}"


def headers(user):
    return {"Authorization": f"Bearer demo-{user}"}


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(main, "demo", True)
    monkeypatch.setenv("ROOMLEGO_DB_PATH", str(tmp_path / "demo.db"))
    main.storage.cache_clear()
    with TestClient(main.app, headers=headers("luca")) as session:
        yield session
    main.storage.cache_clear()


def floorplan(name="a", author="luca", wall="W2"):
    corners = [[0, 0], [4, 0], [4, 3], [0, 3]]
    return {
        "building_id": B,
        "request_id": "req_" + name,
        "room_id": name,
        "room_name": name,
        "author_uid": author,
        "version": 0,
        "confirmed": False,
        "processed_on": "edge",
        "sync_status": "PENDING_SYNC",
        "geometry": {
            "estimation_mode": "assisted",
            "width_m": 4,
            "depth_m": 3,
            "ceiling_height_m": 2.8,
            "area_m2": 12,
            "walls": [
                {"id": f"W{i + 1}", "from": point, "to": corners[(i + 1) % 4]}
                for i, point in enumerate(corners)
            ],
        },
        "openings": [
            {
                "id": "D1",
                "type": "door",
                "wall_id": wall,
                "offset_m": 1.5,
                "width_m": 0.9,
                "confirmed": False,
                "confidence": 0.8,
            }
        ],
        "furniture": [],
        "telemetry": {
            "input_bytes": 0,
            "cloud_json_bytes": 0,
            "server_decode_ms": 0,
            "server_inference_ms": 0,
            "server_fusion_ms": 0,
            "server_cloud_sync_ms": 0,
        },
    }


def propose(client, room, user="edge"):
    return client.put(
        f"{URL}/proposals/{room['request_id']}", json=room, headers=headers(user)
    )


def confirm(client, room, user="luca"):
    return client.post(
        f"{URL}/rooms/{room['room_id']}/confirm",
        json={"room": room, "base_version": 0},
        headers=headers(user),
    )


def publish(client, room):
    result = propose(client, room)
    assert result.status_code == 200
    edited = result.json()
    edited["openings"][0]["confirmed"] = True
    result = confirm(client, edited, room["author_uid"])
    assert result.status_code == 200
    assert result.json()["confirmed"] and result.json()["version"] == 1


def layout():
    return {
        "base_layout_version": 0,
        "layout": {
            "building_id": B,
            "name": "Appartamento Demo",
            "members": ["luca", "giovanni"],
            "version": 0,
            "total_area_m2": 0,
            "rooms": [
                {"room_id": "a", "origin_x_m": 0, "origin_y_m": 0, "rotation_deg": 0},
                {"room_id": "b", "origin_x_m": 4, "origin_y_m": 3, "rotation_deg": 270},
            ],
            "connections": [
                {
                    "from_room_id": "a",
                    "from_door_id": "D1",
                    "to_room_id": "b",
                    "to_door_id": "D1",
                }
            ],
        },
    }


def test_isolation(client):
    assert client.get("/health").status_code == 200
    assert client.get("/v1/buildings").json()["buildings"][0]["building_id"] == B
    assert client.get("/v1/buildings", headers=headers("outsider")).json() == {
        "buildings": []
    }
    assert client.get(URL, headers=headers("outsider")).status_code == 403
    assert client.get(URL, headers=headers("edge")).status_code == 401
    assert client.get(URL, headers={"Authorization": "Basic wrong"}).status_code == 401
    assert client.get("/v1/buildings/missing").status_code == 403
    assert propose(client, floorplan(), "luca").status_code == 401
    assert propose(client, floorplan(author="outsider")).status_code == 403
    assert (
        client.put(
            URL + "/layout", json=layout(), headers=headers("outsider")
        ).status_code
        == 403
    )
    room = propose(client, floorplan()).json()
    assert confirm(client, room, "giovanni").status_code == 403
    assert (
        confirm(client, dict(room, author_uid="giovanni"), "giovanni").status_code
        == 403
    )
    assert confirm(client, dict(room, author_uid="giovanni")).status_code == 403
    assert confirm(client, dict(room, request_id="other")).status_code == 422


def test_replay_and_restart(client):
    original = floorplan()
    synced = propose(client, original).json()
    assert synced["sync_status"] == "SYNCED"
    assert client.get(URL, headers=headers("giovanni")).json()["rooms"] == [synced]
    assert propose(client, dict(original, room_id="other")).status_code == 409
    assert propose(client, dict(original, request_id="other")).status_code == 409
    edited = dict(synced, room_name="Studio")
    confirmed = confirm(client, edited).json()
    assert confirmed["version"] == 1
    assert confirm(client, edited).status_code == 409
    main.storage.cache_clear()
    assert propose(client, original).json() == synced
    assert client.get(URL).json()["rooms"] == [confirmed]


def test_invalid_room(client):
    for changes in (
        {"version": 1},
        {"confirmed": True},
        {"building_id": "other"},
        {"room_id": ".."},
        {"extra": 1},
        {"processed_on": "cloud"},
    ):
        assert propose(client, dict(floorplan(), **changes)).status_code == 422
    room = floorplan()
    room["geometry"]["walls"][1]["to"] = [5, 3]
    assert propose(client, room).status_code == 422
    room = floorplan()
    room["openings"][0]["offset_m"] = 0.1
    assert propose(client, room).status_code == 422


@pytest.mark.parametrize("wall", ["W1", "W2", "W3", "W4"])
def test_overlapping_openings_are_editable_until_confirmation(client, wall):
    original = floorplan(wall=wall)
    door = original["openings"][0]
    window = dict(door, id="WIN1", type="window", offset_m=2.2, width_m=0.6)
    original["openings"].insert(0, window)
    proposal = propose(client, original).raise_for_status().json()
    assert confirm(client, proposal).status_code == 422
    assert client.get(URL).json()["rooms"] == [proposal]

    # Touching endpoints and equal offsets on different walls are valid.
    proposal["openings"][0]["offset_m"] = 2.25
    other_wall = "W2" if wall == "W1" else "W1"
    proposal["openings"].append(dict(door, id="D2", wall_id=other_wall))
    confirmed = confirm(client, proposal).raise_for_status().json()
    assert confirmed["version"] == 1
    main.storage.cache_clear()
    assert client.get(URL).json()["rooms"] == [confirmed]


@pytest.mark.parametrize(
    "wall, outside, corrected",
    [
        ("W1", (2, 0.298), (2, 0.299)),
        ("W2", (3.702, 1.5), (3.701, 1.5)),
        ("W3", (2, 2.702), (2, 2.701)),
        ("W4", (0.298, 1.5), (0.299, 1.5)),
    ],
)
def test_furniture_footprint_on_confirmation(client, wall, outside, corrected):
    original = floorplan()
    original["furniture"] = [
        {
            "id": "F1",
            "type": "desk",
            "wall_id": wall,
            "x_m": outside[0],
            "y_m": outside[1],
            "w_m": 1.6,
            "d_m": 0.6,
            "h_m": 0.75,
            "confidence": 0.9,
        }
    ]
    proposal = propose(client, original).raise_for_status().json()
    assert confirm(client, proposal).status_code == 422
    assert client.get(URL).json()["rooms"] == [proposal]

    item = proposal["furniture"][0]
    item.update(x_m=corrected[0], y_m=corrected[1])
    axis = "x_m" if wall in ("W1", "W3") else "y_m"
    center = item[axis]
    item[axis] = 0.79
    assert confirm(client, proposal).status_code == 422
    item[axis] = center
    confirmed = confirm(client, proposal).raise_for_status().json()
    assert confirmed["confirmed"] and confirmed["version"] == 1
    assert confirmed["furniture"] == [item]
    main.storage.cache_clear()
    assert propose(client, original).json()["version"] == 0
    assert client.get(URL).json()["rooms"] == [confirmed]


def test_snap_and_concurrent_layout(client):
    publish(client, floorplan())
    second = floorplan("b", "giovanni", "W1")
    propose(client, second)
    assert client.put(URL + "/layout", json=layout()).status_code == 422
    publish(client, second)
    for change in (
        {"origin_x_m": 3.998},
        {"origin_y_m": 3.1},
        {"rotation_deg": 45},
        {"rotation_deg": 90},
        {"room_id": "a"},
        {"room_id": "unknown"},
    ):
        body = layout()
        body["layout"]["rooms"][1].update(change)
        assert client.put(URL + "/layout", json=body).status_code == 422
    body = layout()
    body["layout"]["connections"] *= 2
    assert client.put(URL + "/layout", json=body).status_code == 422
    body = layout()
    body["layout"]["members"].append("outsider")
    assert client.put(URL + "/layout", json=body).status_code == 422
    with ThreadPoolExecutor(2) as pool:
        results = list(
            pool.map(
                lambda uid: client.put(
                    URL + "/layout", json=layout(), headers=headers(uid)
                ),
                ["luca", "giovanni"],
            )
        )
    assert sorted(result.status_code for result in results) == [200, 409]
    main.storage.cache_clear()
    saved = client.get(URL).json()["layout"]
    assert saved["total_area_m2"] == 24 and saved["version"] == 1
    body = layout()
    body["base_layout_version"] = 1
    body["layout"]["rooms"][1]["origin_x_m"] = 3.999
    assert client.put(URL + "/layout", json=body).json()["version"] == 2


def test_door_constraints(client):
    publish(client, floorplan())
    second = floorplan("b", "giovanni", "W1")
    second["openings"][0]["width_m"] = 0.93
    publish(client, second)
    assert client.put(URL + "/layout", json=layout()).status_code == 422


def test_production_denies_demo_and_http(monkeypatch):
    monkeypatch.setattr(main, "demo", False)
    with TestClient(
        main.app, base_url="https://testserver", headers=headers("luca")
    ) as session:
        assert session.get(URL).status_code == 401
        assert propose(session, floorplan()).status_code == 401
        assert session.get("http://testserver/v1/buildings").status_code == 403


def test_production_identities(monkeypatch):
    monkeypatch.setattr(main, "demo", False)
    monkeypatch.delenv("FIREBASE_AUTH_EMULATOR_HOST", raising=False)
    monkeypatch.setenv("GOOGLE_CLOUD_PROJECT", "test")
    monkeypatch.setenv("EDGE_SERVICE_ACCOUNT", "edge@example.invalid")
    monkeypatch.setenv("EDGE_SERVICE_ACCOUNT_ID", "123")
    monkeypatch.setenv("EDGE_TOKEN_AUDIENCE", "https://api.example.invalid")
    monkeypatch.setattr(main, "firebase_app", lambda: None)
    monkeypatch.setattr(
        main.auth, "verify_id_token", lambda token, app: {"uid": "luca"}
    )
    claims = {"email": "edge@example.invalid", "email_verified": True, "sub": "123"}

    def verify(token, request, audience):
        assert audience == "https://api.example.invalid"
        return claims

    monkeypatch.setattr(main.id_token, "verify_oauth2_token", verify)
    assert main.user("mock") == "luca"
    main.edge("mock")
    claims["sub"] = "654"
    with pytest.raises(main.HTTPException) as error:
        main.edge("mock")
    assert error.value.status_code == 401


@pytest.mark.parametrize("profile", ["passage", "arch"])
def test_open_access_preserves_identity_and_joins_rooms(client, profile):
    room = propose(client, floorplan()).raise_for_status().json()
    assert "profile" not in room["openings"][0]
    opening = room["openings"][0]
    opening.update(confirmed=True, profile=profile)
    assert confirm(client, room).raise_for_status().json()["openings"] == [opening]
    publish(client, floorplan("b", "giovanni", "W1"))
    assert client.put(URL + "/layout", json=layout()).status_code == 200
    main.storage.cache_clear()
    rooms = client.get(URL, headers=headers("giovanni")).json()["rooms"]
    saved = next(r for r in rooms if r["room_id"] == "a")
    assert saved["openings"] == [opening]


def test_aperture_profile_validation(client):
    room = propose(client, floorplan()).raise_for_status().json()
    for kind, profile in [("window", "passage"), ("window", "arch"), ("door", "other")]:
        room["openings"][0].update(type=kind, profile=profile, confirmed=True)
        assert confirm(client, room).status_code == 422
    assert "profile" not in client.get(URL).json()["rooms"][0]["openings"][0]


def change(client, room, action, user="luca", **kwargs):
    return client.patch(
        f"{URL}/rooms/{room['room_id']}",
        headers=headers(user),
        json=dict(
            request_id=room["request_id"],
            base_version=room["version"],
            base_revision=room.get("revision", 0),
            action=action,
            **kwargs,
        ),
    )


def test_trash_is_reversible_and_replay_does_not_resurrect_a_proposal(client):
    original = floorplan()
    synced = propose(client, original).json()
    assert change(client, synced, "trash", "giovanni").status_code == 403
    assert change(client, synced, "trash", "outsider").status_code == 403
    assert change(client, synced, "rename", room_name="Ingresso").status_code == 422
    removed = change(client, synced, "trash").json()["room"]
    assert removed["revision"] == 1
    assert propose(client, original).json() == synced
    assert client.get(URL).json()["rooms"] == []
    assert client.get(URL).json()["trash"] == [removed]
    assert client.get(URL, headers=headers("giovanni")).json()["trash"] == []
    assert confirm(client, synced).status_code == 409
    assert change(client, synced, "restore").status_code == 409
    restored = change(client, removed, "restore").json()["room"]
    assert restored == dict(synced, revision=2)
    assert confirm(client, synced).status_code == 409
    assert confirm(client, dict(restored, room_name="Ingresso")).status_code == 200


def test_change_published_name_and_protect_links(client):
    publish(client, floorplan())
    publish(client, floorplan("b", "giovanni", "W1"))
    a = next(r for r in client.get(URL).json()["rooms"] if r["room_id"] == "a")
    assert client.put(URL + "/layout", json=layout()).status_code == 200
    assert change(client, a, "rename", "giovanni", room_name="Altro").status_code == 403
    for invalid in ("   ", "a\nb", "x" * 129):
        assert change(client, a, "rename", room_name=invalid).status_code == 422
    assert change(client, a, "rename", geometry={}, room_name="Casa").status_code == 422
    assert change(client, a, "trash", clear_layout_version=1).status_code == 409
    renamed = change(client, a, "rename", room_name="  Studio  ").json()["room"]
    assert renamed == dict(a, room_name="Studio", revision=1)
    assert change(client, a, "rename", room_name="Sala").status_code == 409
    assert change(client, a, "trash").status_code == 409
    assert (
        client.get(URL).json()["layout"]["connections"]
        == layout()["layout"]["connections"]
    )
    assert (
        client.put(
            URL + "/layout", json=dict(layout(), base_layout_version=1)
        ).status_code
        == 200
    )


def test_clear_single_room_requires_explicit_layout_version(client):
    publish(client, floorplan())
    room = client.get(URL).json()["rooms"][0]
    single = layout()
    single["layout"].update(rooms=single["layout"]["rooms"][:1], connections=[])
    assert client.put(URL + "/layout", json=single).status_code == 200
    assert change(client, room, "trash").status_code == 409
    assert change(client, room, "trash", clear_layout_version=0).status_code == 409
    assert client.get(URL).json()["layout"]["version"] == 1
    result = change(client, room, "trash", clear_layout_version=1).json()
    empty = client.get(URL).json()["layout"]
    assert result["cleared_layout"] == empty
    assert not empty["rooms"] and empty["total_area_m2"] == 0 and empty["version"] == 2
    assert client.put(URL + "/layout", json=single).status_code == 409
    single["base_layout_version"] = 2
    assert client.put(URL + "/layout", json=single).status_code == 422
    assert change(client, result["room"], "restore").status_code == 200
    assert client.get(URL).json()["layout"] == empty
    assert client.put(URL + "/layout", json=single).status_code == 200


def test_entrance_is_unpaired_and_link_offsets_are_local_to_the_layout(client):
    a = floorplan()
    a["openings"].append(
        dict(a["openings"][0], id="front", wall_id="W4", width_m=1.25, confirmed=True)
    )
    publish(client, a)
    publish(client, floorplan("b", "giovanni", "W1"))
    before = client.get(URL).json()["rooms"]
    body = layout()
    plan = body["layout"]
    plan["connections"][0]["to_offset_m"] = 1.2
    plan["rooms"][1]["origin_y_m"] = 2.7
    plan["entrance"] = {"room_id": "a", "door_id": "front"}
    for key, invalid in (
        ("entrance", {"room_id": "a", "door_id": "D1"}),
        ("entrance", {"room_id": "b", "door_id": "front"}),
    ):
        assert (
            client.put(
                URL + "/layout", json=dict(body, layout=dict(plan, **{key: invalid}))
            ).status_code
            == 422
        )
    saved = client.put(URL + "/layout", json=body)
    assert saved.status_code == 200
    view = client.get(URL, headers=headers("giovanni")).json()
    assert view["layout"]["entrance"] == plan["entrance"]
    assert view["layout"]["connections"] == plan["connections"]
    assert view["rooms"] == before
    assert client.put(URL + "/layout", json=body).status_code == 409


def test_adjustment_cannot_move_a_door_off_the_wall_into_a_window_or_break_alignment(
    client,
):
    publish(client, floorplan())
    b = floorplan("b", "giovanni", "W1")
    b["openings"].append(
        dict(
            b["openings"][0],
            id="win",
            type="window",
            offset_m=0.7,
            width_m=0.5,
            confirmed=True,
        )
    )
    publish(client, b)
    for position, y in ((1.2, 2.7), (1.6, 3.0), (2.1, 3.6), (0.1, 1.6)):
        body = layout()
        body["layout"]["connections"][0]["to_offset_m"] = position
        body["layout"]["rooms"][1]["origin_y_m"] = y
        assert client.put(URL + "/layout", json=body).status_code == 422
    assert client.get(URL).json()["layout"] is None


def test_create_private_building_and_retry(client):
    url = "/v1/buildings"
    body = {"name": "  Università  ", "request_id": "create-1"}
    first = client.post(url, json=body)
    assert first.status_code == 200
    saved = first.json()
    key = saved["building_id"]
    assert key.startswith("bldg_")
    assert saved == {"building_id": key, "name": "Università", "members": ["luca"]}
    assert client.get(f"{url}/{key}").json() == dict(
        saved, rooms=[], trash=[], layout=None
    )
    other = headers("giovanni")
    assert client.get(f"{url}/{key}", headers=other).status_code == 403
    assert saved not in client.get(url, headers=other).json()["buildings"]
    assert client.post(url, json=body, headers=other).json()["building_id"] != key
    assert client.post(url, json=dict(body, name="Altro")).status_code == 409
    assert client.post(url, json=body).json() == saved
    assert client.get(url).json()["buildings"].count(saved) == 1
    assert client.get(URL).json()["members"] == ["luca", "giovanni"]


def test_create_parallel_retries(client):
    def create(_):
        return client.post(
            "/v1/buildings", json={"request_id": "save", "name": "B"}
        ).json()

    with ThreadPoolExecutor(max_workers=4) as pool:
        results = list(pool.map(create, range(6)))
    assert results == [results[0]] * 6
    assert client.get("/v1/buildings").json()["buildings"].count(results[0]) == 1


def test_create_rejects_bad_names_and_member_injection(client):
    url = "/v1/buildings"
    body = {"name": "Università", "request_id": "save"}
    assert client.post(url, headers=headers("edge"), json=body).status_code == 401
    for changes in (
        {"members": ["giovanni"]},
        {"building_id": B},
        {"request_id": "../"},
        {"name": " "},
        {"name": "x" * 129},
        {"name": "a\nb"},
        {"name": 3},
    ):
        assert client.post(url, json=dict(body, **changes)).status_code == 422
    assert len(client.get(url).json()["buildings"]) == 1
