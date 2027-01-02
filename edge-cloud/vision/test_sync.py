import sqlite3
import subprocess
from contextlib import closing
from unittest.mock import Mock

import firebase_admin
import google.auth
import httpx
import pytest
from fastapi import HTTPException
from firebase_admin import auth
from google.auth import impersonated_credentials
from google.auth.transport.requests import Request
from google.oauth2 import service_account
from sync import Cloud, Outbox

API = "https://api.example"
EDGE = "edge@test-project.iam.gserviceaccount.com"


@pytest.fixture
def auth_mocks(monkeypatch):
    monkeypatch.delenv("ROOMLEGO_DEMO", raising=False)
    monkeypatch.delenv("ROOMLEGO_GCLOUD_ACCOUNT", raising=False)
    monkeypatch.delenv("FIREBASE_AUTH_EMULATOR_HOST", raising=False)
    monkeypatch.delenv("GOOGLE_APPLICATION_CREDENTIALS", raising=False)
    monkeypatch.setenv("DEPLOY_MODE", "edge")
    monkeypatch.setenv("CLOUD_API_URL", API + "/")
    monkeypatch.setenv("FIREBASE_PROJECT_ID", "test-project")
    monkeypatch.setenv("EDGE_SERVICE_ACCOUNT", EDGE)
    monkeypatch.setattr(firebase_admin, "initialize_app", Mock())
    monkeypatch.setattr(google.auth, "default", Mock(return_value=(Mock(), None)))
    monkeypatch.setattr(impersonated_credentials, "Credentials", Mock())
    monkeypatch.setattr(impersonated_credentials, "IDTokenCredentials", Mock())
    monkeypatch.setattr(
        service_account.IDTokenCredentials, "from_service_account_file", Mock()
    )


@pytest.fixture
def membership_cloud(auth_mocks):
    cloud = Cloud()
    cloud.client.close()
    handler = Mock()
    with httpx.Client(transport=httpx.MockTransport(handler), timeout=3) as client:
        cloud.client = client
        yield cloud, handler


@pytest.mark.parametrize(
    "failure, status",
    [
        (auth.CertificateFetchError("unavailable", None), 503),
        (google.auth.exceptions.TransportError("offline"), 503),
        (auth.InvalidIdTokenError("invalid"), 401),
        (auth.ExpiredIdTokenError("expired", None), 401),
        (ValueError("malformed"), 401),
    ],
)
def test_token_verification_failure(auth_mocks, monkeypatch, failure, status):
    monkeypatch.setattr(auth, "verify_id_token", Mock(side_effect=failure))
    with pytest.raises(HTTPException) as error:
        Cloud().verify("token")
    assert error.value.status_code == status
    assert error.value.detail == HTTPException(status).detail


def test_membership_get_allows_cold_start(membership_cloud):
    cloud, handler = membership_cloud
    handler.return_value = httpx.Response(200, json={"members": ["alice"]})
    cloud.authorize("alice", "token", "building")
    handler.assert_called_once()
    request = handler.call_args.args[0]
    assert request.method == "GET"
    assert request.url == f"{API}/v1/buildings/building"
    assert request.extensions["timeout"] == {
        "connect": 3,
        "read": 15,
        "write": 3,
        "pool": 3,
    }


def test_membership_timeout_without_cache_returns_503(membership_cloud):
    cloud, handler = membership_cloud
    handler.side_effect = httpx.ReadTimeout("Timed out")
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503
    handler.assert_called_once()


@pytest.mark.parametrize(
    "denial",
    [httpx.Response(s) for s in (401, 403, 404)]
    + [httpx.Response(200, json={"members": []})],
)
def test_membership_denial_invalidates_cache(membership_cloud, denial):
    cloud, handler = membership_cloud
    handler.side_effect = [
        httpx.Response(200, json={"members": ["alice"]}),
        denial,
        httpx.ReadTimeout("Timed out"),
    ]
    cloud.authorize("alice", "token", "building")
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 403
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503


@pytest.mark.parametrize("status", [408, 429, 500, 503, 504])
def test_transient_membership_keeps_original_deadline(
    membership_cloud, monkeypatch, status
):
    cloud, handler = membership_cloud
    clock = Mock(return_value=100)
    monkeypatch.setattr("sync.time.monotonic", clock)
    handler.return_value = httpx.Response(status)
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503
    handler.return_value = httpx.Response(200, json={"members": ["alice"]})
    cloud.authorize("alice", "token", "building")
    handler.return_value = httpx.Response(status)
    clock.return_value = 3699
    cloud.authorize("alice", "token", "building")
    for uid, building in (("bob", "building"), ("alice", "other")):
        with pytest.raises(HTTPException) as error:
            cloud.authorize(uid, "token", building)
        assert error.value.status_code == 503
    handler.side_effect = httpx.ConnectError("offline")
    cloud.authorize("alice", "token", "building")
    clock.return_value = 3700
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503


