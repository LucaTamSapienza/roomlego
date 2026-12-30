"""Online preparation only. Runtime consumes the frozen embeddings, never CLIP."""

import argparse
import hashlib
from urllib.request import urlretrieve

from models import WEIGHT_FILE, WEIGHTS, load_world
from vocabulary import PROMPTS, STRUCTURE

ASSETS = {
    WEIGHT_FILE: (
        "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8l-worldv2.pt",
        "276b618c2f04e6e08e32f085b3c0e8baf2dbffa46af5119b888423e859a6ee01",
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


BASE_DEPTH = {
    "config.json": "a4866557c087110f817d0f95f1e6f14abdaad22ac446a79450bb4dfe6fbf4128",
    "preprocessor_config.json": "533b16a60445d7cab5086d39b45f92be45624b977972c62d5984d93e98366063",
    "model.safetensors": "8b902f5d9a8c8a9520f3a8c6a00afe442b464eff5aaf0cb405d1da721cd9f79f",
}
BASE_URL = "https://huggingface.co/depth-anything/Depth-Anything-V2-Metric-Indoor-Base-hf/resolve/c6d9784685727bfc6d0a7b5452ce94afaee1e7f5/"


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

    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--quality",
        action="store_true",
        help="Include the additional indoor model for the Mac",
    )
    if parser.parse_args().quality:
        for name, digest in BASE_DEPTH.items():
            fetch(WEIGHTS / "depth-base" / name, BASE_URL + name, digest)

    for name, pair in ASSETS.items():
        fetch(WEIGHTS / name, *pair)
    for name, digest in DEPTH.items():
        fetch(
            WEIGHTS / "depth" / name,
            "https://huggingface.co/depth-anything/Depth-Anything-V2-Metric-Indoor-Small-hf/resolve/main/"
            + name,
            digest,
        )
    load_world()
    encoder, _ = clip.load(str(WEIGHTS / "ViT-B-32.pt"), device="cpu")
    with torch.inference_mode():
        normalize = torch.nn.functional.normalize
        labels = [word for synonyms in PROMPTS.values() for word in synonyms]
        embeddings = normalize(encoder.encode_text(clip.tokenize(labels)), dim=-1)
        groups = embeddings.split([len(words) for words in PROMPTS.values()])
        catalog = normalize(torch.stack([v.mean(0) for v in groups]), dim=-1)
        structure = normalize(encoder.encode_text(clip.tokenize(STRUCTURE)), dim=-1)

    temporary = WEIGHTS / "vocabulary.pt.tmp"
    torch.save(
        {
            "prompts": PROMPTS,
            "structure": STRUCTURE,
            "tensor": catalog.unsqueeze(0),
            "structure_tensor": structure.unsqueeze(0),
        },
        temporary,
    )
    temporary.replace(WEIGHTS / "vocabulary.pt")
