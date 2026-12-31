#!/usr/bin/env bash
# Opt-in, disposable offline emulator only. Reuses existing VisualParityTest.
set -euo pipefail
if [[ $# != 4 || "${FORGE_DISPOSABLE_OFFLINE_EMULATOR:-}" != yes ]]; then
  echo "Usage: FORGE_DISPOSABLE_OFFLINE_EMULATOR=yes bash forge/visual-offline.sh emulator-PORT app.apk test.apk NEW_OUTPUT_DIR" >&2
  echo "Use a disposable emulator with host-enforced network isolation and no personal data." >&2
  exit 2
fi
serial=$1; app=$2; test=$3; out=$4
[[ "$serial" =~ ^emulator-[0-9]+$ && -f "$app" && -f "$test" && ! -e "$out" ]] || exit 2
a() { adb -s "$serial" "$@"; }
# ADB can briefly lose transport while the emulator changes display geometry.
# Retry only evidence transfer, never instrumentation or a failed assertion.
wait_transport() {
  for ((attempt=1;attempt<=20;attempt++)); do
    if [[ "$(timeout 5 adb -s "$serial" get-state 2>/dev/null || true)" == device ]]; then return 0; fi
    sleep 2
  done
  echo "Emulator transport did not recover" >&2
  return 1
}
pull_evidence() {
  local remote_path=$1 local_path=$2
  for ((attempt=1;attempt<=3;attempt++)); do
    wait_transport || return 1
    if timeout 60 adb -s "$serial" pull "$remote_path" "$local_path"; then return 0; fi
    [[ "$(timeout 5 adb -s "$serial" get-state 2>/dev/null || true)" != device ]] || return 1
  done
  return 1
}
# Host isolation is a prerequisite; these guest checks are additional safeguards.
# Android settings and radio services can settle asynchronously immediately after boot.
# Android's WifiSettingsStore persists 0 (disabled) or 3 (disabled in airplane
# mode). 1 and 2 mean enabled. Require the live Wi-Fi service to corroborate
# the disabled state; unknown/unavailable status must fail closed.
ready=false
for ((attempt=1;attempt<=30;attempt++)); do
  state="$(a get-state 2>/dev/null || true)"
  qemu="$(a shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r' || true)"
  airplane="$(a shell settings get global airplane_mode_on 2>/dev/null | tr -d '\r' || true)"
  wifi="$(a shell settings get global wifi_on 2>/dev/null | tr -d '\r' || true)"
  mobile="$(a shell settings get global mobile_data 2>/dev/null | tr -d '\r' || true)"
  wifi_status="$(a shell cmd wifi status 2>/dev/null | tr -d '\r' || true)"
  printf 'Offline preflight attempt=%s state=%q qemu=%q airplane=%q wifi=%q mobile=%q wifi_service=%q\n' "$attempt" "$state" "$qemu" "$airplane" "$wifi" "$mobile" "$wifi_status"
  if [[ "$state" == device && "$qemu" == 1 && "$airplane" == 1 && ( "$wifi" == 0 || "$wifi" == 3 ) && "$mobile" == 0 ]] &&
     grep -Fxq 'Wifi is disabled' <<< "$wifi_status"; then
    ready=true
    break
  fi
  sleep 2
done
[[ "$ready" == true ]] || { echo "Offline emulator preflight failed; refusing instrumentation" >&2; exit 2; }
mkdir -p "$out"
git rev-parse HEAD > "$out/source-commit.txt"
sha256sum "$app" "$test" > "$out/apk-sha256.txt"
a shell getprop ro.build.fingerprint > "$out/device-fingerprint.txt"
a shell getprop ro.build.version.sdk > "$out/api-level.txt"
a install -r "$app"
a install -r "$test"
trap 'a shell wm size reset >/dev/null || true; a shell wm density reset >/dev/null || true' EXIT
a shell wm density 160
a shell settings put system font_scale 1.0
a shell settings put global window_animation_scale 0
a shell settings put global transition_animation_scale 0
a shell settings put global animator_duration_scale 0
a shell settings put secure immersive_mode_confirmations confirmed
# Capture the operating system's starting window and the real welcome transition.
# Keep multiple actual frames because splash duration depends on startup speed.
mkdir -p "$out/branding-cold-start"
a shell am force-stop io.renaissance.dev
a shell input keyevent 3
a shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n io.renaissance.dev/my.aksara.nativeapp.MainActivity > "$out/branding-cold-start/start.txt" &
launch_pid=$!
for index in 0 1 2 3 4 5 6 7; do
  a exec-out screencap -p > "$out/branding-cold-start/frame-$index.png"
  sleep 0.12
done
wait "$launch_pid"
a shell am force-stop io.renaissance.dev
remote=/sdcard/Android/data/io.renaissance.dev/files/visual
# 393 dp is drawn at twice the density: rotating an odd pixel width crashed the emulator (SIGSEGV) on CI, and
# phones of this width have an even number of pixels. The third value is that scale; visual-evidence.py has the same.
for spec in '360 800 1' '390 844 1' '393 852 2' '412 915 1'; do
  read -r width height scale <<< "$spec"
  wait_transport
  a shell wm density "$((160*scale))"
  a shell wm size "$((width*scale))x$((height*scale))"
  a shell rm -rf "$remote"
  if ! a shell am instrument -w -r -e class my.aksara.nativeapp.VisualParityTest io.renaissance.dev.test/androidx.test.runner.AndroidJUnitRunner > "$out/test-$width.txt" 2>&1; then
    cat "$out/test-$width.txt" >&2
    exit 1
  fi
  if ! grep -Eq '^OK \([1-9][0-9]* tests?\)' "$out/test-$width.txt"; then
    cat "$out/test-$width.txt" >&2
    exit 1
  fi
  mkdir "$out/$width"
  pull_evidence "$remote/." "$out/$width/"
  for screen in welcome connection dashboard thinking attachments streaming chat; do
    [[ -s "$out/$width/$width-$screen.png" && -s "$out/$width/$width-$screen.capture.json" ]] || exit 1
  done
done
# Validate all existing instrumentation screenshots and semantics without inventing evidence.
python3 "$(dirname "${BASH_SOURCE[0]}")/visual-evidence.py" "$out" "$out/visual-manifest.json"
echo "Offline visual capture complete. Compare with an independently approved matching baseline; capture alone is not visual acceptance."
