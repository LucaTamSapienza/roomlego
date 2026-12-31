import asyncio
import hashlib
import io
import logging
import os
import time
from contextlib import asynccontextmanager, suppress
from typing import Annotated, Literal

import cv2
import numpy as np
from fastapi import FastAPI, HTTPException, Request, Response
from fastapi.responses import JSONResponse
from PIL import Image
from pydantic import BaseModel, ConfigDict, Field, ValidationError, model_validator
from python_multipart.exceptions import FormParserError
from starlette.concurrency import run_in_threadpool
from starlette.datastructures import UploadFile
from starlette.formparsers import MultiPartException, MultiPartParser

from geometry import fuse, opencv
from sync import Cloud, Outbox

LIMIT = 20 * 1024 * 1024
VIDEO_FRAMES = 16
PHOTO_LIMIT = 8
logger = logging.getLogger(__name__)
Identifier = Annotated[str, Field(pattern=r"^[a-zA-Z0-9_-]{1,100}$")]
Dimension = Annotated[float, Field(gt=0, le=100, strict=True)]


class WalkCamera(BaseModel):
    # Centre of the optical system in the same floor frame as the four corners.
    # Divide horizontal intrinsics by JPEG width and vertical ones by height.
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)
    x_m: float = Field(ge=0, le=100)
    y_m: float = Field(ge=0, le=100)
    height_m: float = Field(ge=0.4, le=3)
    fx: float = Field(ge=0.1, le=10)
    fy: float = Field(ge=0.1, le=10)
    cx: float = Field(gt=0, lt=1)
    cy: float = Field(gt=0, lt=1)


class Frame(BaseModel):
    index: int = Field(strict=True, ge=0, lt=VIDEO_FRAMES)
    filename: str = Field(pattern=r"^[a-zA-Z0-9_-]{1,100}\.[jJ][pP][eE]?[gG]$")
    azimuth_deg: float = Field(ge=0, le=360, strict=True)
    pitch_deg: float = Field(gt=-90, lt=90, strict=True)
    roll_deg: float = Field(default=0, ge=-180, le=180, strict=True)

    camera: WalkCamera | None = Field(
        default=None, exclude_if=lambda value: value is None
    )


class Dimensions(BaseModel):
    width: Dimension
    depth: Dimension


SampleDimension = Annotated[float, Field(ge=0.2, le=2.5)]


class Sample(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)
    width_m: SampleDimension
    depth_m: SampleDimension
    height_m: SampleDimension


class Calibration(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)
    camera_height_m: float = Field(ge=0.8, le=2.2)
    x_m: Dimension
    y_m: Dimension
    radius_m: float = Field(default=0, ge=0, le=0.8)
    classroom: bool = False
    desk: Sample | None = None
    chair: Sample | None = None


class Metadata(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True)
    request_id: Identifier
    building_id: Identifier
    room_name: str = Field(min_length=1, max_length=100)
    mode: Literal["assisted", "walk"]
    declared_dimensions_m: Dimensions
    capture_fov_deg: float = Field(gt=0, lt=180, strict=True)
    frames: list[Frame] = Field(min_length=6, max_length=VIDEO_FRAMES)
    calibration: Calibration | None = None

    @model_validator(mode="after")
    def check_calibration(self):
        cameras = [f.camera for f in self.frames if f.camera is not None]
        if self.mode == "walk":
            dims = self.declared_dimensions_m
            if len(cameras) != len(self.frames) or self.calibration is not None:
                raise ValueError("Each image requires its own calibrated camera")
            if any(c.x_m > dims.width or c.y_m > dims.depth for c in cameras):
                raise ValueError("Camera outside the measured floor")
            if (
                max(
                    (a.x_m - b.x_m) ** 2 + (a.y_m - b.y_m) ** 2
                    for a in cameras
                    for b in cameras
                )
                < 0.45**2 - 1e-9
            ):
                raise ValueError("Insufficient movement")
            return self
        if cameras:
            raise ValueError("Per-frame cameras require walk mode")
        if PHOTO_LIMIT < len(self.frames) < VIDEO_FRAMES:
            raise ValueError("Incomplete guided capture")
        c = self.calibration
        if c is not None:
            room = self.declared_dimensions_m
            if (
                min(c.x_m, c.y_m) <= c.radius_m
                or c.x_m + c.radius_m >= room.width
                or c.y_m + c.radius_m >= room.depth
            ):
                raise ValueError("The lens must stay inside the room")
            for sample in (c.desk, c.chair):
                if sample and (not c.classroom or sample.height_m >= c.camera_height_m):
                    raise ValueError("Expected classroom furniture below the lens")
        return self


class MemoryForm(MultiPartParser):
    spool_max_size = LIMIT
    complete = False

    def on_end(self):
        self.complete = True


