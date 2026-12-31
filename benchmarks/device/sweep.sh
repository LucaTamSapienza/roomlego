#!/usr/bin/env bash
# Run only pure Kotlin capture and measurement tests with synthetic input on the connected Android runtime.
# Build testDebugUnitTest first. No app launch, camera, sensor or network service.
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
cp "$build"/debug/it/roomlego/{Aim,ClipPoint,FloorPoint,FloorProjection,FloorMeasurementKt,RulerLine,RulerDrawing,CaptureField,Dimensions,Dwell,Exposure,FrameQuality,HoldHistory,HoldReading,OrientationKt,Pose*,Selected,SensorClock,Sweep*,TimedPose,VideoSync}.class "$tmp/it/roomlego/"
cp "$build"/debugUnitTest/it/roomlego/{Sweep,VideoGuide,VideoTiming,WallCapture,FloorMeasurement,AcquisitionGuide,MeasureProjection}Test*.class "$tmp/it/roomlego/"
cd "$tmp"
jar cf tests.jar it
"$sdk/build-tools/35.0.0/d8" --min-api 26 --lib "$sdk/platforms/android-35/android.jar" \
    --output suite.jar tests.jar \
    "$cache"/org.jetbrains.kotlin/kotlin-stdlib/2.1.20/*/kotlin-stdlib-2.1.20.jar \
    "$cache"/junit/junit/4.13.2/*/junit-4.13.2.jar \
    "$cache"/org.hamcrest/hamcrest-core/1.3/*/hamcrest-core-1.3.jar
name="/data/local/tmp/roomlego-sweep-${tmp##*.}"
[[ "$name" =~ ^/data/local/tmp/roomlego-sweep-[a-zA-Z0-9]+$ ]]
phone shell mkdir -m 700 "$name"
remote=$name
phone push suite.jar "$remote/suite.jar" >/dev/null
phone shell "chmod 444 $remote/suite.jar && CLASSPATH=$remote/suite.jar app_process /system/bin org.junit.runner.JUnitCore it.roomlego.SweepTest it.roomlego.VideoGuideTest it.roomlego.VideoTimingTest it.roomlego.WallCaptureTest it.roomlego.FloorMeasurementTest it.roomlego.AcquisitionGuideTest it.roomlego.MeasureProjectionTest"
