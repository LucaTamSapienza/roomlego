"""Reconstruct local panoramas through the real multipart route in a fresh demo."""

import argparse
import json
import os
import tempfile
from pathlib import Path
from time import perf_counter
from unittest.mock import patch

import numpy as np
import sweep
from app import app
from compare_quality import indicators
from fastapi.testclient import TestClient
from heading import difference


def run(client, folder, drift, scene):
    meta = json.loads((folder / "metadata.json").read_text())
    truth = [f["azimuth_deg"] for f in meta["frames"]]
    if len(truth) != 16:
        raise ValueError("Expected 16 frames")
    files = []
    for i, frame in enumerate(meta["frames"]):
        frame["azimuth_deg"] = (truth[i] + drift * i / 15) % 360
        name = f"f{i}.jpg"
        files.append(("files", (name, (folder / name).read_bytes(), "image/jpeg")))
    meta["request_id"] = f"sweep_{scene}_{drift}"
    meta["building_id"] = "bldg_casa_demo"
    meta["room_name"] = "Synthetic"
    result = {}
    original = sweep.guided

    def observe(*args):
        frames, mode = original(*args)
        result["source"] = mode
        result["yaw_mae"] = round(
            float(np.mean(abs(difference([f.azimuth_deg for f in frames], truth)))), 3
        )
        return frames, mode

    start = perf_counter()
    with patch.object(sweep, "guided", side_effect=observe):
        response = client.post(
            "/v1/reconstruct",
            data={"metadata": json.dumps(meta)},
            files=files,
            headers={"Authorization": "Bearer demo-luca"},
        )
    room = response.raise_for_status().json()
    return dict(
        scene=scene,
        drift=drift,
        http=response.status_code,
        elapsed_s=round(perf_counter() - start, 3),
        **result,
        openings=len(room["openings"]),
        **indicators(room["furniture"], room.get("review", {})),
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("panorama", nargs="+", type=Path)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        os.environ.update(
            ROOMLEGO_DEMO="1",
            DEPLOY_MODE="edge",
            VISION_BACKEND="yolo",
            ROOMLEGO_QUALITY="1",
            OUTBOX_PATH=f"{tmp}/outbox.db",
            CLOUD_API_URL="http://127.0.0.1:1",
            HF_HUB_OFFLINE="1",
            YOLO_OFFLINE="true",
        )
        with (
            TestClient(app) as client,
            patch.object(app.state.cloud, "put", return_value=True),
        ):
            for i, folder in enumerate(args.panorama):
                for drift in (12, 0):
                    print(json.dumps(run(client, folder, drift, i)), flush=True)
