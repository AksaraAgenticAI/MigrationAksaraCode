#!/usr/bin/env bash
# Reuse the established A-B-A driver inside a disposable loopback-only emulator.
# With APK_DIR it compares head with base on this one emulator and records the baseline profile of head instead.
set -euo pipefail
[[ $# == 2 || $# == 3 ]] || { echo "Usage: performance-ci.sh AVD NEW_LOG_DIR [APK_DIR]" >&2; exit 2; }
avd=$1; logs=$2; apks=${3:-}
if [[ -n "$apks" ]]; then
  for file in head-debug base-debug head-benchmark base-benchmark fixtures macrobenchmark; do
    [[ -f "$apks/$file.apk" ]] || { echo "Missing $file.apk" >&2; exit 2; }
  done
fi
[[ ! -e "$logs" && "$(ip -o link show | wc -l)" == 1 && -z "$(ip route show default)" && -z "$(ip -6 route show default)" ]] || exit 2
[[ -r /dev/kvm && -w /dev/kvm ]] || exit 2
mkdir -p "$logs"
ip -o link show > "$logs/network.txt"
export ANDROID_SERIAL=emulator-5554
emulator -avd "$avd" -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data -gpu lavapipe -accel on -no-metrics -timezone UTC > "$logs/emulator.log" 2>&1 &
pid=$!
cleanup() {
  code=$?
  trap - EXIT
  timeout 15 adb logcat -d -b crash > "$logs/crash.log" 2>&1 || true
  [[ $code == 0 ]] || timeout 15 adb exec-out screencap -p > "$logs/last-screen.png" 2>/dev/null || true
  timeout 10 adb emu kill >/dev/null 2>&1 || true
  kill "$pid" 2>/dev/null || true
  adb kill-server >/dev/null 2>&1 || true
  exit "$code"
}
trap cleanup EXIT
timeout 300 adb wait-for-device
for ((i=0;i<180;i++)); do
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  kill -0 "$pid"
  sleep 2
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || exit 1
adb shell input keyevent 82
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell getprop ro.build.fingerprint > "$logs/device-fingerprint.txt"
if [[ -z "$apks" ]]; then
  adb shell wm size 390x844
  adb shell wm density 160
  AKSARA_DISPOSABLE_EMULATOR=1 bash android-native/ci/measure-paired.sh
  exit
fi

for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$setting" 1
done
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put secure show_ime_with_hard_keyboard 1
failed=0
# Runs one instrumentation and requires its own report of success; adb itself also succeeds for failed tests.
instrument() {
  local name=$1
  shift
  timeout 1800 adb shell am instrument -w -r "$@" > "$logs/$name.txt"
  if grep -Eq '^OK \([1-9][0-9]* tests?\)' "$logs/$name.txt"; then return 0; fi
  echo "::error::$name failed"
  grep -m1 -A15 'stack=' "$logs/$name.txt" || tail -15 "$logs/$name.txt"
  timeout 15 adb exec-out screencap -p > "$logs/$name.png" || true
  failed=1
  return 1
}
replace() {
  adb uninstall "$1" >/dev/null 2>&1 || true
  adb install "$2"
}

adb install "$apks/macrobenchmark.apk"
media=/sdcard/Android/media/my.aksara.macrobenchmark
macro() {
  local name=$1 class=$2
  adb shell rm -rf "$media"
  instrument "$name" -e androidx.benchmark.suppressErrors EMULATOR,LOW-BATTERY \
    -e class "my.aksara.macrobenchmark.$class" my.aksara.macrobenchmark/androidx.test.runner.AndroidJUnitRunner || return 0
  for file in $(adb shell "find $media -name '*benchmarkData.json' -o -name '*baseline-prof.txt'" | tr -d '\r'); do
    adb pull "$file" "$logs/$name-$(basename "$file")"
  done
}
replace io.renaissance.benchmark "$apks/base-benchmark.apk"
pair='AksaraMacrobenchmark#coldStartup,my.aksara.macrobenchmark.AksaraMacrobenchmark#chatDashboardMotion'
macro base "$pair"
replace io.renaissance.benchmark "$apks/head-benchmark.apk"
macro head "$pair"
# The rest runs on its own, so that a failure there does not take the comparison with it.
rest=()
for test in coldStartupUncompiled coldStartupCompiled chatDashboardMotionUncompiled chatDashboardMotionCompiled chatKeyboardMotion; do
  rest+=("my.aksara.macrobenchmark.AksaraMacrobenchmark#$test")
done
list=$(IFS=,; echo "${rest[*]}")
macro head-more "${list#my.aksara.macrobenchmark.}"
macro profile AksaraBaselineProfileGenerator
adb uninstall io.renaissance.benchmark

# Head and base alternate, so a slow moment of the host does not fall on one of them alone.
output=/sdcard/Android/data/io.renaissance.dev/files
runner=io.renaissance.dev.test/androidx.test.runner.AndroidJUnitRunner
fixture=my.aksara.nativeapp.PerformanceFixtureTest#markdownReplyFixture
for round in 1 2; do
  for side in base head; do
    replace io.renaissance.dev "$apks/$side-debug.apk"
    replace io.renaissance.dev.test "$apks/fixtures.apk"
    for sample in 1 2; do
      if instrument "reply-$side-$round-$sample" -e class "$fixture" "$runner"; then
        adb pull "$output/markdown-reply-fixture.json" "$logs/reply-$side-$round-$sample.json"
      fi
    done
  done
done
python3 android-native/ci/summarize_performance.py "$logs"
exit "$failed"
