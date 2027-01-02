import os
from functools import lru_cache
from threading import Lock
from typing import Annotated
from uuid import NAMESPACE_URL, uuid5

import firebase_admin
import requests
from fastapi import Depends, FastAPI, HTTPException, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from firebase_admin import auth, exceptions
from google.auth.exceptions import GoogleAuthError
from google.auth.transport.requests import Request as GoogleRequest
from google.oauth2 import id_token
from layout import validate_layout
from models import (
    BuildingCreate,
    Confirmation,
    Id,
    LayoutUpdate,
    RoomChange,
    RoomFloorplan,
)
from store import Firestore, SQLite

app = FastAPI(title="roomlego-api")
bearer = HTTPBearer(auto_error=False)
firebase_lock = Lock()
demo = os.getenv("ROOMLEGO_DEMO") == "1" and not os.getenv("K_SERVICE")
demo_users = {
    "demo-luca": "luca",
    "demo-giovanni": "giovanni",
    "demo-outsider": "outsider",
}


@lru_cache
def storage():
    if demo:
        return SQLite(os.getenv("ROOMLEGO_DB_PATH", "/data/roomlego.db"))
    return Firestore(os.environ["GOOGLE_CLOUD_PROJECT"])


def firebase_app():
    with firebase_lock:
        try:
            return firebase_admin.get_app()
        except ValueError:
            return firebase_admin.initialize_app(
                options={"projectId": os.environ["GOOGLE_CLOUD_PROJECT"]}
            )


def token(
    request: Request,
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)],
):
    if not demo and request.url.scheme != "https":
        raise HTTPException(403, "HTTPS richiesto")
    if not credentials:
        raise HTTPException(401, "Bearer richiesto")
    return credentials.credentials


def user(value: str = Depends(token)):
    if demo and value in demo_users:
        return demo_users[value]
    if (
        not demo
        and not value.startswith("demo-")
        and os.getenv("GOOGLE_CLOUD_PROJECT")
        and not os.getenv("FIREBASE_AUTH_EMULATOR_HOST")
    ):
        try:
            return auth.verify_id_token(value, app=firebase_app())["uid"]
        except (ValueError, auth.InvalidIdTokenError):
            pass
        except (GoogleAuthError, requests.RequestException, exceptions.FirebaseError):
            raise HTTPException(503, "Verifica Firebase indisponibile")
    raise HTTPException(401, "Token utente non valido")


def edge(value: str = Depends(token)):
    if demo and value == "demo-edge":
        return
    audience = os.getenv("EDGE_TOKEN_AUDIENCE", "")
    email = os.getenv("EDGE_SERVICE_ACCOUNT")
    subject = os.getenv("EDGE_SERVICE_ACCOUNT_ID")
    if (
        not demo
        and not value.startswith("demo-")
        and audience.startswith("https://")
        and email
        and subject
    ):
        try:
            claims = id_token.verify_oauth2_token(
                value, GoogleRequest(), audience=audience
            )
            if (
                claims.get("email") == email
                and claims.get("email_verified") is True
                and claims.get("sub") == subject
            ):
                return
        except (ValueError, GoogleAuthError):
            pass
    raise HTTPException(401, "Token Edge non valido")


def require_member(data, uid):
    if not data or uid not in data["members"]:
        raise HTTPException(403, "Accesso negato")


@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/v1/buildings")
def buildings(uid: str = Depends(user)):
    return {"buildings": storage().list_buildings(uid)}


@app.post("/v1/buildings")
def create_building(body: BuildingCreate, uid: str = Depends(user)):
    # The same request after a lost response must return the original building.
    key = uuid5(NAMESPACE_URL, f"roomlego/building/{uid}/{body.request_id}")
    building = {"building_id": f"bldg_{key.hex}", "name": body.name, "members": [uid]}
    saved = storage().create_building(building)
    if saved != building:
        raise HTTPException(409, "Richiesta di creazione già utilizzata")
    return saved


@app.get("/v1/buildings/{b}")
def building(b: Id, uid: str = Depends(user)):
    def read(data):
        require_member(data, uid)
        rooms = data["rooms"].values()
        return {
            "building_id": b,
            "name": data["name"],
            "members": data["members"],
            "rooms": [room for room in rooms if not room.get("trashed")],
            "trash": [
                room
                for room in rooms
                if room.get("trashed") and room["author_uid"] == uid
            ],
            "layout": data["layout"],
        }

    return storage().run(b, read)


