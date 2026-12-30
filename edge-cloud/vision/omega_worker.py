"""One private in-memory sweep on Apple Silicon. Only cameras leave this process."""

import contextlib
import sys
from pathlib import Path

import numpy as np


def predict(weights):
    # Avoid materialising
    # the depth head. No checkpoint fetch, file output, EXIF or user fields.
    import io

    import mlx.core as mx
    from mlx_vlm.models.vggt_omega.generate import (
        VGGTOmegaPredictor,
        VGGTOmegaProcessor,
    )
    from mlx_vlm.utils import load_model

    batch = np.load(io.BytesIO(sys.stdin.buffer.read()), allow_pickle=False)
    if batch.dtype != np.uint8 or batch.ndim != 4 or batch.shape[0] != 16:
        raise ValueError("Invalid sweep")
    predictor = VGGTOmegaPredictor(
        load_model(weights),
        VGGTOmegaProcessor.from_pretrained(weights, image_resolution=384),
    )
    out = predictor.infer(list(batch))
    mx.eval(out["extrinsics"], out["intrinsics"])
    return (
        np.array(out["extrinsics"]),
        np.array(out["intrinsics"]),
        out["depth"].shape[-1],
    )


if __name__ == "__main__":
    with contextlib.redirect_stdout(sys.stderr):
        result = predict(Path(sys.argv[1]))
    np.savez(sys.stdout.buffer, ex=result[0], k=result[1], width=result[2])
