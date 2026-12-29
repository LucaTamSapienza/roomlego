"""Exercise the RoomLego multipart boundary with eight synthetic JPEGs."""

import io
import json
import random
from time import perf_counter
from uuid import uuid4

import httpx
from PIL import Image

LIMIT = 20 * 1024 * 1024


def pad_jpeg(data, count):
    """Add valid JPEG comment segments without changing pixels."""
    if count < 4:
        raise ValueError("Insufficient space for a comment segment")
    result = bytearray(data[:2])
    while count:
        length = min(count, 65537)
        if 0 < count - length < 4:
            length -= 4
        result += b"\xff\xfe" + (length - 2).to_bytes(2, "big") + b" " * (length - 4)
        count -= length
    result += data[2:]
    return bytes(result)


def check_limit(client, url, auth, building):
    # Different pixels in each frame. Exact byte sizes also include form headers.
    random_bytes = random.Random(42).randbytes
    frames, pictures = [], []
    for i in range(8):
        name = f"synthetic{i}.jpg"
        frames.append(
            {"filename": name, "index": i, "azimuth_deg": i * 45, "pitch_deg": 0}
        )
        with io.BytesIO() as buf:
            Image.frombytes("RGB", (1920, 1280), random_bytes(1920 * 1280 * 3)).save(
                buf, format="JPEG", quality=90
            )
            pictures.append(buf.getvalue())

    def build(images):
        metadata = {
            "request_id": uuid4().hex,
            "building_id": building,
            "room_name": "Synthetic size check",
            "mode": "assisted",
            "declared_dimensions_m": {"width": 4, "depth": 3},
            "capture_fov_deg": 62,
            "frames": frames,
        }
        return httpx.Request(
            "POST",
            url + "/v1/reconstruct",
            headers={**auth, "X-RoomLego-Benchmark": "1"},
            data={"metadata": json.dumps(metadata)},
            files=[
                ("files", (f["filename"], image, "image/jpeg"))
                for f, image in zip(frames, images, strict=True)
            ],
        )

    base = int(build(pictures).headers["content-length"])
    results = []
    for size, expected in [(LIMIT, 200), (LIMIT + 1, 413)]:
        extra, remainder = divmod(size - base, len(pictures))
        request = build(
            [pad_jpeg(p, extra + int(i < remainder)) for i, p in enumerate(pictures)]
        )
        assert int(request.headers["content-length"]) == size
        start = perf_counter()
        response = client.send(request)
        elapsed = round(1000 * (perf_counter() - start))
        assert response.status_code == expected
        if expected == 200:
            telemetry = response.json()["telemetry"]
            assert telemetry["input_bytes"] == size
            assert telemetry["cloud_json_bytes"] == 0
        results.append((size, response.status_code, elapsed))
    return results
