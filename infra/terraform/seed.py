"""Create the first building for two existing Firebase Auth users."""

import argparse
import re

from google.api_core.exceptions import AlreadyExists
from google.cloud import firestore


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True)
    parser.add_argument("--building", default="bldg_casa_demo")
    parser.add_argument("--name", default="Appartamento Demo")
    parser.add_argument("--members", nargs=2, required=True, metavar=("UID1", "UID2"))
    args = parser.parse_args()
    if not re.fullmatch(r"[a-zA-Z0-9_-]{1,100}", args.building) or (
        args.building.startswith("__") and args.building.endswith("__")
    ):
        parser.error("ID edificio non valido")
    if not args.name.strip() or len(args.name) > 128:
        parser.error("Nome edificio non valido")
    if len(set(args.members)) != 2 or any(
        not uid.strip() or len(uid) > 128 for uid in args.members
    ):
        parser.error("Servono due UID distinti e validi")

    building = {
        "building_id": args.building,
        "name": args.name,
        "members": args.members,
        "layout": None,
    }
    client = firestore.Client(project=args.project)
    doc = client.collection("buildings").document(args.building)
    try:
        doc.create(building)
    except AlreadyExists:
        current = doc.get().to_dict()
        if not current or any(
            current.get(field) != building[field]
            for field in ("building_id", "name", "members")
        ):
            parser.error("Edificio già presente con dati diversi. Nessuna modifica.")
        print("Edificio già presente. Nessuna modifica.")
    else:
        print("Edificio creato.")


if __name__ == "__main__":
    main()