@app.put("/v1/buildings/{b}/proposals/{request_id}", dependencies=[Depends(edge)])
def propose(b: Id, request_id: Id, room: RoomFloorplan):
    if room.building_id != b or room.request_id != request_id:
        raise HTTPException(422, "Identificatori incoerenti")
    if (
        room.confirmed
        or room.version != 0
        or room.processed_on != "edge"
        or room.revision
    ):
        raise HTTPException(422, "Proposta non valida")
    proposal = room.model_dump(by_alias=True, exclude_unset=True)
    proposal["sync_status"] = "SYNCED"

    def save(data):
        require_member(data, room.author_uid)
        original = data["proposals"].get(request_id)
        if original:
            if original != dict(proposal, telemetry=original["telemetry"]):
                raise HTTPException(409, "request_id già utilizzato")
            return original
        if room.room_id in data["rooms"]:
            raise HTTPException(409, "room_id già utilizzato")
        data["proposals"][request_id] = proposal
        data["rooms"][room.room_id] = proposal
        return proposal

    return storage().run(
        b, save, write=True, room_id=room.room_id, request_id=request_id
    )


@app.post("/v1/buildings/{b}/rooms/{r}/confirm")
def confirm(b: Id, r: Id, body: Confirmation, uid: str = Depends(user)):
    room = body.room

    def publish(data):
        require_member(data, uid)
        current = data["rooms"].get(r)
        if not current:
            raise HTTPException(404, "Stanza assente")
        if current["author_uid"] != uid or room.author_uid != uid:
            raise HTTPException(403, "Solo l'autore può confermare")
        if (
            current["version"] != body.base_version
            or current["confirmed"]
            or current.get("trashed")
            or room.revision != current.get("revision", 0)
        ):
            raise HTTPException(409, "Versione stanza in conflitto")
        if (
            room.building_id != b
            or room.room_id != r
            or room.request_id != current["request_id"]
        ):
            raise HTTPException(422, "Identificatori incoerenti")
        if room.version != body.base_version:
            raise HTTPException(409, "Versione stanza in conflitto")
        if room.sync_status != "SYNCED":
            raise HTTPException(422, "Proposta non sincronizzata")
        try:
            room.check_confirmation_geometry()
        except ValueError as error:
            raise HTTPException(422, str(error)) from error
        confirmed = room.model_dump(by_alias=True, exclude_unset=True)
        confirmed.update(
            confirmed=True,
            version=1,
            telemetry=current["telemetry"],
            processed_on=current["processed_on"],
        )
        data["rooms"][r] = confirmed
        return confirmed

    return storage().run(b, publish, write=True, room_id=r)


@app.patch("/v1/buildings/{b}/rooms/{r}")
def change_room(b: Id, r: Id, body: RoomChange, uid: str = Depends(user)):
    def change(data):
        require_member(data, uid)
        current = data["rooms"].get(r)
        if not current:
            raise HTTPException(404, "Stanza assente")
        if current["author_uid"] != uid:
            raise HTTPException(403, "Solo l’autore può gestire la stanza")
        if (
            current["request_id"] != body.request_id
            or current["version"] != body.base_version
            or current.get("revision", 0) != body.base_revision
            or bool(current.get("trashed")) != (body.action == "restore")
        ):
            raise HTTPException(409, "Aggiorna la stanza prima di riprovare")

        # Geometry v1 is immutable. Manage the live copy, never the Edge receipt.
        room = dict(current, revision=body.base_revision + 1)
        cleared = None
        if body.action == "rename":
            if not current["confirmed"]:
                raise HTTPException(422, "Rinomina la proposta alla conferma")
            room["room_name"] = body.room_name
        elif body.action == "restore":
            room.pop("trashed")
        else:
            layout = data["layout"]
            placed = layout and any(p["room_id"] == r for p in layout["rooms"])
            if placed:
                if (
                    len(layout["rooms"]) != 1
                    or layout["connections"]
                    or body.clear_layout_version != layout["version"]
                ):
                    raise HTTPException(409, "Stanza in uso nella planimetria")
                cleared = dict(
                    layout, rooms=[], total_area_m2=0, version=layout["version"] + 1
                )
                cleared.pop("entrance", None)
                data["layout"] = cleared
            elif body.clear_layout_version is not None:
                raise HTTPException(409, "Planimetria cambiata")
            room["trashed"] = True
        data["rooms"][r] = room
        return {"room": room, "cleared_layout": cleared}

    return storage().run(b, change, write=True, room_id=r)


@app.put("/v1/buildings/{b}/layout")
def update_layout(b: Id, body: LayoutUpdate, uid: str = Depends(user)):
    layout = body.layout

    def save(data):
        require_member(data, uid)
        version = data["layout"]["version"] if data["layout"] else 0
        if version != body.base_layout_version:
            raise HTTPException(409, "Versione layout in conflitto")
        if (
            layout.building_id != b
            or layout.members != data["members"]
            or layout.name != data["name"]
        ):
            raise HTTPException(422, "Dati edificio incoerenti")
        ids = [p.room_id for p in layout.rooms]
        if len(set(ids)) != len(ids):
            raise HTTPException(422, "Stanza duplicata")
        rooms = {
            key: RoomFloorplan.model_validate(data["rooms"][key])
            for key in ids
            if key in data["rooms"] and not data["rooms"][key].get("trashed")
        }
        validate_layout(layout, rooms)
        result = layout.model_dump(exclude_none=True)
        result["version"] = version + 1
        data["layout"] = result
        return result

    return storage().run(b, save, write=True)
