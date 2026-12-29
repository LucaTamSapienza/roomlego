import json
import os
import sqlite3
import time
from contextlib import closing
from threading import Lock
from urllib.parse import urlsplit

import httpx
from fastapi import HTTPException
from google.auth.exceptions import GoogleAuthError


def edge_credentials(audience):
    principal = os.getenv("EDGE_SERVICE_ACCOUNT")
    if principal:
        import google.auth
        from google.auth import impersonated_credentials

        source, _ = google.auth.default()
        target = impersonated_credentials.Credentials(
            source_credentials=source, target_principal=principal, target_scopes=[]
        )
        return impersonated_credentials.IDTokenCredentials(
            target_credentials=target, target_audience=audience, include_email=True
        )

    from google.oauth2.service_account import IDTokenCredentials

    return IDTokenCredentials.from_service_account_file(
        os.environ["GOOGLE_APPLICATION_CREDENTIALS"], target_audience=audience
    )


class Cloud:
    def __init__(self):
        self.demo = os.getenv("ROOMLEGO_DEMO") == "1"
        self.mode = os.getenv("DEPLOY_MODE", "edge")
        self.benchmark = os.getenv("ROOMLEGO_BENCHMARK") == "1"
        self.url = os.getenv("CLOUD_API_URL", "").rstrip("/")
        url = urlsplit(self.url)
        if self.mode not in ("edge", "cloud") or (
            self.mode == "cloud" and not self.benchmark
        ):
            raise ValueError("Invalid deployment mode")
        if self.url and (
            not url.hostname
            or url.username
            or url.path
            or url.query
            or url.fragment
            or url.scheme not in (("http", "https") if self.demo else ("https",))
        ):
            raise ValueError("Invalid CLOUD_API_URL")
        if not self.demo and not self.url:
            raise ValueError("CLOUD_API_URL required")
        self.client = httpx.Client(timeout=3, trust_env=False)
        self.members = {}
        self.credentials = None
        if not self.demo:
            import firebase_admin

            if os.getenv("FIREBASE_AUTH_EMULATOR_HOST"):
                raise ValueError("Firebase emulator disabled")
            project = os.environ["FIREBASE_PROJECT_ID"]
            self.firebase = firebase_admin.initialize_app(
                options={"projectId": project, "httpTimeout": 3}
            )
            if self.mode == "edge":
                self.credentials = edge_credentials(self.url)

    def verify(self, token):
        if self.demo:
            if token in ("demo-luca", "demo-giovanni", "demo-outsider"):
                return token[5:]
            raise HTTPException(401)
        from firebase_admin import auth
        from firebase_admin.exceptions import FirebaseError

        if token.startswith("demo-"):
            raise HTTPException(401)
        try:
            return auth.verify_id_token(token, app=self.firebase)["uid"]
        except (FirebaseError, ValueError, GoogleAuthError):
            raise HTTPException(401) from None

    def authorize(self, uid, token, building):
        if self.demo:
            if building != "bldg_casa_demo" or uid not in ("luca", "giovanni"):
                raise HTTPException(403)
            return
        key = uid, building
        try:
            response = self.client.get(
                f"{self.url}/v1/buildings/{building}",
                headers={"Authorization": f"Bearer {token}"},
                timeout=httpx.Timeout(3, read=15),
            )
        except httpx.TransportError:
            if self.mode == "edge" and self.members.get(key, 0) > time.monotonic():
                return
            raise HTTPException(503) from None
        self.members.pop(key, None)
        if response.status_code != 200:
            raise HTTPException(403)
        try:
            members = response.json()["members"]
        except (ValueError, KeyError, TypeError):
            raise HTTPException(503) from None
        if not isinstance(members, list) or uid not in members:
            raise HTTPException(403)
        self.members[key] = time.monotonic() + 3600

    def put(self, room, payload):
        if not self.url:
            return False
        token = "demo-edge"
        if self.credentials:
            from google.auth.transport.requests import Request

            if not self.credentials.valid:
                self.credentials.refresh(Request())
            token = self.credentials.token
        path = f"/v1/buildings/{room['building_id']}/proposals/{room['request_id']}"
        result = self.client.put(
            self.url + path,
            content=payload,
            headers={
                "Authorization": f"Bearer {token}",
                "Content-Type": "application/json",
            },
        )
        return result.is_success


def encode(room):
    return json.dumps(room, separators=(",", ":"), ensure_ascii=False).encode()


class Outbox:
    def __init__(self, path, cloud):
        self.path = path
        self.cloud = cloud
        self.lock = Lock()
        with closing(sqlite3.connect(path)) as db, db:
            db.execute(
                "CREATE TABLE IF NOT EXISTS proposals (id TEXT PRIMARY KEY, digest TEXT, payload BLOB, synced INTEGER DEFAULT 0)"
            )

    def submit(self, room, digest):
        key = room["request_id"]
        room["sync_status"] = "SYNCED"
        telemetry = room["telemetry"]
        while telemetry["cloud_json_bytes"] != len(encode(room)):
            telemetry["cloud_json_bytes"] = len(encode(room))
        with closing(sqlite3.connect(self.path)) as db, db:
            db.execute(
                "INSERT OR IGNORE INTO proposals(id,digest,payload) VALUES(?,?,?)",
                (key, digest, encode(room)),
            )
            saved, payload = db.execute(
                "SELECT digest,payload FROM proposals WHERE id=?", (key,)
            ).fetchone()
            if saved != digest:
                raise HTTPException(409)
        start = time.monotonic()
        result = json.loads(payload)
        if not self.send(key):
            result["sync_status"] = "PENDING_SYNC"
        result["telemetry"]["server_cloud_sync_ms"] = round(
            (time.monotonic() - start) * 1000, 3
        )
        return result

    def send(self, key):
        with self.lock, closing(sqlite3.connect(self.path)) as db, db:
            payload, synced = db.execute(
                "SELECT payload,synced FROM proposals WHERE id=?", (key,)
            ).fetchone()
            if synced:
                return True
            try:
                if not self.cloud.put(json.loads(payload), payload):
                    return False
            except (httpx.HTTPError, GoogleAuthError):
                # The durable payload is retried after network or credential failures.
                return False
            db.execute("UPDATE proposals SET synced=1 WHERE id=?", (key,))
            return True

    def retry(self):
        with closing(sqlite3.connect(self.path)) as db:
            keys = db.execute("SELECT id FROM proposals WHERE synced=0").fetchall()
        for (key,) in keys:
            self.send(key)
