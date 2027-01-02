"""Integration against local Firebase Auth and Firestore with the repository rules."""

import os
from uuid import uuid4

import firebase_admin
import main
import pytest
import requests
from fastapi import Depends, HTTPException
from fastapi.testclient import TestClient
from firebase_admin import auth
from test_api import floorplan, layout

pytestmark = pytest.mark.skipif(
    os.environ.get("ROOMLEGO_FIREBASE_E2E") != "1",
    reason="Requires Firebase Auth and Firestore emulators",
)
PROJECT = "demo-roomlego"
AUTH = "127.0.0.1:19099"
DATABASE = "127.0.0.1:18787"
ACCOUNTS = f"http://{AUTH}/identitytoolkit.googleapis.com/v1/accounts"
DOCUMENTS = f"http://{DATABASE}/v1/projects/{PROJECT}/databases/(default)/documents"


def bearer(token):
    return {"Authorization": f"Bearer {token}"}


@pytest.fixture
def firebase(monkeypatch):
    # Pin all SDK targets before any access to Firebase or Firestore.
    monkeypatch.setenv("FIREBASE_AUTH_EMULATOR_HOST", AUTH)
    monkeypatch.setenv("FIRESTORE_EMULATOR_HOST", DATABASE)
    monkeypatch.setenv("GOOGLE_CLOUD_PROJECT", PROJECT)
    monkeypatch.setattr(main, "demo", False)
    main.storage.cache_clear()
    building = "e2e_" + uuid4().hex
    sdk = firebase_admin.initialize_app(options={"projectId": PROJECT}, name=building)
    tokens = []
    session = requests.Session()
    session.trust_env = False
    document = main.storage().buildings.document(building)
    try:
        members = []
        for _ in range(3):
            response = session.post(
                f"{ACCOUNTS}:signUp",
                params={"key": PROJECT},
                json={"returnSecureToken": True},
                timeout=5,
            )
            response.raise_for_status()
            account = response.json()
            tokens.append(account["idToken"])
            members.append(account["localId"])
        document.create(
            {
                "building_id": building,
                "name": "Appartamento Demo",
                "members": members[:2],
                "layout": None,
            }
        )
        with TestClient(main.app, base_url="https://testserver") as client:
            # The normal application refuses even emulator-issued tokens.
            assert (
                client.get("/v1/buildings", headers=bearer(tokens[0])).status_code
                == 401
            )

            def emulator_user(value: str = Depends(main.token)):
                try:
                    return auth.verify_id_token(value, app=sdk)["uid"]
                except (ValueError, auth.InvalidIdTokenError):
                    raise HTTPException(401) from None

            monkeypatch.setitem(main.app.dependency_overrides, main.user, emulator_user)
            yield client, session, building, members, tokens
    finally:
        for collection in ("rooms", "proposals"):
            for snapshot in document.collection(collection).stream():
                snapshot.reference.delete()
        document.delete()
        for token in tokens:
            session.post(
                f"{ACCOUNTS}:delete",
                params={"key": PROJECT},
                json={"idToken": token},
                timeout=5,
            ).raise_for_status()
        session.close()
        firebase_admin.delete_app(sdk)
        main.storage.cache_clear()