@pytest.mark.parametrize(
    "response",
    [
        httpx.Response(302),
        httpx.Response(400),
        httpx.Response(200),
        httpx.Response(200, json={"members": ["alice", None]}),
    ],
)
def test_unknown_membership_fails_closed(membership_cloud, response):
    cloud, handler = membership_cloud
    handler.return_value = httpx.Response(200, json={"members": ["alice"]})
    cloud.authorize("alice", "token", "building")
    handler.return_value = response
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503
    handler.return_value = httpx.Response(503)
    cloud.authorize("alice", "token", "building")
    cloud.mode = "cloud"
    with pytest.raises(HTTPException) as error:
        cloud.authorize("alice", "token", "building")
    assert error.value.status_code == 503


def test_edge_adc_uses_impersonated_id_token_and_refreshes_when_needed(
    auth_mocks, monkeypatch
):
    monkeypatch.setattr(httpx.Client, "put", Mock(return_value=httpx.Response(200)))
    cloud = Cloud()
    google.auth.default.assert_called_once()
    source, _ = google.auth.default.return_value
    impersonated_credentials.Credentials.assert_called_once_with(
        source_credentials=source, target_principal=EDGE, target_scopes=[]
    )
    impersonated_credentials.IDTokenCredentials.assert_called_once_with(
        target_credentials=impersonated_credentials.Credentials.return_value,
        target_audience=API,
        include_email=True,
    )
    service_account.IDTokenCredentials.from_service_account_file.assert_not_called()

    token = impersonated_credentials.IDTokenCredentials.return_value
    token.valid = False

    def refresh(request):
        assert isinstance(request, Request)
        token.token = "mock-id-token"
        token.valid = True

    token.refresh.side_effect = refresh
    room = {"building_id": "building", "request_id": "request"}
    assert cloud.put(room, b"{}")
    assert cloud.put(room, b"{}")
    token.refresh.assert_called_once()
    headers = httpx.Client.put.call_args.kwargs["headers"]
    assert headers["Authorization"] == "Bearer mock-id-token"


def test_local_operator_retries_same_proposal_with_edge_identity(
    auth_mocks, monkeypatch, tmp_path, caplog
):
    account = "operator@example.com"
    monkeypatch.setenv("ROOMLEGO_GCLOUD_ACCOUNT", account)
    run = Mock(
        side_effect=[
            subprocess.CalledProcessError(1, ["gcloud"], stderr=b"private details"),
            subprocess.TimeoutExpired(["gcloud"], 10),
            Mock(stdout=b"source-only"),
            Mock(stdout=b"new-source"),
        ]
    )
    monkeypatch.setattr("sync.subprocess.run", run)
    cloud = Cloud()
    token = impersonated_credentials.IDTokenCredentials.return_value
    token.valid = False

    def refresh(request):
        token.valid = True
        token.token = "edge-only"

    token.refresh.side_effect = refresh
    monkeypatch.setattr(cloud.client, "put", Mock(return_value=httpx.Response(200)))
    box = Outbox(tmp_path / "outbox.db", cloud)
    assert box.submit(proposal("first"), "digest")["sync_status"] == "PENDING_SYNC"
    box.retry()
    cloud.client.put.assert_not_called()
    assert box.auth_failed and box.counts() == (1, 0)
    assert caplog.text.count("Edge authentication failed") == 1
    assert "private details" not in caplog.text
    box.retry()
    assert not box.auth_failed and box.counts() == (0, 0)
    assert cloud.client.put.call_count == 1
    assert (
        cloud.client.put.call_args.kwargs["headers"]["Authorization"]
        == "Bearer edge-only"
    )
    assert cloud.client.put.call_args.args[0].endswith("/building/proposals/first")
    assert f"--account={account}" in run.call_args.args[0]
    source = impersonated_credentials.Credentials.call_args.kwargs["source_credentials"]
    assert source.token == "source-only"
    assert box.submit(proposal("second"), "digest")["sync_status"] == "SYNCED"
    assert run.call_count == 3
    token.valid = False
    assert box.submit(proposal("third"), "digest")["sync_status"] == "SYNCED"
    assert run.call_count == 4
    google.auth.default.assert_not_called()
    cloud.client.close()


def test_operator_requires_service_account(auth_mocks, monkeypatch):
    monkeypatch.setenv("ROOMLEGO_GCLOUD_ACCOUNT", "operator@example.com")
    monkeypatch.delenv("EDGE_SERVICE_ACCOUNT")
    with pytest.raises(ValueError, match="requires EDGE_SERVICE_ACCOUNT"):
        Cloud()
    service_account.IDTokenCredentials.from_service_account_file.assert_not_called()


def test_edge_file_fallback(auth_mocks, monkeypatch):
    monkeypatch.delenv("EDGE_SERVICE_ACCOUNT")
    monkeypatch.setenv("GOOGLE_APPLICATION_CREDENTIALS", "mock-edge.json")
    cloud = Cloud()
    factory = service_account.IDTokenCredentials.from_service_account_file
    factory.assert_called_once_with("mock-edge.json", target_audience=API)
    assert cloud.credentials is factory.return_value
    google.auth.default.assert_not_called()
    impersonated_credentials.Credentials.assert_not_called()


