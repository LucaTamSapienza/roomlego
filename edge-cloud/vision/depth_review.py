"""Compare unedited spike outputs with measured distances from the camera."""

from math import isfinite, remainder

WALLS = ("W1", "W2", "W3", "W4")
# Lower end of the 20–25 cm range in implementation-plan §4.2.
LIMIT_CM = 20
# The Android guide accepts headings within 5° of the target.
POSE_LIMIT_DEG = 5


def _number(value):
    return type(value) in (int, float) and isfinite(value)


def _sample(wall, index, row, reference, visibility):
    result = {"wall": wall, "index": index, "visibility": visibility}
    if not _number(reference) or reference <= 0:
        return dict(result, excluded="invalid_reference")
    result["reference_m"] = reference
    if row is None:
        return dict(result, excluded="missing_frame")
    pose = [row.get(key) for key in ("angle", "pitch_deg", "roll_deg")]
    if not all(map(_number, pose)) or not 0 <= pose[0] <= 360:
        return dict(result, excluded="invalid_pose")
    yaw, pitch, roll = pose
    delta = remainder(yaw - index * 45, 360)
    result.update(yaw_error_deg=delta, pitch_deg=pitch, roll_deg=roll)
    if max(abs(delta), abs(pitch), abs(roll)) > POSE_LIMIT_DEG:
        return dict(result, excluded="off_axis")
    if visibility != "clear":
        return dict(result, excluded="wall_not_verified")
    valid, total = row.get("valid_center_pixels"), row.get("center_pixels")
    if type(valid) is not int or type(total) is not int or not 0 < valid <= total:
        return dict(result, excluded="invalid_coverage")
    result.update(valid_center_pixels=valid, center_pixels=total)
    if valid != total:
        return dict(result, excluded="masked_center")
    estimate = row.get("median_center_m")
    if not _number(estimate) or estimate <= 0:
        return dict(result, excluded="invalid_depth")
    error = round(100 * (estimate - reference), 8)
    return dict(
        result, estimate_m=estimate, error_cm=error, absolute_error_cm=abs(error)
    )


def _review(capture):
    report = {key: capture.get(key) for key in ("capture_id", "room_id", "reference")}
    issues = []
    if not all(isinstance(value, str) and value.strip() for value in report.values()):
        issues.append("missing_provenance")
    rows = capture.get("rows")
    if not isinstance(rows, list):
        rows = []
    by_index = {
        row["index"]: row
        for row in rows
        if isinstance(row, dict) and type(row.get("index")) is int
    }
    if len(rows) != 8 or set(by_index) != set(range(8)):
        issues.append("invalid_burst")
        by_index = {}
    distances = capture.get("distances_m")
    visibility = capture.get("visibility")
    if not isinstance(distances, dict):
        distances = {}
    if not isinstance(visibility, dict):
        visibility = {}
    samples = [
        _sample(
            wall, index, by_index.get(index), distances.get(wall), visibility.get(wall)
        )
        for index, wall in zip(range(0, 8, 2), WALLS)
    ]
    report.update(samples=samples, issues=issues)
    if any("excluded" in sample for sample in samples):
        issues.append("incomplete_walls")
        return report
    errors = [sample["error_cm"] for sample in samples]
    dimensions = {
        "depth": round(errors[0] + errors[2], 8),
        "width": round(errors[1] + errors[3], 8),
    }
    report["dimension_errors_cm"] = dimensions
    report["absolute_dimension_errors_cm"] = {
        axis: abs(value) for axis, value in dimensions.items()
    }
    if max(map(abs, errors)) > LIMIT_CM:
        issues.append("wall_error")
    if max(map(abs, dimensions.values())) > LIMIT_CM:
        issues.append("dimension_error")
    return report


def assess_depth(captures):
    """Review independent, operator-verified real captures. Never changes the pipeline."""
    reports = [_review(capture) for capture in captures]
    issues = []
    for key in ("capture_id", "room_id"):
        ids = [
            r[key].strip()
            for r in reports
            if isinstance(r[key], str) and r[key].strip()
        ]
        if len(set(ids)) < 2:
            issues.append(f"insufficient_{key}s")
        if key == "capture_id" and len(set(ids)) != len(ids):
            issues.append("duplicate_capture")
    if any(
        {"missing_provenance", "invalid_burst", "incomplete_walls"}.intersection(
            report["issues"]
        )
        for report in reports
    ):
        issues.append("incomplete_capture")
    insufficient = bool(issues)
    if any(
        {"wall_error", "dimension_error"}.intersection(report["issues"])
        for report in reports
    ):
        issues.append("inaccurate_capture")
    errors = [
        sample["error_cm"]
        for report in reports
        for sample in report["samples"]
        if "error_cm" in sample
    ]
    spread = round(max(errors) - min(errors), 8) if errors else None
    if spread is not None and spread > LIMIT_CM:
        issues.append("unstable_errors")
    decision = "candidate_for_review"
    if insufficient:
        decision = "insufficient_evidence"
    elif issues:
        decision = "assisted"
    return {
        "decision": decision,
        "limit_cm": LIMIT_CM,
        "pose_limit_deg": POSE_LIMIT_DEG,
        "signed_error_range_cm": spread,
        "issues": issues,
        "captures": reports,
    }
