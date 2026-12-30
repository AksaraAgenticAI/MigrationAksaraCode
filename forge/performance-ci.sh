#!/usr/bin/env bash
# Reuse the established A-B-A driver inside a disposable loopback-only emulator.
set -euo pipefail
[[ $# == 2 || $# == 4 ]] || { echo "Usage: performance-ci.sh AVD NEW_LOG_DIR [BASELINE_ROOT CANDIDATE_ROOT]" >&2; exit 2; }
avd=$1; logs=$2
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
# BOOT_COMPLETED can precede the telephony service on a cold API35 image.
# Do not admit a measurement until the services used by the offline setup exist.
service_ready() {
  [[ "$(adb shell service check "$1" 2>/dev/null | tr -d '\r')" == "Service $1: found" ]]
}
for ((i=0;i<60;i++)); do
  if service_ready phone && service_ready connectivity && service_ready wifi; then break; fi
  kill -0 "$pid"
  sleep 2
done
for name in phone connectivity wifi; do
  service_ready "$name" || { echo "Emulator service not ready: $name" >&2; exit 1; }
done
adb shell input keyevent 82
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
# Keep both the existing isolated host network and real Android service restrictions.
[[ "$(adb shell settings get global airplane_mode_on | tr -d '\r')" == 1 ]] || exit 1
for ((i=0;i<30;i++)); do
  if grep -Fxq 'Wifi is disabled' <<< "$(adb shell cmd wifi status | tr -d '\r')"; then break; fi
  adb shell svc wifi disable
  sleep 2
done
grep -Fxq 'Wifi is disabled' <<< "$(adb shell cmd wifi status | tr -d '\r')" || exit 1
adb shell wm size 390x844
adb shell wm density 160
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell getprop ro.build.fingerprint > "$logs/device-fingerprint.txt"
if [[ $# == 4 ]]; then
  AKSARA_DISPOSABLE_EMULATOR=1 bash android-native/ci/measure-paired.sh "$logs/paired" "$3" "$4"
else
  AKSARA_DISPOSABLE_EMULATOR=1 bash android-native/ci/measure-paired.sh
fi
