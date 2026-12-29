from unittest.mock import Mock

import firebase_admin
import google.auth
import httpx
import pytest
from fastapi import HTTPException
from google.auth import impersonated_credentials
from google.auth.transport.requests import Request
from google.oauth2 import service_account

from sync import Cloud

API = "https://api.example"
EDGE = "edge@test-project.iam.gserviceaccount.com"


@pytest.fixture
def auth_mocks(monkeypatch):
    monkeypatch.delenv("ROOMLEGO_DEMO", raising=False)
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
    monkeypatch.setattr(httpx.Client, "put", Mock(return_value=httpx.Response(200)))


@pytest.fixture
def membership_cloud(auth_mocks):
    cloud = Cloud()
    cloud.client.close()
    handler = Mock()
    with httpx.Client(transport=httpx.MockTransport(handler), timeout=3) as client:
        cloud.client = client
        yield cloud, handler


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
    "denial", [httpx.Response(403), httpx.Response(200, json={"members": []})]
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


def test_edge_adc_uses_impersonated_id_token_and_refreshes_when_needed(auth_mocks):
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
