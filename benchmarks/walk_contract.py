"""Run the actual building API's JSON and confirmation geometry checks offline."""

import importlib.util
import json
from functools import cache
from pathlib import Path


@cache
def plan_type():
    # The two services both have a models.py. Do not mask the Vision detector.
    path = Path(__file__).resolve().parents[1] / "edge-cloud/api/models.py"
    spec = importlib.util.spec_from_file_location("building_models", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.RoomFloorplan


def valid(geometry, openings, furniture):
    data = {
        "request_id": "local",
        "room_id": "room_local",
        "building_id": "synthetic",
        "room_name": "Trial",
        "author_uid": "trial",
        "confirmed": False,
        "version": 0,
        "processed_on": "edge",
        "sync_status": "SYNCED",
        "geometry": geometry,
        "openings": openings,
        "furniture": furniture,
        "telemetry": {
            "input_bytes": 0,
            "cloud_json_bytes": 0,
            "server_decode_ms": 0,
            "server_inference_ms": 0,
            "server_fusion_ms": 0,
            "server_cloud_sync_ms": 0,
        },
    }
    try:
        plan_type().model_validate_json(
            json.dumps(data, allow_nan=False)
        ).check_confirmation_geometry()
    except ValueError:
        return False
    return True
