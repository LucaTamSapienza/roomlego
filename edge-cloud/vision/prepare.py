"""Online preparation only. Runtime consumes the frozen embeddings, never CLIP."""

import hashlib
from urllib.request import urlretrieve

from models import CLASSES, WEIGHTS, load_world

ASSETS = {
    "yolov8s-worldv2.pt": (
        "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8s-worldv2.pt",
        "9b2c17ab6124a913e9b3a5c170617920d91b0f01111a8479da69f00e2cf27792",
    ),
    "ViT-B-32.pt": (
        "https://openaipublic.azureedge.net/clip/models/40d365715913c9da98579312b702a82c18be219cc2a73407c4526f58eba950af/ViT-B-32.pt",
        "40d365715913c9da98579312b702a82c18be219cc2a73407c4526f58eba950af",
    ),
}
DEPTH = {
    "config.json": "0b1d9fc591693d16b864249a9cfcf5264c8c00be999c1643fa1c64dc105d55f8",
    "preprocessor_config.json": "533b16a60445d7cab5086d39b45f92be45624b977972c62d5984d93e98366063",
    "model.safetensors": "e990eb82fbf11b05b7813261196a2b841bdcf5a05f64396724a8987fa90504a3",
}


def fetch(path, url, expected):
    path.parent.mkdir(parents=True, exist_ok=True)
    if not path.exists():
        urlretrieve(url, path)
    with path.open("rb") as f:
        if hashlib.file_digest(f, "sha256").hexdigest() != expected:
            raise ValueError(f"Corrupt asset: {path}")


if __name__ == "__main__":
    import clip
    import torch

    for name, pair in ASSETS.items():
        fetch(WEIGHTS / name, *pair)
    for name, digest in DEPTH.items():
        fetch(
            WEIGHTS / "depth" / name,
            "https://huggingface.co/depth-anything/Depth-Anything-V2-Metric-Indoor-Small-hf/resolve/main/"
            + name,
            digest,
        )
    world = load_world()
    encoder, _ = clip.load(str(WEIGHTS / "ViT-B-32.pt"), device="cpu")
    with torch.inference_mode():
        vectors = encoder.encode_text(clip.tokenize(CLASSES))
        vectors = torch.nn.functional.normalize(vectors, dim=-1).unsqueeze(0)
    torch.save({"classes": CLASSES, "tensor": vectors}, WEIGHTS / "vocabulary.pt")