def test_auth_membership_transactions_and_rules(firebase):
    client, session, building, members, tokens = firebase
    url = f"/v1/buildings/{building}"
    doc = DOCUMENTS + "/buildings/" + building
    assert client.get(url, headers=bearer("demo-luca")).status_code == 401
    assert (
        client.get("http://testserver" + url, headers=bearer(tokens[0])).status_code
        == 403
    )
    assert client.get(url, headers=bearer(tokens[2])).status_code == 403
    assert client.get(url, headers=bearer(tokens[1])).json()["members"] == members[:2]
    for index, wall in enumerate(("W2", "W4")):
        room = floorplan("ab"[index], members[index], wall)
        room.update(building_id=building, sync_status="SYNCED")
        # Provision the synced proposal as an administrator. The Edge verifier stays active.
        main.storage().buildings.document(building).collection("rooms").document(
            room["room_id"]
        ).create(room)
        room["openings"][0]["confirmed"] = True
        confirm = f"{url}/rooms/{room['room_id']}/confirm"
        data = {"base_version": 0, "room": room}
        assert (
            client.post(
                confirm, json=data, headers=bearer(tokens[1 - index])
            ).status_code
            == 403
        )
        assert (
            client.post(confirm, json=data, headers=bearer(tokens[index])).json()[
                "version"
            ]
            == 1
        )
        assert (
            client.post(confirm, json=data, headers=bearer(tokens[index])).status_code
            == 409
        )

    body = layout()
    body["layout"].update(building_id=building, members=members[:2])
    body["layout"]["rooms"][1].update(origin_y_m=0, rotation_deg=0)
    assert (
        client.put(url + "/layout", json=body, headers=bearer(tokens[0])).json()[
            "version"
        ]
        == 1
    )
    assert (
        client.put(url + "/layout", json=body, headers=bearer(tokens[1])).status_code
        == 409
    )

    for path in (doc, doc + "/rooms/a"):
        for token in tokens[:2]:
            assert (
                session.get(path, headers=bearer(token), timeout=5).status_code == 200
            )
        assert (
            session.get(path, headers=bearer(tokens[2]), timeout=5).status_code == 403
        )
        assert session.get(path, timeout=5).status_code == 403
        assert (
            session.patch(
                path,
                headers=bearer(tokens[0]),
                json={"fields": {"version": {"integerValue": "99"}}},
                timeout=5,
            ).status_code
            == 403
        )
    assert (
        session.get(
            doc + "/proposals", headers=bearer(tokens[0]), timeout=5
        ).status_code
        == 403
    )
    assert client.get(url, headers=bearer(tokens[1])).json()["layout"]["version"] == 1

    first = {"base_version": 1, "request_id": "req_a", "base_revision": 0}
    endpoint = url + "/rooms/a"
    renamed = dict(first, action="rename", room_name="Ingresso")
    assert (
        client.patch(endpoint, json=renamed, headers=bearer(tokens[1])).status_code
        == 403
    )
    assert (
        client.patch(endpoint, json=renamed, headers=bearer(tokens[0])).status_code
        == 200
    )
    detail = client.get(url, headers=bearer(tokens[1])).json()
    assert (
        next(r for r in detail["rooms"] if r["room_id"] == "a")["room_name"]
        == "Ingresso"
    )
    trash = dict(first, base_revision=1, action="trash", clear_layout_version=1)
    assert (
        client.patch(endpoint, json=trash, headers=bearer(tokens[0])).status_code == 409
    )
    body["base_layout_version"] = 1
    body["layout"].update(rooms=body["layout"]["rooms"][:1], connections=[])
    assert (
        client.put(url + "/layout", json=body, headers=bearer(tokens[0])).status_code
        == 200
    )
    trash["clear_layout_version"] = 2
    assert (
        client.patch(endpoint, json=trash, headers=bearer(tokens[0])).status_code == 200
    )
    after = client.get(url, headers=bearer(tokens[0])).json()
    assert after["layout"]["version"] == 3 and not after["layout"]["rooms"]
    assert after["trash"][0]["room_name"] == "Ingresso"
    restore = dict(first, base_revision=2, action="restore")
    assert (
        client.patch(endpoint, json=restore, headers=bearer(tokens[0])).status_code
        == 200
    )
    assert len(client.get(url, headers=bearer(tokens[0])).json()["rooms"]) == 2


def test_created_building_is_private_and_idempotent(firebase):
    client, _, _, members, tokens = firebase
    url = "/v1/buildings"
    owner = bearer(tokens[0])
    body = {"name": "Casa", "request_id": uuid4().hex}
    saved = client.post(url, json=body, headers=owner).json()
    key = saved["building_id"]
    ref = main.storage().buildings.document(key)
    try:
        assert saved["members"] == [members[0]]
        assert saved in client.get(url, headers=owner).json()["buildings"]
        assert client.get(f"{url}/{key}", headers=bearer(tokens[1])).status_code == 403
        assert client.get(f"{url}/{key}", headers=owner).json()["rooms"] == []
        ref.update({"layout": {"version": 3}})
        assert client.post(url, json=body, headers=owner).json() == saved
        assert ref.get().to_dict()["layout"] == {"version": 3}
    finally:
        ref.delete()
