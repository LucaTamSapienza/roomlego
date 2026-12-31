"""Opt-in integration check for the deployed RoomLego services. Run from vision."""

import base64
import csv
import json
import logging
import os
import re
import secrets
import sys
import time
from contextlib import ExitStack, redirect_stderr, redirect_stdout
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from urllib.parse import urlsplit
from uuid import uuid4


def verify_services(session, project):
    region = os.getenv("REGION", "europe-west8")
    if not re.fullmatch(r"[a-z]+-[a-z]+[0-9]+", region):
        raise ValueError("Invalid region")
    root = f"https://run.googleapis.com/v2/projects/{project}/locations/{region}"
    for service, variable in (("api", "CLOUD_API_URL"), ("vision", "VISION_URL")):
        name = f"roomlego-{service}"
        response = session.get(
            f"{root}/services/{name}", timeout=15, allow_redirects=False
        )
        response.raise_for_status()
        info = response.json()
        url = os.environ[variable]
        host = urlsplit(url).hostname
        if not (
            host
            and host.endswith(".run.app")
            and url == f"https://{host}"
            and (url == info.get("uri") or url in info.get("urls", []))
        ):
            raise ValueError("Cloud Run URL mismatch")


def android_key(session, project):
    root = f"https://firebase.googleapis.com/v1beta1/projects/{project}/androidApps"

    def get(url):
        response = session.get(url, timeout=15, allow_redirects=False)
        response.raise_for_status()
        return response.json()

    (android,) = [
        item for item in get(root)["apps"] if item["packageName"] == "it.roomlego"
    ]
    app_id = android["appId"]
    content = get(f"{root}/{app_id}/config")["configFileContents"]
    config = json.loads(base64.b64decode(content))
    assert config["project_info"]["project_id"] == project
    (client,) = [
        item
        for item in config["client"]
        if item["client_info"]["mobilesdk_app_id"] == app_id
        and item["client_info"]["android_client_info"]["package_name"] == "it.roomlego"
    ]
    return client["api_key"][0]["current_key"]


def create_user(cleanup, client, firebase, key):
    from firebase_admin import auth

    email = f"roomlego-{uuid4().hex}@example.invalid"
    password = secrets.token_urlsafe(32)
    user = auth.create_user(email=email, password=password, app=firebase)
    cleanup.callback(auth.delete_user, user.uid, app=firebase)
    login = (
        client.post(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword",
            params={"key": key},
            json={"email": email, "password": password, "returnSecureToken": True},
        )
        .raise_for_status()
        .json()
    )
    assert login["localId"] == user.uid
    return user.uid, {"Authorization": f"Bearer {login['idToken']}"}


def paired_inference(edge, vision, auth, building, output):
    """Measure model time, not network latency: the Edge is an ASGI test client."""
    from test_compose import capture

    endpoints = [("edge", edge, ""), ("cloud", vision, os.environ["VISION_URL"])]
    with Path(output).open("x", encoding="utf-8") as handle:
        writer = csv.writer(handle, lineterminator="\n")
        writer.writerow(
            [
                "pair",
                "order",
                "mode",
                "http",
                "first",
                "body_bytes",
                "inference_ms",
                "fusion_ms",
                "client_ms",
            ]
        )
        for i in range(6):
            for j, (mode, client, url) in enumerate(endpoints):
                start = time.perf_counter()
                response = capture(
                    client,
                    url,
                    auth,
                    f"sample{i}",
                    benchmark=True,
                    building_id=building,
                )
                total = round((time.perf_counter() - start) * 1000, 3)
                ok = response.status_code == 200
                payload = response.json() if ok else {}
                metrics = payload.get("telemetry", {})
                writer.writerow(
                    [
                        i,
                        j,
                        mode,
                        response.status_code,
                        int(response.headers.get("X-RoomLego-First-Inference", "-1")),
                        int(response.request.headers["content-length"]),
                        metrics.get("server_inference_ms"),
                        metrics.get("server_fusion_ms"),
                        total,
                    ]
                )
                handle.flush()
                assert ok and payload["processed_on"] == mode
                assert (
                    metrics["cloud_json_bytes"] == 0
                    and response.headers["X-RoomLego-Backend"] == "yolo"
                )
            endpoints.reverse()