@pytest.mark.parametrize("mode", ["cloud", "demo"])
def test_only_production_edge_uses_edge_credentials(auth_mocks, monkeypatch, mode):
    if mode == "cloud":
        monkeypatch.setenv("DEPLOY_MODE", "cloud")
        monkeypatch.setenv("ROOMLEGO_BENCHMARK", "1")
    else:
        monkeypatch.setenv("ROOMLEGO_DEMO", "1")
    assert Cloud().credentials is None
    google.auth.default.assert_not_called()
    impersonated_credentials.Credentials.assert_not_called()
    impersonated_credentials.IDTokenCredentials.assert_not_called()
    service_account.IDTokenCredentials.from_service_account_file.assert_not_called()


def proposal(key):
    return {
        "request_id": key,
        "building_id": "building",
        "telemetry": {"cloud_json_bytes": 0},
    }


@pytest.mark.parametrize(
    "status, limit", [(409, 1), (422, 1), (401, 3), (403, 3), (404, 3)]
)
def test_persistent_rejection_is_durable_and_isolated(
    membership_cloud, tmp_path, status, limit
):
    cloud, handler = membership_cloud
    cloud.credentials = None
    path = tmp_path / "outbox.db"
    outbox = Outbox(path, cloud)
    handler.return_value = httpx.Response(status, text="private details")
    assert outbox.submit(proposal("first"), "digest")["sync_status"] == "PENDING_SYNC"
    for _ in range(4):
        outbox.retry()
    assert handler.call_count == limit
    outbox = Outbox(path, cloud)
    handler.return_value = httpx.Response(200)
    outbox.retry()
    assert outbox.submit(proposal("first"), "digest")["sync_status"] == "PENDING_SYNC"
    assert outbox.submit(proposal("second"), "digest")["sync_status"] == "SYNCED"
    assert handler.call_count == limit + 1
    assert outbox.counts() == (0, 1)
    with closing(sqlite3.connect(path)) as db:
        assert db.execute(
            "SELECT payload,synced FROM proposals WHERE id='first'"
        ).fetchone() == (handler.call_args_list[0].args[0].content, 0)
        assert db.execute("SELECT status FROM rejections").fetchone() == (status,)
    assert not outbox.requeue("second")
    assert outbox.requeue("first")
    assert outbox.counts() == (1, 0)
    outbox.retry()
    assert outbox.counts() == (0, 0)
    assert (
        handler.call_args.args[0].content == handler.call_args_list[0].args[0].content
    )


@pytest.mark.parametrize("status", [408, 425, 429, 503, 403])
def test_retry_recovers_with_original_bytes(membership_cloud, tmp_path, status):
    cloud, handler = membership_cloud
    cloud.credentials = None
    outbox = Outbox(tmp_path / "outbox.db", cloud)
    handler.side_effect = [httpx.Response(status), httpx.Response(200)]
    outbox.submit(proposal("first"), "digest")
    assert outbox.counts() == (1, 0)
    outbox.retry()
    assert outbox.counts() == (0, 0)
    first, second = handler.call_args_list
    assert first.args[0].content == second.args[0].content


def test_legacy_outbox_and_unexpected_failure(tmp_path, caplog):
    path = tmp_path / "legacy.db"
    with closing(sqlite3.connect(path)) as db, db:
        db.execute(
            "CREATE TABLE proposals (id TEXT PRIMARY KEY, digest TEXT, payload BLOB, synced INTEGER DEFAULT 0)"
        )
        db.executemany(
            "INSERT INTO proposals VALUES (?, ?, ?, ?)",
            [
                ("first", "a", b'{"a":1}', 0),
                ("second", "b", b'{"b":2}', 0),
                ("done", "c", b'{"c":3}', 1),
            ],
        )
    cloud = Mock()
    cloud.put.side_effect = [RuntimeError("private details"), True, True]
    outbox = Outbox(path, cloud)
    outbox.retry()
    assert outbox.counts() == (1, 0)
    outbox.retry()
    assert outbox.counts() == (0, 0)
    assert [call.args[1] for call in cloud.put.call_args_list] == [
        b'{"a":1}',
        b'{"b":2}',
        b'{"a":1}',
    ]
    assert "private details" not in caplog.text


def test_demo_checks_new_building_membership_with_api(membership_cloud):
    cloud, handler = membership_cloud
    cloud.demo = True
    handler.return_value = httpx.Response(200, json={"members": ["luca"]})
    cloud.authorize("luca", "demo-luca", "bldg_new")
    assert handler.call_args.args[0].url == f"{API}/v1/buildings/bldg_new"
    with pytest.raises(HTTPException) as denied:
        cloud.authorize("giovanni", "demo-giovanni", "bldg_new")
    assert denied.value.status_code == 403
    cloud.url = ""
    with pytest.raises(HTTPException) as offline:
        cloud.authorize("luca", "demo-luca", "bldg_new")
    assert offline.value.status_code == 403
