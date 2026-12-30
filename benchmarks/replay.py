"""Replay a consented, person-free burst. No image, token, or response body in CSV."""

import argparse
import csv
import getpass
import hashlib
import ipaddress
import json
import time
from datetime import UTC, datetime
from pathlib import Path
from urllib.parse import urlsplit
from uuid import uuid4

import cv2
import httpx
import numpy as np
from matching import offsets, quality

LIMIT = 20 * 1024 * 1024


def validate(url, cloud, demo):
    parsed = urlsplit(url)
    if (
        not parsed.hostname
        or parsed.username
        or parsed.query
        or parsed.fragment
        or parsed.path not in ("", "/")
    ):
        raise ValueError("URL di base non valido")
    local = parsed.hostname == "localhost"
    try:
        addr = ipaddress.ip_address(parsed.hostname)
        local = addr.is_loopback
        lan = addr.is_private and not addr.is_unspecified
    except ValueError:
        lan = local
    if demo and not local:
        raise ValueError("Demo limitata a loopback")
    if parsed.scheme != "https" and not (
        parsed.scheme == "http" and (local or (lan and not cloud))
    ):
        raise ValueError("HTTPS obbligatorio per il Cloud")


def load(directory, resized):
    meta = json.loads((directory / "metadata.json").read_text())
    frames = meta["frames"]
    if not 6 <= len(frames) <= 8:
        raise ValueError("Servono 6–8 frame")
    raw, small = [], []
    for frame in frames:
        name = frame["filename"]
        path = directory / name
        if (
            path.name != name
            or path.is_symlink()
            or path.suffix.lower() not in (".jpg", ".jpeg")
        ):
            raise ValueError("Nome JPEG non valido")
        raw.append(("files", (name, path.read_bytes(), "image/jpeg")))
        if resized:
            thumb = resized / name
            if thumb.is_symlink():
                raise ValueError("JPEG ridimensionato non valido")
            small.append(("files", (name, thumb.read_bytes(), "image/jpeg")))
    return meta, raw, small


def resize(raw):
    small = []
    for _, (name, data, mime) in raw:
        image = cv2.imdecode(
            np.frombuffer(data, np.uint8),
            cv2.IMREAD_COLOR | cv2.IMREAD_IGNORE_ORIENTATION,
        )
        scale = min(1, 960 / max(image.shape[:2]))
        reduced = cv2.resize(
            image, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA
        )
        data = cv2.imencode(".jpg", reduced, [cv2.IMWRITE_JPEG_QUALITY, 85])[
            1
        ].tobytes()
        small.append(("files", (name, data, mime)))
    return small


class TimedBody(httpx.SyncByteStream):
    def __init__(self, data):
        self.data = data
        self.write_ms = ""

    def __iter__(self):
        start = time.monotonic()
        yield self.data
        self.write_ms = round((time.monotonic() - start) * 1000, 3)


def fingerprint(meta, raw):
    """Fingerprint the ordered original JPEGs and capture parameters, never names."""
    frames = [
        {key: value for key, value in frame.items() if key not in ("filename", "bytes")}
        for frame in meta["frames"]
    ]
    capture = [frames, meta.get("capture_fov_deg"), meta.get("declared_dimensions_m")]
    if meta.get("calibration") is not None:
        capture.append(meta["calibration"])
    digest = hashlib.sha256(json.dumps(capture, sort_keys=True).encode())
    for _, (_, data, _) in raw:
        digest.update(hashlib.sha256(data).digest())
    return digest.hexdigest()


