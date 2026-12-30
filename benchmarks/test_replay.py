"""Exercise replay with synthetic payloads and no network."""

import csv
import io
import json
import unittest
from unittest.mock import patch

try:
    import replay
except ModuleNotFoundError as exc:
    if exc.name not in {"cv2", "numpy", "httpx"}:
        raise
    replay = None


@unittest.skipIf(replay is None, "Richiede le dipendenze del replay")
class ReplayTests(unittest.TestCase):
    def test_fingerprint_includes_calibration_when_present(self):
        meta = {"frames": []}
        calibration = {"x_m": 1.0, "y_m": 1.3, "camera_height_m": 1.50}
        old = replay.fingerprint(meta, [])
        timed = replay.fingerprint(dict(meta, closure_deg=3, calibration=None), [])
        adjusted = replay.fingerprint(dict(meta, calibration=calibration), [])
        self.assertEqual(timed, old)
        self.assertNotEqual(adjusted, old)
        self.assertNotEqual(
            adjusted,
            replay.fingerprint(dict(meta, calibration=dict(calibration, x_m=1.1)), []),
        )

    def test_rotated_requests_and_single_fingerprint(self):
        targets = [
            (name, "https://example.invalid")
            for name in ("edge", "cloud_raw", "cloud_resized")
        ]
        meta = {"request_id": "burst", "frames": [{"filename": "test.jpg"}]}
        meta.update(closure_deg=2.3, closure_partial=True)
        raw = [("files", ("test.jpg", b"sample", "image/jpeg"))]
        out = io.StringIO()
        with (
            patch.object(
                replay, "fingerprint", wraps=replay.fingerprint
            ) as fingerprint,
            patch.object(replay.httpx, "Client") as factory,
        ):
            clients = []

            def new_client(**kwargs):
                client = unittest.mock.MagicMock()
                clients.append(client)
                sender = client.__enter__.return_value
                sender.build_request.return_value.read.return_value = b"multipart"
                response = sender.send.return_value
                response.status_code = 200
                response.content = b"result"
                response.headers = {
                    "X-RoomLego-Auth-Ms": "12.5",
                    "X-RoomLego-First-Inference": "0",
                    "X-RoomLego-Backend": "yolo",
                }

                def result():
                    manifest = sender.build_request.call_args.kwargs["data"]["metadata"]
                    self.assertNotIn("closure_deg", json.loads(manifest))
                    self.assertNotIn("closure_partial", json.loads(manifest))
                    return {
                        "request_id": json.loads(manifest)["request_id"],
                        "processed_on": "edge"
                        if len(clients) in (1, 6, 8)
                        else "cloud",
                        "telemetry": {
                            "cloud_json_bytes": 0,
                            "input_bytes": 9,
                            "server_decode_ms": 1,
                            "server_inference_ms": 2,
                            "server_fusion_ms": 3,
                            "server_cloud_sync_ms": 0,
                        },
                    }

                response.json.side_effect = result
                return client

            factory.side_effect = new_client
            replay.replay(out, targets, 3, {}, meta, raw, raw, "wifi", None, "unknown")
        fingerprint.assert_called_once_with(meta, raw)
        self.assertEqual(factory.call_count, 9)
        for client in clients:
            client.__enter__.return_value.send.assert_called_once()
            client.__exit__.assert_called_once()
        out.seek(0)
        rows = list(csv.DictReader(out))
        self.assertEqual(
            [row["target"] for row in rows],
            [
                "edge",
                "cloud_raw",
                "cloud_resized",
                "cloud_raw",
                "cloud_resized",
                "edge",
                "cloud_resized",
                "edge",
                "cloud_raw",
            ],
        )
        self.assertEqual(len({row["capture_sha256"] for row in rows}), 1)
        self.assertEqual(len({row["session_id"] for row in rows}), 1)
        for row in rows:
            self.assertEqual(row["status"], "200")
            self.assertEqual(row["auth_ms"], "12.5")
            if row["target"] == "edge":
                self.assertEqual(row["wan_body_bytes"], "")
            if row["target"] == "cloud_resized":
                self.assertEqual(row["resize_ms"], "")
