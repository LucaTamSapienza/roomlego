import json
import logging
import os
import sqlite3
import subprocess
import time
from contextlib import closing
from threading import Lock
from urllib.parse import urlsplit

import httpx
from fastapi import HTTPException
from google.auth.exceptions import GoogleAuthError, RefreshError

MAX_REJECTIONS = 3
logger = logging.getLogger(__name__)


class Rejected(Exception):
    """A PUT returned a client error that needs operator attention."""

    def __init__(self, status):
        self.status = status


def gcloud_source(account):
    """Use one explicitly selected local operator only to call IAM generateIdToken."""
    from google.oauth2.credentials import Credentials

    try:
        result = subprocess.run(
            ["gcloud", "auth", "print-access-token", f"--account={account}", "--quiet"],
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            timeout=10,
            check=True,
        )
        token = result.stdout.decode("ascii").strip()
    except (OSError, UnicodeError, subprocess.SubprocessError):
        raise RefreshError("Local gcloud login unavailable") from None
    if not token or any(char.isspace() for char in token):
        raise RefreshError("Invalid gcloud response")
    return Credentials(token=token)


def edge_credentials(audience, operator=None):
    principal = os.getenv("EDGE_SERVICE_ACCOUNT")
    if operator and not principal:
        raise ValueError("ROOMLEGO_GCLOUD_ACCOUNT requires EDGE_SERVICE_ACCOUNT")
    if principal:
        import google.auth
        from google.auth import impersonated_credentials

        if operator:
            source = gcloud_source(operator)
        else:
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
        self.operator = None
        if not self.demo:
            import firebase_admin

            if os.getenv("FIREBASE_AUTH_EMULATOR_HOST"):
                raise ValueError("Firebase emulator disabled")
            project = os.environ["FIREBASE_PROJECT_ID"]
            self.firebase = firebase_admin.initialize_app(
                options={"projectId": project, "httpTimeout": 3}
            )
            if self.mode == "edge":
                self.operator = os.getenv("ROOMLEGO_GCLOUD_ACCOUNT")
                if not self.operator:
                    self.credentials = edge_credentials(self.url)
                elif not os.getenv("EDGE_SERVICE_ACCOUNT"):
                    raise ValueError(
                        "ROOMLEGO_GCLOUD_ACCOUNT requires EDGE_SERVICE_ACCOUNT"
                    )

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
        except (auth.InvalidIdTokenError, ValueError):
            raise HTTPException(401) from None
        except (FirebaseError, GoogleAuthError, OSError):
            raise HTTPException(503) from None

    def authorize(self, uid, token, building):
        # Only the pre-seeded demo apartment has fixed offline membership.
        if self.demo and (building == "bldg_casa_demo" or not self.url):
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
        except httpx.RequestError:
            response = None
        if (
            response is None
            or response.status_code in (408, 429)
            or response.is_server_error
        ):
            if self.mode == "edge" and self.members.get(key, 0) > time.monotonic():
                return
            raise HTTPException(503) from None
        if response.status_code in (401, 403, 404):
            self.members.pop(key, None)
            raise HTTPException(403)
        if response.status_code != 200:
            raise HTTPException(503)
        try:
            members = response.json()["members"]
        except (ValueError, KeyError, TypeError):
            raise HTTPException(503) from None
        if not isinstance(members, list) or not all(
            isinstance(m, str) for m in members
        ):
            raise HTTPException(503)
        if uid not in members:
            self.members.pop(key, None)
            raise HTTPException(403)
        if self.mode == "edge":
            self.members[key] = time.monotonic() + 3600

    def put(self, room, payload):
        if not self.url:
            return False
        token = "demo-edge"
        # Ask the CLI for fresh source credentials only when renewing the Edge
        # identity. A failed login must leave the proposal in the retry queue.
        if self.operator and not (self.credentials and self.credentials.valid):
            self.credentials = edge_credentials(self.url, self.operator)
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
        if result.is_client_error and result.status_code not in (408, 425, 429):
            if result.status_code == 401 and self.credentials:
                self.credentials.token = None
            raise Rejected(result.status_code)
        return result.is_success


def encode(room):
    return json.dumps(room, separators=(",", ":"), ensure_ascii=False).encode()


class Outbox:
    def __init__(self, path, cloud):
        self.path = path
        self.cloud = cloud
        self.auth_failed = False
        self.lock = Lock()
        with closing(sqlite3.connect(path)) as db, db:
            db.execute(
                "CREATE TABLE IF NOT EXISTS proposals (id TEXT PRIMARY KEY, digest TEXT, payload BLOB, synced INTEGER DEFAULT 0)"
            )
            db.execute(
                """CREATE TABLE IF NOT EXISTS rejections (
                    id TEXT PRIMARY KEY, status INTEGER NOT NULL, attempts INTEGER NOT NULL
                )"""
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
            payload, synced, attempts = db.execute(
                """SELECT payload, synced, COALESCE(attempts, 0)
                   FROM proposals LEFT JOIN rejections USING (id) WHERE id=?""",
                (key,),
            ).fetchone()
            if synced:
                return True
            if attempts >= MAX_REJECTIONS:
                return False
            try:
                delivered = self.cloud.put(json.loads(payload), payload)
                self.auth_failed = False
                if not delivered:
                    return False
            except Rejected as error:
                self.auth_failed = False
                # Credentials or permissions can recover. A conflict or invalid
                # payload cannot be fixed by replaying the same bytes.
                attempts = (
                    attempts + 1 if error.status in (401, 403, 404) else MAX_REJECTIONS
                )
                db.execute(
                    "INSERT OR REPLACE INTO rejections VALUES (?, ?, ?)",
                    (key, error.status, attempts),
                )
                return False
            except GoogleAuthError:
                if not self.auth_failed:
                    logger.warning(
                        "Edge authentication failed, check operator login. Proposal queued."
                    )
                self.auth_failed = True
                return False
            except httpx.HTTPError:
                return False
            except Exception:  # noqa: BLE001 - isolate SDK failures from the durable queue
                logger.warning("Outbox delivery failed, retaining proposal")
                return False
            db.execute("UPDATE proposals SET synced=1 WHERE id=?", (key,))
            db.execute("DELETE FROM rejections WHERE id=?", (key,))
            return True

    def requeue(self, key):
        """Local operator recovery after correcting the cause of a rejection."""
        with self.lock, closing(sqlite3.connect(self.path)) as db, db:
            return (
                db.execute(
                    "DELETE FROM rejections WHERE id=? AND attempts >= ?",
                    (key, MAX_REJECTIONS),
                ).rowcount
                == 1
            )

    def counts(self):
        with closing(sqlite3.connect(self.path)) as db:
            pending, rejected = db.execute(
                """SELECT COUNT(*), COUNT(CASE WHEN attempts >= ? THEN 1 END)
                   FROM proposals LEFT JOIN rejections USING (id) WHERE synced=0""",
                (MAX_REJECTIONS,),
            ).fetchone()
        return pending - rejected, rejected

    def retry(self):
        with closing(sqlite3.connect(self.path)) as db:
            keys = db.execute(
                """SELECT id FROM proposals LEFT JOIN rejections USING (id)
                   WHERE synced=0 AND COALESCE(attempts, 0) < ? ORDER BY proposals.rowid""",
                (MAX_REJECTIONS,),
            ).fetchall()
        for (key,) in keys:
            try:
                self.send(key)
            except Exception:  # noqa: BLE001 - a single unreadable row must not block others
                # Keep the row for recovery and avoid logging payloads or credentials.
                logger.warning("Outbox row unavailable, retrying later")
