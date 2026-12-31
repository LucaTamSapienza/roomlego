"""Optional local inference. No internet, room identifiers or learned scene templates."""

import os
from dataclasses import replace
from math import cos, radians, sin, tan

import numpy as np

from apertures import inside_passage
from geometry import (
    CAMERA_HEIGHT_M,
    SIZES,
    SURFACE_ITEMS,
    WALL_ITEMS,
    WIDE_ITEMS,
    VisualHint,
)
from positioning import Lens, lens_position
from vocabulary import CLASSES


def _rays(u, v, frame, shape, fov):
    """World displacement per metre of optical Z, matching geometry._camera."""
    h, w = shape[:2]
    camera = getattr(frame, "camera", None)
    if camera is None:
        focal = w / (2 * tan(radians(fov / 2)))
        x, y = (u - w / 2) / focal, (h / 2 - v) / focal
    else:
        x = (u / w - camera.cx) / camera.fx
        y = (camera.cy - v / h) / camera.fy
    yaw, pitch, roll = map(
        radians, (frame.azimuth_deg, frame.pitch_deg, frame.roll_deg)
    )
    side = x * cos(roll) - y * sin(roll)
    vert = y * cos(roll) + x * sin(roll)
    front = cos(pitch) - vert * sin(pitch)
    return (
        front * sin(yaw) + side * cos(yaw),
        side * sin(yaw) - front * cos(yaw),
        sin(pitch) + vert * cos(pitch),
    )


def _limit(lens, rays, w, d):
    """Optical depth to the first room boundary or the floor."""
    x, y, z = rays
    with np.errstate(divide="ignore", invalid="ignore"):
        return np.minimum.reduce(
            [
                np.where(x > 0, w - lens.x, lens.x) / np.abs(x),
                np.where(y > 0, d - lens.y, lens.y) / np.abs(y),
                np.where(z < 0, -lens.height / z, np.inf),
            ]
        )


def _grid(box, steps, fraction=0.0):
    x, y, b, d = box
    t = np.linspace(fraction, 1 - fraction, steps)
    return np.meshgrid(x + t * (b - x), y + t * (d - y))


def _inside(u, v, box):
    a, b, c, d = box
    return (u >= a) & (u < c) & (v >= b) & (v < d)


def _scale(z, boxes, lens, frame, fov, w, d):
    # Background pixels provide an approximate scale reference. Reject the
    # frame when the unmasked rays don't agree on a common scale.
    h, width = z.shape
    u, v = _grid((0, 0, width - 1, h - 1), 32, 0.05)
    rays = _rays(u, v, frame, z.shape, fov)
    depth = z[v.astype(int), u.astype(int)]
    mask = np.isfinite(depth) & (depth > 0) & (rays[2] < 0.25)
    for det in boxes:
        mask &= ~_inside(u, v, det.box)
    if mask.sum() < 80:
        return None
    ratios = _limit(lens, rays, w, d)[mask] / depth[mask]
    factor = float(np.median(ratios))
    if not 0.4 <= factor <= 1.8 or np.mean(abs(ratios / factor - 1) < 0.20) < 0.55:
        return None
    return factor


