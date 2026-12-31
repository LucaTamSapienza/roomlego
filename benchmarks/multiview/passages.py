"""Reproduce the local passage A/B. Only aggregate values leave each capture."""

import argparse
import json
import os
from collections import Counter
from contextlib import ExitStack
from pathlib import Path
from time import perf_counter
from unittest.mock import patch

import passage_recovery as recovery
from app import Metadata, process
from models import Yolo
from quality import Assisted


def trace(function, counts):
    def measure(*args, **kwargs):
        result = function(*args, **kwargs)
        if function.__name__ == "select":
            counts["proposals"] += sum(d.label in recovery.OPEN for d in args[0])
        counts[function.__name__] += len(result)
        return result

    return measure


def load_capture(folder):
    manifest = folder / "metadata.json"
    if manifest.is_symlink():
        raise ValueError("Invalid manifest")
    meta = Metadata.model_validate_json(manifest.read_text())
    if len(meta.frames) != 16 or (meta.calibration and meta.calibration.classroom):
        raise ValueError("Expected 16 non-classroom views")
    files = {}
    for frame in meta.frames:
        path = folder / frame.filename
        if path.is_symlink() or path.name != frame.filename:
            raise ValueError("Invalid image name")
        files[frame.filename] = path.read_bytes()
    return meta, files


def compare(model, meta, files, reverse=False):
    size = sum(map(len, files.values()))
    runs = []
    summaries = []
    for enabled in ((True, False) if reverse else (False, True)):
        counts = Counter()
        with ExitStack() as stack:
            if not enabled:
                stack.enter_context(patch.object(model, "passage_tensor", None))
            for name in ("select", "validate", "recover"):
                wrapped = trace(getattr(recovery, name), counts)
                stack.enter_context(patch.object(recovery, name, wrapped))
            start = perf_counter()
            # process consumes its dictionary as the images are decoded.
            result, _ = process(meta, files.copy(), size, "offline", "edge", model, {})
            elapsed = perf_counter() - start
        runs.append({k: result[k] for k in ("geometry", "openings", "furniture")})
        summaries.append(
            {
                "enabled": enabled,
                "seconds": round(elapsed, 2),
                "proposals": counts["proposals"],
                "selected": counts["select"],
                "validated": counts["validate"],
                "recovered": counts["recover"],
                "openings": len(result["openings"]),
                "items": len(result["furniture"]),
            }
        )
    return {"runs": summaries, "same_plan": runs[0] == runs[1]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folders", type=Path, nargs="+")
    args = parser.parse_args()
    os.environ["ROOMLEGO_RECOVER_PASSAGES"] = "1"
    model = Assisted(Yolo())
    for i, folder in enumerate(args.folders):
        try:
            meta, files = load_capture(folder)
        except (ValueError, OSError):
            raise SystemExit(f"Invalid capture {i + 1}") from None
        report = compare(model, meta, files, reverse=bool(i % 2))
        print(json.dumps({"case": i + 1, **report}), flush=True)


if __name__ == "__main__":
    main()
