#!/bin/sh
set -eu

cache="${TMPDIR:?}/rl13sam"
uv venv --python 3.12 "$cache"
uv pip install --no-config --python "$cache/bin/python" \
    mlx-vlm==0.8.6 mlx==0.33.0 transformers==5.27.1 numpy==2.6.0 \
    pillow==13.0.0 opencv-python==5.1.0.95

sam=https://huggingface.co/mlx-community/sam3.1-bf16/resolve/a992e302ea9b0f03f41dfd93414a4fd0e818f65b
clip=https://huggingface.co/openai/clip-vit-base-patch32/resolve/3d74acf9a28c67741b2f4f2ea7635f0aaf6f0268
cd "$cache"
curl -qfsSL --max-filesize 1000000 "$sam/config.json" -o config.json
for file in merges.txt vocab.json; do
    curl -qfsSL --max-filesize 3000000 "$clip/$file" -o "$file"
done
curl -qfsSL --max-filesize 3493016552 "$sam/model.safetensors" -o model.safetensors
echo 'a1b1c19dcc9bdd68438bcd74433fadc90740e73c37a1f386872672d134879c42  model.safetensors' | shasum -a 256 -c -
