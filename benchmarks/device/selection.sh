#!/usr/bin/env bash
# Check full-object selection with the real GPU and three offscreen synthetic blocks.
# Build assembleDebug first. No app launch, camera, sensor or network service.
set -euo pipefail
umask 077
serial=${1:?Specify the Android serial}
phone() { adb -s "$serial" "$@"; }
root=$(cd "$(dirname "$0")/../.." && pwd)
sdk=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
cache=${GRADLE_USER_HOME:-"$HOME/.gradle"}/caches/modules-2/files-2.1
build="$root/android/app/build/tmp/kotlin-classes"
tmp=$(mktemp -d)
remote=""
cleanup() {
  if [[ -n "$remote" ]]; then phone shell "rm -r $remote"; fi
  rm -r "$tmp"
}
trap cleanup EXIT
mkdir "$tmp/it" "$tmp/it/roomlego"
cp "$build"/debug/it/roomlego/{Bounds,Point,View3D*,Orbit3D*,ViewMode3D*,Layer3D*,Scene3D,Frame3D,Volume3D,Mesh3D,PreparedScene,Renderer3D*,PlanElement*}.class "$tmp/it/roomlego/"
stdlib=("$cache"/org.jetbrains.kotlin/kotlin-stdlib/2.1.20/*/kotlin-stdlib-2.1.20.jar)
javac --release 8 -cp "$tmp:$sdk/platforms/android-35/android.jar:${stdlib[0]}" -d "$tmp" "$root/benchmarks/device/SelectionProbe.java"
cd "$tmp"
jar cf tests.jar it
"$sdk/build-tools/35.0.0/d8" --min-api 26 --lib "$sdk/platforms/android-35/android.jar" \
    --output suite.jar tests.jar \
    "${stdlib[0]}"
name="/data/local/tmp/roomlego-selection-${tmp##*.}"
[[ "$name" =~ ^/data/local/tmp/roomlego-selection-[a-zA-Z0-9]+$ ]]
phone shell mkdir -m 700 "$name"
remote=$name
phone push suite.jar "$remote/suite.jar" >/dev/null
phone shell "chmod 444 $remote/suite.jar && CLASSPATH=$remote/suite.jar app_process /system/bin it.roomlego.SelectionProbe"