def _surface(z, det, boxes, lens, frame, fov, w, d, scale, *, passages=()):
    # Estimate a point ON the visible surface, not the physical centre.
    # A consistently distant object beyond an opening should not be
    # pulled into the room by clipping its coordinates to the wall.
    if scale is None or det.confidence < 0.35:
        return None, False
    a, b, c, e = det.box
    if (
        not (0 <= a < c <= z.shape[1] and 0 <= b < e <= z.shape[0])
        or min(c - a, e - b) < 15
    ):
        return None, False
    u, v = _grid(det.box, 15, 0.18)
    depth = z[v.astype(int), u.astype(int)] * scale
    valid = np.isfinite(depth) & (depth > 0.15)
    for other in boxes:
        if other is det or other.label in WALL_ITEMS:
            continue
        # A doorway is a hole in the wall. Keep its original box as a
        # scale mask but allow depth samples of objects inside the opening.
        if (
            other.label == "door"
            and inside_passage(det.box, other.box)
            and any(inside_passage(det.box, passage.box) for passage in passages)
        ):
            continue
        if other.box[3] >= e or other.label == "person":
            valid &= ~_inside(u, v, other.box)
    if valid.sum() < 60:
        return None, False
    rays = _rays(u, v, frame, z.shape, fov)
    x, y, up = rays
    far = depth > 1.3 * _limit(lens, (x, y, np.zeros_like(up)), w, d)
    if np.mean(far[valid]) > 0.8:
        return None, True
    if det.label in WALL_ITEMS | SURFACE_ITEMS:
        return None, False
    height = lens.height + depth * up
    eligible = valid & (height > 0) & (height < 1.4 * SIZES[det.label][1] + 0.1)
    if eligible.sum() < max(48, valid.sum() * 0.45):
        return None, False
    # A mixture of background and foreground at incompatible depths
    # cannot be represented by a reliable surface estimate.
    lo, mid, hi = np.quantile(depth[eligible], [0.2, 0.5, 0.8])
    if hi - lo > 0.4 * mid:
        return None, False
    px = lens.x + float(np.median((x * depth)[eligible]))
    py = lens.y + float(np.median((y * depth)[eligible]))
    if not (0 < px < w and 0 < py < d):
        return None, False
    return (px, py), False


def _nested(detections):
    """Suppress a weaker, contained fragment of the same large object.

    A row of partially overlapping seats or two distinct cabinets must
    remain editable separately. The test is in image space, not on the plan.
    """
    retained = []
    for i in sorted(range(len(detections)), key=lambda k: -detections[k].confidence):
        det = detections[i]
        a, b, c, e = det.box
        if det.label in WIDE_ITEMS | WALL_ITEMS and c > a and e > b:
            for j in retained:
                other = detections[j]
                if det.label != other.label or det.confidence > 0.9 * other.confidence:
                    continue
                x, y, w, h = other.box
                area = max(0, min(w, c) - max(x, a)) * max(0, min(h, e) - max(y, b))
                if area >= 0.9 * min((w - x) * (h - y), (c - a) * (e - b)):
                    break
            else:
                retained.append(i)
        else:
            retained.append(i)
    return [detections[i] for i in sorted(retained)]


def _wall_ratio(z, det, lens, frame, fov, w, d):
    a, b, c, e = det.box
    if not (0 <= a < c <= z.shape[1] and 0 <= b < e <= z.shape[0]):
        return None
    u, v = _grid(det.box, 15, 0.18)
    depth = z[v.astype(int), u.astype(int)]
    x, y, up = _rays(u, v, frame, z.shape, fov)
    ratio = depth / _limit(lens, (x, y, np.zeros_like(up)), w, d)
    valid = np.isfinite(ratio) & (ratio > 0)
    if valid.mean() < 0.9:
        return None
    return float(np.quantile(ratio[valid], 0.2))


def _depth_context(z, detections, frame, meta):
    dims = meta.declared_dimensions_m
    w, d = dims.width, dims.depth
    lens = (
        lens_position(meta.calibration, frame)
        if meta.calibration
        else Lens(w / 2, d / 2, CAMERA_HEIGHT_M)
    )
    camera = getattr(frame, "camera", None)
    if camera is not None:
        lens = Lens(camera.x_m, camera.y_m, camera.height_m)
    fov = meta.capture_fov_deg
    scale = _scale(z, detections, lens, frame, fov, w, d)
    return lens, fov, w, d, scale


def add_depth(detections, z, frame, meta, *, passages=()):
    detections = _nested(detections)
    lens, fov, w, d, scale = _depth_context(z, detections, frame, meta)
    result = []
    for det in detections:
        if det.label in SIZES:
            p, far = _surface(
                z, det, detections, lens, frame, fov, w, d, scale, passages=passages
            )
            ratio = (
                _wall_ratio(z, det, lens, frame, fov, w, d) if scale is None else None
            )
            hint = replace(
                det.hint or VisualHint(),
                point=p,
                beyond=far,
                scale=scale,
                wall_ratio=ratio,
            )
            det = replace(det, hint=hint)
        result.append(det)
    return result