def run(client, url, target, meta, raw, resized, network, repeat, annotations, capture):
    run_id = str(uuid4())
    captured_at = datetime.now(UTC).isoformat()
    start = time.monotonic()
    files = raw
    resize_ms = 0
    if target == "cloud_resized":
        files = resized or resize(raw)
        resize_ms = round((time.monotonic() - start) * 1000, 3) if not resized else ""
    manifest = dict(meta, request_id=run_id)
    # Closure describes the local capture session, not a reconstruction input.
    manifest.pop("closure_deg", None)
    manifest.pop("closure_partial", None)
    manifest["frames"] = [
        dict(frame, bytes=len(data))
        for frame, (_, (_, data, _)) in zip(meta["frames"], files)
    ]
    request = client.build_request(
        "POST",
        url.rstrip("/") + "/v1/reconstruct",
        files=files,
        data={"metadata": json.dumps(manifest)},
    )
    payload = request.read()
    if len(payload) > LIMIT:
        raise ValueError("Multipart oltre 20 MiB")
    request.stream = TimedBody(payload)
    row = {
        "burst_id": meta["request_id"],
        "run_id": run_id,
        "repeat": repeat,
        "target": target,
        "network": network,
        "capture_sha256": capture,
        "captured_at_utc": captured_at,
        "synthetic": str(meta.get("synthetic", "")).lower(),
        "resize_source": (
            ("phone" if resized else "pc") if target == "cloud_resized" else ""
        ),
        "resize_ms": resize_ms,
        "body_write_ms": "",
        "auth_ms": "",
        "sent_bytes": len(payload),
        "received_bytes": "",
        "wan_body_bytes": "",
        "first_inference": "",
        "backend": "",
        "decode_ms": "",
        "inference_ms": "",
        "fusion_ms": "",
        "sync_ms": "",
        "total_ms": "",
        "status": "",
        "quality": "",
    }
    try:
        response = client.send(request)
        row.update(status=response.status_code, received_bytes=len(response.content))
        if response.is_success:
            result = response.json()
            if (
                result["request_id"] != run_id
                or result["telemetry"]["cloud_json_bytes"]
                or result["processed_on"] != target.split("_")[0]
                or result["telemetry"]["input_bytes"] != len(payload)
            ):
                raise ValueError("Risposta benchmark inattesa")
            t = result["telemetry"]
            if annotations is not None:
                row["quality"] = json.dumps(
                    quality(result, annotations), sort_keys=True
                )
            row.update(
                first_inference=response.headers["X-RoomLego-First-Inference"],
                backend=response.headers["X-RoomLego-Backend"],
                auth_ms=response.headers.get("X-RoomLego-Auth-Ms", ""),
                decode_ms=t["server_decode_ms"],
                inference_ms=t["server_inference_ms"],
                fusion_ms=t["server_fusion_ms"],
                sync_ms=t["server_cloud_sync_ms"],
                wan_body_bytes=(
                    "" if target == "edge" else len(payload) + len(response.content)
                ),
            )
    except (httpx.HTTPError, ValueError, KeyError) as exc:
        row["status"] = type(exc).__name__
    row["body_write_ms"] = request.stream.write_ms
    row["total_ms"] = round((time.monotonic() - start) * 1000, 3)
    return row


def replay(
    out, targets, runs, headers, meta, raw, small, network, annotations, deployment
):
    capture = fingerprint(meta, raw)
    session = str(uuid4())
    writer = None
    for repeat in range(1, runs + 1):
        shift = (repeat - 1) % len(targets)
        for target, url in targets[shift:] + targets[:shift]:
            with httpx.Client(headers=headers, trust_env=False, timeout=120) as client:
                row = run(
                    client,
                    url,
                    target,
                    meta,
                    raw,
                    small,
                    network,
                    repeat,
                    annotations,
                    capture,
                )
            row.update(deployment=deployment, session_id=session)
            if writer is None:
                writer = csv.DictWriter(out, fieldnames=row)
                writer.writeheader()
            writer.writerow(row)
            out.flush()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("burst", type=Path)
    parser.add_argument("--resized", type=Path)
    parser.add_argument("--annotations", type=Path)
    parser.add_argument("--edge", required=True)
    parser.add_argument("--cloud", required=True)
    parser.add_argument("--network", required=True)
    parser.add_argument("--runs", type=int, default=5)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--demo", action="store_true")
    parser.add_argument(
        "--authorize-upload",
        action="store_true",
        help="Confermo che i JPEG sono autorizzati, senza persone, per entrambi i destinatari",
    )
    args = parser.parse_args()
    if not args.authorize_upload or args.runs < 1:
        parser.error("Richiesti --authorize-upload e almeno una ripetizione")
    if not args.demo and urlsplit(args.cloud).scheme != "https":
        parser.error("Il Cloud richiede HTTPS")
    validate(args.edge, False, args.demo)
    validate(args.cloud, True, args.demo)
    meta, raw, small = load(args.burst, args.resized)
    annotations = json.loads(args.annotations.read_text()) if args.annotations else None
    if annotations is not None:
        if not isinstance(annotations, list):
            parser.error("Le annotazioni devono essere un array")
        try:
            offsets(annotations)
        except (ValueError, KeyError, TypeError) as exc:
            parser.error(f"Annotazioni non valide: {exc}")
    token = "demo-luca" if args.demo else getpass.getpass("Firebase ID token: ")
    headers = {"Authorization": f"Bearer {token}", "X-RoomLego-Benchmark": "1"}
    targets = [
        ("edge", args.edge),
        ("cloud_raw", args.cloud),
        ("cloud_resized", args.cloud),
    ]
    host = urlsplit(args.cloud).hostname
    deployment = (
        "local"
        if args.demo
        else "cloud-run"
        if host.endswith(".run.app")
        else "unknown"
    )
    with args.output.open("x", newline="") as out:
        replay(
            out,
            targets,
            args.runs,
            headers,
            meta,
            raw,
            small,
            args.network,
            annotations,
            deployment,
        )


if __name__ == "__main__":
    main()
