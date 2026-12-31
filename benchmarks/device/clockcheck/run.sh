#!/usr/bin/env bash
# Usage: run.sh SERIAL. Install a disposable timing-only test, then remove it.
set -euo pipefail
umask 077
serial=${1:?Specify the Android serial}
pkg=it.roomlego.clockcheck
phone() { adb -s "$serial" "$@"; }
existing=$(phone shell pm list packages "$pkg")
[[ -z "$existing" ]] || { echo "Test package already present" >&2; exit 1; }
sdk=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
tools="$sdk/build-tools/35.0.0"
lib="$sdk/platforms/android-35/android.jar"
src=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
installed=0
cleanup() {
  if [[ "$installed" = 1 ]]; then phone uninstall "$pkg"; fi
  rm -rf "$tmp"
}
trap cleanup EXIT
cd "$tmp"
sources=("$src/Check.java")
entry=Check
if [[ "${2:-}" = --camera-timing ]]; then
  sources+=("$src/CameraTiming.java")
  entry=CameraTiming
  sed '/<application/i\
    <uses-permission android:name="android.permission.CAMERA" />
' "$src/AndroidManifest.xml" | sed 's/android:name=".Check"/android:name=".CameraTiming"/' > AndroidManifest.xml
else
  cp "$src/AndroidManifest.xml" AndroidManifest.xml
fi
javac --release 8 -Xlint:-options -classpath "$lib" -d . "${sources[@]}"
"$tools/d8" --min-api 26 --lib "$lib" --output . it/roomlego/clockcheck/*.class
"$tools/aapt2" link -I "$lib" --manifest AndroidManifest.xml -o base.apk
zip -q base.apk classes.dex
"$tools/zipalign" 4 base.apk aligned.apk
keytool -genkeypair -keystore test.p12 -alias test -keyalg RSA -keysize 2048 -validity 1 \
  -storepass android -dname "CN=RoomLego Temporary Test" >/dev/null 2>&1
"$tools/apksigner" sign --ks test.p12 --ks-pass pass:android --out test.apk aligned.apk
phone install -g test.apk
installed=1
phone shell am instrument -w "$pkg/.$entry"
