"""Evaluate using the even views, all views and adjacent reprojected boxes."""

import argparse
import json
from pathlib import Path
from unittest.mock import patch

import fragments
import general
import geometry
from app import Metadata
from compare import report
from link import associate_general
from models import Yolo
from quality import Assisted
from spike import burst_frames


def compare(meta, obs):
    out = {"control": report(meta, obs), "evens": report(meta, obs[::2])}
    group = geometry._groups

    def linked(views):
        return associate_general(group(views), obs, meta.capture_fov_deg)

    with patch.object(geometry, "_groups", linked):
        out["paired"] = report(meta, obs)
    with patch("compare.fuse", general.cuboids):
        out["solid"] = report(meta, obs)
        for blanket in (False, True):
            with fragments.filtered(blanket):
                out["blanket" if blanket else "selective"] = report(meta, obs)
    return out


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", nargs="+", type=Path)
    args = parser.parse_args()
    model = Assisted(Yolo())
    for i, folder in enumerate(args.archive):
        meta = Metadata.model_validate_json((folder / "metadata.json").read_text())
        obs = [
            (f, image.shape, model.analyze(image, f, meta))
            for f, image in burst_frames(folder)
        ]
        print(
            json.dumps({"scene": i, **compare(meta, obs)}, allow_nan=False), flush=True
        )
