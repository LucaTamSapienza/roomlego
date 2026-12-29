#!/usr/bin/env python3
"""Add a clearly synthetic, unconfirmed classroom to the local demo API only."""

import argparse
import http.client
import json


def classroom():
    items = []

    def add(kind, x, y, w, d, h, wall="W1"):
        items.append(
            {
                "id": f"F{len(items) + 1}",
                "type": kind,
                "wall_id": wall,
                "x_m": x,
                "y_m": y,
                "w_m": w,
                "d_m": d,
                "h_m": h,
                "confidence": 0.0,
            }
        )

    add("blackboard", 3.0, 0.05, 3.8, 0.1, 1.3)
    add("projection_screen", 6.8, 0.06, 2.7, 0.12, 1.58)
    add("teacher_desk", 3.2, 1.75, 2, 0.75, 0.76, "W1")
    add("office_chair", 3.2, 1.02, 0.58, 0.58, 1.1)
    add("lectern", 5.9, 1.7, 0.63, 0.54, 1.18, "W3")
    add("bookcase_low", 0.2, 1.2, 1.8, 0.4, 0.94, "W4")
    add("plant", 8.55, 0.55, 0.44, 0.44, 1.2)
    add("trash_bin", 0.4, 7.6, 0.35, 0.35, 0.5)
    for row in range(4):
        for x in (1.35, 2.25, 3.15, 5.85, 6.75, 7.65):
            y = 3.0 + 1.23 * row
            add("student_desk", x, y, 0.8, 0.47, 0.74, "W3")
            add("chair", x, y + 0.52, 0.44, 0.44, 0.9, "W3")
    corners = [[0, 0], [9, 0], [9, 8], [0, 8]]
    return {
        "building_id": "bldg_casa_demo",
        "author_uid": "luca",
        "request_id": "req_classroom_demo_09",
        "room_id": "classroom_demo_09",
        "room_name": "Aula · esempio sintetico",
        "confirmed": False,
        "version": 0,
        "processed_on": "edge",
        "sync_status": "PENDING_SYNC",
        "geometry": {
            "estimation_mode": "assisted",
            "width_m": 9,
            "depth_m": 8,
            "area_m2": 72,
            "ceiling_height_m": 2.8,
            "walls": [
                {"id": f"W{i + 1}", "from": p, "to": corners[(i + 1) % 4]}
                for i, p in enumerate(corners)
            ],
        },
        "openings": [
            {
                "id": "D1",
                "type": "door",
                "wall_id": "W2",
                "offset_m": 1.5,
                "width_m": 1.15,
                "confirmed": False,
                "confidence": 0.0,
            }
        ]
        + [
            {
                "id": f"WIN{i + 1}",
                "type": "window",
                "wall_id": "W4",
                "offset_m": offset,
                "width_m": 1.3,
                "confirmed": False,
                "confidence": 0.0,
            }
            for i, offset in enumerate((1.3, 3.2, 5.1))
        ],
        "furniture": items,
        "telemetry": dict.fromkeys(
            (
                "input_bytes",
                "cloud_json_bytes",
                "server_decode_ms",
                "server_inference_ms",
                "server_fusion_ms",
                "server_cloud_sync_ms",
            ),
            0,
        ),
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--port", default=18880, type=int, help="porta API demo sul Mac"
    )
    args = parser.parse_args()
    room = classroom()
    api = http.client.HTTPConnection("127.0.0.1", args.port, timeout=10)
    path = f"/v1/buildings/bldg_casa_demo/proposals/{room['request_id']}"
    api.request(
        "PUT",
        path,
        json.dumps(room),
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer demo-edge",
        },
    )
    result = api.getresponse()
    api.close()
    if not 200 <= result.status < 300:
        parser.exit(1, f"Demo locale non aggiornata (HTTP {result.status}).\n")
    print("Aula sintetica disponibile in Appartamento Demo. Aggiorna come Luca.")