class Assisted:
    """Combine the frozen detector with independent crop and depth estimates."""

    guided_openings = True

    def __init__(self, detector):
        import clip
        import torch

        import apertures
        from models import WEIGHTS, Depth

        self.detector = detector
        self.depth = Depth(WEIGHTS / "depth-base")
        self.encoder, self.preprocess = clip.load(
            str(WEIGHTS / "ViT-B-32.pt"), device="cpu"
        )
        self.catalog = self.detector.catalog[0].float()
        with torch.inference_mode():
            encoded = self.encoder.encode_text(clip.tokenize(apertures.PROMPTS))
            self.aperture_tensor = torch.nn.functional.normalize(
                encoded, dim=-1
            ).unsqueeze(0)
            self.passage_tensor = None
            if os.getenv("ROOMLEGO_RECOVER_PASSAGES") == "1":
                from passage_recovery import PROMPTS

                encoded = self.encoder.encode_text(clip.tokenize(PROMPTS))
                self.passage_tensor = torch.nn.functional.normalize(
                    encoded, dim=-1
                ).unsqueeze(0)

    def _recognize(self, image, detections):
        import torch
        from PIL import Image

        frame = Image.fromarray(image[:, :, ::-1])
        out = list(detections)
        indices = [
            i
            for i, v in enumerate(detections)
            if v.label in SIZES and min(v.box[2] - v.box[0], v.box[3] - v.box[1]) >= 12
        ]
        with torch.inference_mode():
            for n in range(0, min(48, len(indices)), 8):
                ix = indices[n : n + 8]
                pixels = torch.stack(
                    [self.preprocess(frame.crop(detections[k].box)) for k in ix]
                )
                feats = torch.nn.functional.normalize(
                    self.encoder.encode_image(pixels).float(), dim=-1
                )
                scores = feats @ self.catalog.T
                for k, emb, row in zip(ix, feats, scores):
                    det = out[k]
                    best = CLASSES[int(row.argmax())]
                    if best not in SIZES:
                        continue
                    margin = float(row.max() - row[CLASSES.index(det.label)])
                    out[k] = replace(
                        det,
                        hint=VisualHint(
                            vote=best, margin=margin, vector=tuple(emb.tolist())
                        ),
                    )
        return out

    def analyze(self, image, frame, meta):
        import apertures

        detections = self.detector(image)
        guided = (
            getattr(meta, "mode", None) == "walk"
            or len(getattr(meta, "frames", ())) == 16
        )
        openings = []
        if guided:
            extra = self.detector.aperture_pass(
                image, self.aperture_tensor, apertures.PROMPTS
            )
            openings = apertures.refine(detections, extra, image.shape)
        # Keep the original boxes as masks for depth calibration.
        objects = detections
        ordinary = not (meta.calibration and meta.calibration.classroom)
        candidates = []
        if guided and ordinary and getattr(self, "passage_tensor", None) is not None:
            import passage_recovery

            proposals = self.detector.aperture_pass(
                image, self.passage_tensor, passage_recovery.PROMPTS
            )
            candidates = passage_recovery.select(
                proposals, extra, detections, image.shape
            )
        has_furniture = ordinary and any(d.label in SIZES for d in detections)
        if has_furniture or candidates:
            depth = self.depth.unmasked(image)
        if has_furniture:
            scored = self._recognize(image, detections)
            objects = add_depth(
                scored,
                depth,
                frame,
                meta,
                passages=[o for o in openings if o.open_passage],
            )
        if candidates:
            openings.extend(
                passage_recovery.validate(candidates, detections, depth, frame, meta)
            )
        if not guided:
            return objects
        return [o for o in objects if o.label not in apertures.OPENINGS] + openings
