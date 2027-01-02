import json
import sqlite3
from contextlib import closing
from pathlib import Path

from google.cloud import firestore

DEMO = {
    "building_id": "bldg_casa_demo",
    "name": "Appartamento Demo",
    "members": ["luca", "giovanni"],
}


class SQLite:
    def __init__(self, path):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with closing(sqlite3.connect(self.path)) as db, db:
            db.execute(
                "CREATE TABLE IF NOT EXISTS buildings (id TEXT PRIMARY KEY, data TEXT NOT NULL)"
            )
            data = dict(DEMO, layout=None, rooms={}, proposals={})
            db.execute(
                "INSERT OR IGNORE INTO buildings VALUES (?, ?)",
                (DEMO["building_id"], json.dumps(data)),
            )

    def create_building(self, building):
        key = building["building_id"]
        data = dict(building, layout=None, rooms={}, proposals={})
        with closing(sqlite3.connect(self.path)) as db, db:
            db.execute(
                "INSERT OR IGNORE INTO buildings VALUES (?, ?)", (key, json.dumps(data))
            )
            row = db.execute(
                "SELECT data FROM buildings WHERE id = ?", (key,)
            ).fetchone()
            stored = json.loads(row[0])
            return {k: stored[k] for k in DEMO}

    def list_buildings(self, uid):
        with closing(sqlite3.connect(self.path)) as db:
            buildings = [
                json.loads(row[0]) for row in db.execute("SELECT data FROM buildings")
            ]
        return [{k: b[k] for k in DEMO} for b in buildings if uid in b["members"]]

    def run(
        self, building_id, operation, *, write=False, room_id=None, request_id=None
    ):
        with closing(sqlite3.connect(self.path)) as db, db:
            db.execute("BEGIN IMMEDIATE" if write else "BEGIN")
            row = db.execute(
                "SELECT data FROM buildings WHERE id = ?", (building_id,)
            ).fetchone()
            data = json.loads(row[0]) if row else None
            result = operation(data)
            if write:
                db.execute(
                    "UPDATE buildings SET data = ? WHERE id = ?",
                    (json.dumps(data), building_id),
                )
            return result


class Firestore:
    def __init__(self, project):
        self.client = firestore.Client(project=project)
        self.buildings = self.client.collection("buildings")

    def create_building(self, building):
        ref = self.buildings.document(building["building_id"])

        @firestore.transactional
        def create(tx):
            stored = ref.get(transaction=tx).to_dict()
            if stored is not None:
                return {k: stored[k] for k in DEMO}
            tx.create(ref, dict(building, layout=None))
            return building

        return create(self.client.transaction())

    def list_buildings(self, uid):
        query = self.buildings.where(
            filter=firestore.FieldFilter("members", "array_contains", uid)
        )
        return [snapshot.to_dict() for snapshot in query.select(list(DEMO)).stream()]

    def run(
        self, building_id, operation, *, write=False, room_id=None, request_id=None
    ):
        ref = self.buildings.document(building_id)

        @firestore.transactional
        def apply(tx):
            data = ref.get(transaction=tx).to_dict()
            if data is None:
                return operation(None)
            data.setdefault("layout", None)
            data["rooms"] = {}
            data["proposals"] = {}
            for collection, key in (("rooms", room_id), ("proposals", request_id)):
                if key:
                    snapshot = (
                        ref.collection(collection).document(key).get(transaction=tx)
                    )
                    if snapshot.exists:
                        data[collection][key] = snapshot.to_dict()
            if not room_id:
                snapshots = ref.collection("rooms").stream(transaction=tx)
                data["rooms"] = {s.id: s.to_dict() for s in snapshots}
            before = {name: data[name].copy() for name in ("rooms", "proposals")}
            old_layout = data["layout"]
            result = operation(data)
            if write:
                for name, previous in before.items():
                    for key, value in data[name].items():
                        if previous.get(key) != value:
                            tx.set(ref.collection(name).document(key), value)
                if old_layout != data["layout"]:
                    tx.update(ref, {"layout": data["layout"]})
            return result

        return apply(self.client.transaction(read_only=not write))
