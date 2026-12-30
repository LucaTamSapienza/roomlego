#!/usr/bin/env bash
# Optional MLX camera worker for noncommercial research on an Apple Silicon Mac.
set -euo pipefail
umask 077
root=${1:?Specify a private directory outside the checkout}
mkdir -p "$root"
cd "$root"
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "Choose a directory outside Git" >&2
  exit 1
fi
revision=fcae9f54b741f219279b9d3e7479b29fed1a2cb8
checkpoint=303bf130db6d76194be3b55ad94d0512bece05c1
base=https://huggingface.co/mlx-community/VGGT-Omega-1B-512-bf16/resolve/$checkpoint
fetch() {
  local url=$1 file=$2 digest=$3
  if [[ ! -e "$file" ]]; then
    curl -fsSL --retry 3 "$url" -o "$file.part"
    printf '%s  %s\n' "$digest" "$file.part" | shasum -a 256 -c -
    mv "$file.part" "$file"
  else
    printf '%s  %s\n' "$digest" "$file" | shasum -a 256 -c -
  fi
}
mkdir -p vggt
fetch "https://codeload.github.com/Neywa-Labs/mlx-vlm/tar.gz/$revision" vggt.tar.gz f8e9cb755b03239d6ceff48ef2df6182b93d3b579460370d3344a2bcf0b38f1c
fetch "$base/config.json" vggt/config.json 98673e189d7873324ac1111649743fc45992467495d30408cc546774228d32a4
fetch "$base/preprocessor_config.json" vggt/preprocessor_config.json 5d16b6d037f8ede206933f2f90e67e21fde84547cc7ae325bd732dc36b766cbb
fetch "$base/model.safetensors.index.json" vggt/model.safetensors.index.json 4d7d5da65422d65f67a1ba27759ac9f69cd70242f522b266f7a0643b13174d23
fetch "$base/model.safetensors" vggt/model.safetensors fb2143a6a1ddd365fc9a7b25edcd1df0da87e5cdae69a0b253be202ea2e4efdc
if [[ "${2:-}" = --verify-only ]]; then exit 0; fi
if [[ -e venv-vggt || -e mlx-vlm-$revision ]]; then
  echo "Use a fresh directory or --verify-only to check existing files" >&2
  exit 1
fi
tar -xzf vggt.tar.gz
uv venv --python 3.12 venv-vggt
uv pip install --python venv-vggt/bin/python "./mlx-vlm-$revision" mlx==0.33.0 numpy==2.6.0 pillow==13.0.0 transformers==5.27.1
venv-vggt/bin/python -I -c 'from mlx_vlm.models.vggt_omega.generate import VGGTOmegaPredictor'
