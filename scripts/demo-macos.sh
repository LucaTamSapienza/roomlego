#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")/.."
export ROOMLEGO_BIND=127.0.0.1 ROOMLEGO_BENCHMARK=1
export ROOMLEGO_EDGE_PORT=18800 ROOMLEGO_API_PORT=18880 ROOMLEGO_BENCHMARK_PORT=18801
compose=(docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml --profile benchmark)

adb_path() {
    if ! command -v adb >/dev/null; then
        echo "${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
    else
        echo adb
    fi
}

reverse_ports() {
    local adb=$1 serial=${2:-} mappings=${3:-}
    local port host transport endpoint target
    for port in 8000 8080 8001; do
        case "$port" in
            8000) host=$ROOMLEGO_EDGE_PORT ;;
            8080) host=$ROOMLEGO_API_PORT ;;
            8001) host=$ROOMLEGO_BENCHMARK_PORT ;;
        esac
        if [[ -z $serial ]]; then
            "$adb" reverse "tcp:$port" "tcp:$host"
            continue
        fi
        # ADB lists each mapping as transport, device endpoint, host endpoint.
        while read -r transport endpoint target; do
            [[ $endpoint == "tcp:$port" ]] && continue 2
        done <<< "$mappings"
        "$adb" -s "$serial" reverse --no-rebind "tcp:$port" "tcp:$host" >/dev/null 2>&1 || continue
    done
}

reconnect() {
    reverse_ports "$(adb_path)"
}

watch_usb() {
    local adb serial mappings
    adb=$(adb_path)
    trap 'exit 0' INT
    if ! serial=$("$adb" devices -l 2>/dev/null | awk '
        /[[:space:]]usb:/ { count++; if ($2 == "device") serial = $1 }
        END { if (count != 1 || !length(serial)) exit 1; print serial }
    '); then
        echo "Collega un solo telefono USB e autorizza il debug ADB." >&2
        return 1
    fi
    echo "Ripristino automatico degli inoltri USB attivo. Ctrl+C per uscire."
    while true; do
        if mappings=$("$adb" -s "$serial" reverse --list 2>/dev/null); then
            reverse_ports "$adb" "$serial" "$mappings"
        fi
        sleep 1
    done
}

case "${1:-start}" in
    start)
        weights=edge-cloud/vision/weights
        export VISION_BACKEND=yolo
        for file in yolov8l-worldv2.pt vocabulary.pt depth/config.json \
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
    watch)
        watch_usb
        ;;
    stop)
        "${compose[@]}" stop benchmark vision api
        ;;
    *)
        echo "Uso: $0 [start|reconnect|watch|stop]" >&2
        exit 2
        ;;
esac
