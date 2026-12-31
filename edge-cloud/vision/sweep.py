"""Cross-check a dense, stationary sweep using consecutive overlapping views."""

from dataclasses import dataclass

import cv2
import numpy as np


@dataclass(frozen=True)
class Features:
    points: np.ndarray
    descriptors: np.ndarray | None


def extract(image):
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
    h, w = gray.shape
    if max(h, w) > 800:
        factor = 800 / max(h, w)
        gray = cv2.resize(
            gray, (round(w * factor), round(h * factor)), interpolation=cv2.INTER_AREA
        )
    points, descriptors = cv2.SIFT_create(nfeatures=900).detectAndCompute(gray, None)
    normalized = np.array([p.pt for p in points], dtype=np.float32).reshape(-1, 2)
    normalized /= [gray.shape[1], gray.shape[0]]
    return Features(normalized, descriptors)


def _ray_angles(points, frame, shape, fov):
    from quality import _rays

    h, w = shape[:2]
    rays = _rays(points[:, 0] * w, points[:, 1] * h, frame, shape, fov)
    x, y, z = rays
    return np.stack(
        (np.rad2deg(np.arctan2(x, -y)), np.rad2deg(np.arctan2(z, np.hypot(x, y)))),
        axis=1,
    )


def _matches(a, b):
    if min(len(a.points), len(b.points)) < 8:
        return []
    matcher = cv2.BFMatcher()

    def nearest(x, y):
        return {
            p.queryIdx: p.trainIdx
            for p, q in matcher.knnMatch(x.descriptors, y.descriptors, k=2)
            if p.distance < 0.72 * q.distance
        }

    reverse = nearest(b, a)
    return [(i, j) for i, j in nearest(a, b).items() if reverse.get(j) == i]


def edge(a, b, va, vb, fov):
    fa, sa, _ = va
    fb, sb, _ = vb
    pairs = _matches(a, b)
    if len(pairs) < 8:
        return None
    i, j = np.array(pairs).T
    pa, pb = a.points[i], b.points[j]
    diff = _ray_angles(pa, fa, sa, fov) - _ray_angles(pb, fb, sb, fov)
    yaw = (diff[:, 0] + 180) % 360 - 180
    mask = (np.abs(yaw) < 15) & (np.abs(diff[:, 1]) < 1.5)
    if mask.sum() < 8:
        return None
    middle = np.median(yaw[mask])
    keep = mask & (np.abs(yaw - middle) < 1.25)
    if keep.sum() < max(8, 0.60 * len(yaw)) or np.ptp(pa[keep, 1]) < 0.18:
        return None
    return float(np.median(yaw[keep])), pa[keep], pb[keep]


def corrections(steps):
    # A full closed cycle stops errors on one seam propagating unchecked.
    if any(v is None for v in steps):
        return None
    delta = np.asarray(steps, dtype=float)
    bias = delta.mean()
    if not np.isfinite(delta).all() or not -0.25 <= bias <= 4 or max(abs(delta)) > 15:
        return None
    if max(abs(delta[:-1] - bias)) > 4:
        return None
    if bias > 0.25:
        # A lens moving in front of the pivot adds a positive shift to all
        # seams. Variation with wall distance must not integrate into yaw.
        # Only correct a clear closure gap, distributed over the whole turn.
        gap = delta[-1] - bias
        if abs(gap) < 3 or abs(gap) < 3 * np.std(delta[:-1]):
            return None
        return np.linspace(0, -gap, len(delta))
    offset = np.cumsum(delta - bias)
    if not 1.5 <= max(abs(offset)) <= 15:
        return None
    return np.roll(offset, 1)


def inspect_sweep(observations, features, fov):
    pairs = [
        edge(
            features[i],
            features[(i + 1) % len(features)],
            observations[i],
            observations[(i + 1) % len(features)],
            fov,
        )
        for i in range(len(features))
    ]
    return pairs, corrections([v[0] if v else None for v in pairs])


def _residuals(pairs):
    values = np.array([pair[0] for pair in pairs if pair is not None])
    # With missing seams only estimate the common component for validating
    # a separate camera prediction. Never integrate over a gap.
    typical = np.median(values[:-1])
    bias = typical + (values[-1] - typical) / len(pairs)
    return values - max(0, bias) if bias > 0.25 else values


def corroborated(frames, proposed, pairs):
    """Gravity and focal length cannot validate yaw. Check independent seams."""
    if len(frames) != len(pairs) or not pairs or pairs[-1] is None:
        return False
    indices = [i for i, pair in enumerate(pairs) if pair is not None]
    if len(indices) < 0.5 * len(pairs):
        return False
    delta = np.array(
        [
            (b.azimuth_deg - a.azimuth_deg + 180) % 360 - 180
            for a, b in zip(frames, proposed)
        ]
    )
    steps = np.roll(delta, -1) - delta
    before = _residuals(pairs)
    after = before - steps[indices]
    # Check the closing seam separately. A spurious global correction can
    # leave most tiny increments unchanged while rotating the entire rear wall.
    return bool(
        abs(before[-1]) >= 3
        and abs(after[-1]) < 0.5 * abs(before[-1])
        and np.median(abs(after[:-1])) <= 1.0
        and np.mean(abs(after)) < 0.8 * np.mean(abs(before))
    )


def refine(frames, pairs, delta, omega):
    if delta is not None:
        return [
            f.model_copy(update={"azimuth_deg": float((f.azimuth_deg + d) % 360)})
            for f, d in zip(frames, delta)
        ], "sift"
    if (
        omega is not None
        and pairs
        and pairs[-1] is not None
        and sum(p is not None for p in pairs) >= max(2, len(pairs) / 2)
        and abs(_residuals(pairs)[-1]) >= 3
    ):
        proposal = omega()
        if proposal is not None and corroborated(frames, proposal, pairs):
            return proposal, "omega"
    return frames, "imu"


def guided(meta, files, decode, root, *, seams=None):
    """Two bounded passes: decode one frame at a time, then infer at corrected poses."""
    from heading import predict

    features = []
    records = []
    for frame in meta.frames:
        image = decode(files[frame.filename])
        features.append(extract(image))
        records.append((frame, image.shape, ()))
        del image
    pairs, delta = inspect_sweep(records, features, meta.capture_fov_deg)

    def estimate():
        # Re-open validated JPEGs only if the closing seam shows a drift and
        # the lighter loop fit failed. Keep the optional batch below 31 MiB.
        small = []
        if len({s for _, s, _ in records}) != 1:
            return None
        h, w = records[0][1][:2]
        if min(h, w) < 128 or max(h, w) > 2 * min(h, w):
            return None
        factor = min(1, 800 / max(h, w))
        for frame in meta.frames:
            im = decode(files[frame.filename])
            if factor < 1:
                im = cv2.resize(
                    im,
                    (round(w * factor), round(h * factor)),
                    interpolation=cv2.INTER_AREA,
                )
            small.append(cv2.cvtColor(im, cv2.COLOR_BGR2RGB))
        return predict(meta.frames, small, meta.capture_fov_deg, root)

    result = refine(meta.frames, pairs, delta, estimate if root else None)
    if seams is not None:
        # Keep only verified inliers. Recompute the relative yaw correction
        # in the chosen coordinate system, including the closing seam.
        frames, _ = result
        offsets = [a.azimuth_deg - b.azimuth_deg for a, b in zip(frames, meta.frames)]
        for i, pair in enumerate(pairs):
            if pair is not None:
                shift, pa, pb = pair
                seams[i] = (shift + offsets[i] - offsets[(i + 1) % len(frames)], pa, pb)
    return result
