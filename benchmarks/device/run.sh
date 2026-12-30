#!/bin/bash
# Usage: run.sh SERIAL EDGE_WIFI_HOST PUBLIC_WIFI_CERT API_ORIGIN VISION_ORIGIN
set -euo pipefail
[[ $# == 5 && $2 =~ ^[0-9.]+$ && $4 =~ ^https://[a-z0-9.-]+\.run\.app$ &&
   $5 =~ ^https://[a-z0-9.-]+\.run\.app$ ]] || exit 2
grep -qx -- '-----BEGIN CERTIFICATE-----' "$3"
[[ $(grep -c -- '-----BEGIN' "$3") == 1 ]]
sdk=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
local_dir=$(mktemp -d)
phone() { adb -s "$1" "${@:2}"; }
remote="/data/local/tmp/roomlego-check-${local_dir##*.}"
[[ $remote =~ ^/data/local/tmp/roomlego-check-[a-zA-Z0-9]+$ ]] || exit 2
phone "$1" shell mkdir -m 700 "$remote"
trap 'phone "$1" shell "rm -r $remote"; rm -rf "$local_dir"' EXIT
"$JAVA_HOME/bin/javac" --release 8 -Xlint:-options -d "$local_dir" "$(dirname "$0")/RoomLegoProbe.java"
"$sdk/build-tools/35.0.0/d8" --min-api 26 --lib "$sdk/platforms/android-35/android.jar" \
    --output "$local_dir/probe.jar" "$local_dir/RoomLegoProbe.class"
phone "$1" push "$local_dir/probe.jar" "$remote/probe.jar" >/dev/null
phone "$1" push "$3" "$remote/edge.crt" >/dev/null
phone "$1" shell "chmod 444 $remote/probe.jar && CLASSPATH=$remote/probe.jar app_process /system/bin RoomLegoProbe $remote/edge.crt https://$2:18443 $4 $5"
