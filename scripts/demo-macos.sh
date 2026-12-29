#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")/.."
export ROOMLEGO_BIND=127.0.0.1 ROOMLEGO_BENCHMARK=1
export ROOMLEGO_EDGE_PORT=18800 ROOMLEGO_API_PORT=18880 ROOMLEGO_BENCHMARK_PORT=18801
compose=(docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml --profile benchmark)

reconnect() {
    local adb=adb
    if ! command -v adb >/dev/null; then
        adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
    fi
    "$adb" reverse tcp:8000 "tcp:$ROOMLEGO_EDGE_PORT"
    "$adb" reverse tcp:8080 "tcp:$ROOMLEGO_API_PORT"
    "$adb" reverse tcp:8001 "tcp:$ROOMLEGO_BENCHMARK_PORT"
}

case "${1:-start}" in
    start)
        weights=edge-cloud/vision/weights
        export VISION_BACKEND=yolo
        for file in yolov8s-worldv2.pt vocabulary.pt depth/config.json \
            depth/preprocessor_config.json depth/model.safetensors; do
            if [[ ! -s "$weights/$file" ]]; then
                echo "File mancante o vuoto: $weights/$file. Uso OpenCV."
                VISION_BACKEND=opencv
                break
            fi
        done
        echo "Vision: $VISION_BACKEND"
        "${compose[@]}" up --build -d --wait
        reconnect
        ;;
    reconnect)
        reconnect
        ;;
    stop)
        "${compose[@]}" stop benchmark vision api
        ;;
    *)
        echo "Uso: $0 [start|reconnect|stop]" >&2
        exit 2
        ;;
esac