async def parse(request, *, video=False):
    if (
        request.headers.get("content-type", "").split(";")[0].lower()
        != "multipart/form-data"
    ):
        raise HTTPException(415)
    size = 0

    async def limited():
        nonlocal size
        async for chunk in request.stream():
            size += len(chunk)
            if size > LIMIT:
                raise HTTPException(413)
            yield chunk

    parser = MemoryForm(
        request.headers,
        limited(),
        max_files=VIDEO_FRAMES if video else PHOTO_LIMIT,
        max_fields=1,
        max_part_size=65536,
    )
    try:
        form = await parser.parse()
    except (MultiPartException, FormParserError, ValueError):
        raise HTTPException(400) from None
    try:
        files = form.getlist("files")
        raw = form.get("metadata")
        if (
            not parser.complete
            or not isinstance(raw, str)
            or len(form.multi_items()) != len(files) + 1
        ):
            raise HTTPException(422)
        try:
            meta = Metadata.model_validate_json(raw)
        except ValidationError:
            raise HTTPException(422, "Invalid metadata") from None
        meta.frames.sort(key=lambda f: f.index)
        names = [f.filename for f in meta.frames]
        if (
            (meta.mode == "walk" and not video)
            or len(files) != len(names)
            or len(set(names)) != len(names)
            or [f.index for f in meta.frames] != list(range(len(names)))
            or any(
                not isinstance(f, UploadFile) or f.content_type != "image/jpeg"
                for f in files
            )
            or sorted(f.filename for f in files) != sorted(names)
        ):
            raise HTTPException(422)
        return meta, {f.filename: await f.read() for f in files}, size
    finally:
        await form.close()


def decode(data):
    # Huawei CameraX appends 1196 bytes, their little-endian length and the ctrace tag.
    footer = (1196).to_bytes(4, "little") + b"ctrace\x00\x00"
    if data.endswith(footer):
        data = data[: -(1196 + len(footer))]
    if not data.startswith(b"\xff\xd8") or not data.endswith(b"\xff\xd9"):
        raise HTTPException(422)
    try:
        with Image.open(io.BytesIO(data), formats=["JPEG"]) as jpeg:
            if jpeg.width * jpeg.height > 24_000_000:
                raise HTTPException(422)
            jpeg.load()
        image = cv2.imdecode(
            np.frombuffer(data, np.uint8),
            cv2.IMREAD_COLOR | cv2.IMREAD_IGNORE_ORIENTATION,
        )
    except (OSError, ValueError, cv2.error, Image.DecompressionBombError):
        raise HTTPException(422) from None
    if image is None:
        raise HTTPException(422)
    return image


def process(meta, files, size, uid, mode, detect, review=None):
    # Preserve the digest of uncalibrated requests already in the 0.10 outbox.
    digest = hashlib.sha256(meta.model_dump_json(exclude_none=True).encode())
    digest.update(uid.encode())
    observations = []
    decode_time = inference_time = 0
    frames = meta.frames
    seams = {}
    if mode == "edge" and meta.mode == "assisted" and len(frames) == VIDEO_FRAMES:
        from sweep import guided

        started = time.monotonic()
        # Hash the original manifest above. Corrected poses exist only during
        # local inference. Never send feature correspondences to the cloud.
        try:
            frames, source = guided(
                meta, files, decode, os.getenv("ROOMLEGO_OMEGA"), seams=seams
            )
            logger.info("Guided heading source %s", source)
        except (cv2.error, ValueError, ArithmeticError):
            logger.warning("Visual alignment unavailable, using sensor headings")
        inference_time += time.monotonic() - started
    for frame in frames:
        data = files.pop(frame.filename)
        digest.update(hashlib.sha256(data).digest())
        start = time.monotonic()
        image = decode(data)
        decoded = time.monotonic()
        analyze = getattr(detect, "analyze", None)
        objects = analyze(image, frame, meta) if analyze else detect(image)
        observations.append((frame, image.shape, objects))
        decode_time += decoded - start
        inference_time += time.monotonic() - decoded
        del image, data
    start = time.monotonic()
    if meta.mode == "walk":
        from walk import reconstruct as fuse_walk

        geometry, openings, furniture = fuse_walk(meta, observations, review=review)
    else:
        geometry, openings, furniture = fuse(
            meta,
            observations,
            review=review,
            seams=seams,
            guided_openings=getattr(detect, "guided_openings", False) is True,
        )
    telemetry = {
        "input_bytes": size,
        "cloud_json_bytes": 0,
        "server_decode_ms": round(decode_time * 1000, 3),
        "server_inference_ms": round(inference_time * 1000, 3),
        "server_fusion_ms": round((time.monotonic() - start) * 1000, 3),
        "server_cloud_sync_ms": 0,
    }
    room = {
        "request_id": meta.request_id,
        "building_id": meta.building_id,
        "room_name": meta.room_name,
        "room_id": f"room_{meta.request_id}",
        "author_uid": uid,
        "confirmed": False,
        "version": 0,
        "processed_on": mode,
        "sync_status": "PENDING_SYNC",
        "geometry": geometry,
        "openings": openings,
        "furniture": furniture,
        "telemetry": telemetry,
    }
    return room, digest.hexdigest()