def exercise(cleanup, client, edge, cloud, key, project):
    import httpx
    from firebase_admin import firestore
    from test_compose import capture, confirm_and_assemble, wait_for_rooms

    firebase = cloud.firebase
    first_uid, first_auth = create_user(cleanup, client, firebase, key)
    second_uid, second_auth = create_user(cleanup, client, firebase, key)
    _, outsider = create_user(cleanup, client, firebase, key)
    building_id = "smoke_" + uuid4().hex
    doc = firestore.client(app=firebase).collection("buildings").document(building_id)
    doc.create(
        {
            "building_id": building_id,
            "name": "RoomLego smoke",
            "members": [first_uid, second_uid],
            "layout": None,
        }
    )
    cleanup.callback(doc.delete)
    expected = {
        "rooms": {"room_studio", "room_cucina"},
        "proposals": {"studio", "cucina"},
    }
    for collection, ids in expected.items():
        for doc_id in ids:
            cleanup.callback(doc.collection(collection).document(doc_id).delete)

    url = f"{cloud.url}/v1/buildings/{building_id}"
    firestore_url = (
        f"https://firestore.googleapis.com/v1/projects/{project}"
        f"/databases/(default)/documents/buildings/{building_id}"
    )
    # Warm up the API and its Firestore connection before Vision checks membership.
    assert client.get(url, headers=first_auth).raise_for_status().json()["rooms"] == []
    with httpx.Client(timeout=150, trust_env=False) as vision:
        benchmark = (
            capture(
                vision,
                os.environ["VISION_URL"],
                first_auth,
                "benchmark",
                benchmark=True,
                building_id=building_id,
            )
            .raise_for_status()
            .json()
        )
        if output := os.getenv("ROOMLEGO_GCP_METRICS"):
            paired_inference(edge, vision, first_auth, building_id, output)
        if os.getenv("ROOMLEGO_GCP_LIMIT") == "1":
            from multipart_limit import check_limit

            check_limit(vision, os.environ["VISION_URL"], first_auth, building_id)
    assert benchmark["processed_on"] == "cloud"
    assert benchmark["sync_status"] == "PENDING_SYNC"
    assert benchmark["telemetry"]["cloud_json_bytes"] == 0
    assert client.get(url, headers=first_auth).raise_for_status().json()["rooms"] == []
    assert not any(doc.collection("proposals").stream())
    assert client.get(url, headers=outsider).status_code == 403
    assert client.get(firestore_url, headers=outsider).status_code == 403
    assert client.get(firestore_url, headers=first_auth).status_code == 200
    assert (
        capture(edge, "", outsider, "forbidden", building_id=building_id).status_code
        == 403
    )
    first = capture(edge, "", first_auth, "studio", building_id=building_id, count=16)
    assert first.raise_for_status().json()["sync_status"] == "SYNCED"

    cloud.authorize(second_uid, second_auth["Authorization"].split()[1], building_id)
    with patch.object(
        cloud.client, "send", side_effect=httpx.ConnectError("offline")
    ) as blocked:
        second = capture(edge, "", second_auth, "cucina", building_id=building_id)
        pending = second.raise_for_status().json()
        assert pending["sync_status"] == "PENDING_SYNC"
        methods = [call.args[0].method for call in blocked.call_args_list]
        assert methods[:2] == ["GET", "PUT"]

    building, rooms = wait_for_rooms(client, url, first_auth, pending)
    replay = capture(edge, "", second_auth, "cucina", building_id=building_id)
    result = replay.raise_for_status().json()
    assert result["sync_status"] == "SYNCED" and result["room_id"] == pending["room_id"]
    for collection, ids in expected.items():
        assert {item.id for item in doc.collection(collection).stream()} == ids
    confirm_and_assemble(client, url, building, rooms, first_auth, second_auth)


def run():
    import firebase_admin
    import google.auth
    import httpx
    from fastapi.testclient import TestClient
    from google.auth.transport.requests import AuthorizedSession

    project = os.environ["FIREBASE_PROJECT_ID"]
    if not re.fullmatch(r"[a-z][a-z0-9-]{4,28}[a-z0-9]", project):
        raise ValueError("Invalid project")
    if (
        os.environ["EDGE_SERVICE_ACCOUNT"]
        != f"roomlego-edge@{project}.iam.gserviceaccount.com"
    ):
        raise ValueError("Invalid service account")
    if any(
        os.getenv(name)
        for name in (
            "ROOMLEGO_DEMO",
            "GOOGLE_APPLICATION_CREDENTIALS",
            "FIREBASE_AUTH_EMULATOR_HOST",
            "FIRESTORE_EMULATOR_HOST",
        )
    ):
        raise ValueError("Expected production with user ADC")
    credentials, _ = google.auth.default(
        scopes=["https://www.googleapis.com/auth/cloud-platform"]
    )
    # A fresh user login can leave ADC without a quota project. Firebase
    # Management then tries to charge the OAuth client's project and fails.
    if not credentials.quota_project_id:
        credentials = credentials.with_quota_project(project)
        # Firebase Admin resolves its own credentials later in this process.
        os.environ["GOOGLE_CLOUD_QUOTA_PROJECT"] = project
    with AuthorizedSession(credentials) as session:
        verify_services(session, project)
        key = android_key(session, project)

    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "vision"))
    from app import app

    with (
        TemporaryDirectory() as tmp,
        httpx.Client(timeout=30, trust_env=False) as client,
    ):
        os.environ.update(
            DEPLOY_MODE="edge",
            VISION_BACKEND="yolo",
            ROOMLEGO_BENCHMARK="1",
            ROOMLEGO_QUALITY="0",
            OUTBOX_PATH=f"{tmp}/outbox.db",
        )
        with ExitStack() as cleanup, TestClient(app) as edge:
            cloud = app.state.cloud
            cleanup.callback(firebase_admin.delete_app, cloud.firebase)
            assert edge.get("/health").json() == {
                "status": "ok",
                "backend": "yolo",
                "mode": "edge",
            }
            exercise(cleanup, client, edge, cloud, key, project)


if __name__ == "__main__":
    if os.getenv("ROOMLEGO_GCP_E2E") != "1" or not __debug__:
        sys.exit("Test GCP disattivato. Richiede ROOMLEGO_GCP_E2E=1 e Python senza -O.")
    logging.disable(logging.CRITICAL)
    try:
        with (
            open(os.devnull, "w") as sink,
            redirect_stdout(sink),
            redirect_stderr(sink),
        ):
            run()
    except BaseException as error:  # noqa: BLE001 - SDK errors can contain credentials and request bodies.
        trace = error.__traceback__
        line = 0
        while trace:
            if trace.tb_frame.f_code.co_filename == __file__:
                line = trace.tb_lineno
            trace = trace.tb_next
        sys.exit(
            f"Test GCP fallito ({type(error).__name__}, gcp_smoke.py riga {line}). "
            "Verifica anche la pulizia delle risorse temporanee."
        )
    print(
        "Test GCP superato. Due stanze, retry, layout v1 da 24 m² e pulizia completati."
    )