async def retry(outbox):
    while True:
        try:
            await run_in_threadpool(outbox.retry)
        except Exception:  # noqa: BLE001 - keep the background worker alive
            logger.warning("Outbox retry failed, rescheduling")
        await asyncio.sleep(5)


@asynccontextmanager
async def lifespan(app):
    cloud = app.state.cloud = Cloud()
    backend = os.getenv("VISION_BACKEND", "opencv")
    if backend == "opencv":
        app.state.detect = opencv
    elif backend == "yolo":
        from models import Yolo

        app.state.detect = Yolo()
    else:
        raise ValueError("Invalid VISION_BACKEND")
    app.state.assisted = None
    if os.getenv("ROOMLEGO_QUALITY") == "1":
        if backend != "yolo" or cloud.mode != "edge":
            raise ValueError("ROOMLEGO_QUALITY requires the local YOLO Edge")
        from quality import Assisted

        app.state.assisted = Assisted(app.state.detect)
    app.state.backend = backend
    app.state.lock = asyncio.Lock()
    app.state.cold = True
    worker = None
    if cloud.mode == "edge":
        app.state.outbox = Outbox(os.getenv("OUTBOX_PATH", "outbox.db"), cloud)
        worker = asyncio.create_task(retry(app.state.outbox))
    try:
        yield
    finally:
        if worker:
            worker.cancel()
            with suppress(asyncio.CancelledError):
                await worker
        cloud.client.close()


app = FastAPI(lifespan=lifespan)


@app.get("/health")
def health(response: Response):
    if app.state.cloud.mode == "edge":
        response.headers["X-RoomLego-Walk"] = "1"
        response.headers["X-RoomLego-Max-Frames"] = str(VIDEO_FRAMES)
        response.headers["X-RoomLego-Alignment"] = (
            "sift+omega" if os.getenv("ROOMLEGO_OMEGA") else "sift"
        )
        pending, rejected = app.state.outbox.counts()
        response.headers["X-RoomLego-Outbox-Pending"] = str(pending)
        response.headers["X-RoomLego-Outbox-Rejected"] = str(rejected)
    if app.state.assisted is not None:
        response.headers["X-RoomLego-Quality"] = "depth-base"
    return {"status": "ok", "backend": app.state.backend, "mode": app.state.cloud.mode}


@app.post("/v1/reconstruct")
async def reconstruct(request: Request):
    cloud = app.state.cloud
    benchmark = request.headers.get("x-roomlego-benchmark") == "1"
    if (benchmark and not cloud.benchmark) or (cloud.mode == "cloud" and not benchmark):
        raise HTTPException(403)
    auth = request.headers.get("authorization", "").split()
    if len(auth) != 2 or auth[0] != "Bearer":
        raise HTTPException(401)
    try:
        size = int(request.headers.get("content-length", "0"))
    except ValueError:
        raise HTTPException(400) from None
    if size > LIMIT:
        raise HTTPException(413)
    start = time.perf_counter()
    uid = await run_in_threadpool(cloud.verify, auth[1])
    auth_seconds = time.perf_counter() - start
    async with app.state.lock:
        # Only normal Edge requests can use the denser guided sweep.
        meta, files, size = await parse(
            request, video=cloud.mode == "edge" and not benchmark
        )
        try:
            start = time.perf_counter()
            await run_in_threadpool(cloud.authorize, uid, auth[1], meta.building_id)
            auth_seconds += time.perf_counter() - start
            # Keep lab runs comparable to Cloud Vision. Only an ordinary
            # local reconstruction may use the additional models.
            enhanced = app.state.assisted is not None and not benchmark
            detector = app.state.assisted if enhanced else app.state.detect
            review = None if benchmark else {}
            room, digest = await run_in_threadpool(
                process, meta, files, size, uid, cloud.mode, detector, review
            )
        finally:
            files.clear()
        cold = app.state.cold
        app.state.cold = False
        if not benchmark:
            predicted = room["furniture"]
            room = await run_in_threadpool(app.state.outbox.submit, room, digest)
            # Never persist local evidence in the outbox or cloud. A retry
            # may return the original proposal from a previous model.
            if review and room["furniture"] == predicted:
                room = {**room, "review": review}
        return JSONResponse(
            room,
            headers={
                "X-RoomLego-First-Inference": str(int(cold)),
                "X-RoomLego-Backend": app.state.backend,
                "X-RoomLego-Auth-Ms": f"{auth_seconds * 1000:.3f}",
            },
        )
