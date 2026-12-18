#!/usr/bin/env bash
# The caller must create a fresh Linux network namespace with loopback only.
# All emulator and ADB processes live inside it. No credentials are required.
set -euo pipefail
[[ $# == 4 ]] || { echo "Usage: visual-ci.sh AVD APP_APK TEST_APK NEW_EVIDENCE_DIR" >&2; exit 2; }
avd=$1; app=$2; test=$3; out=$4
[[ -f "$app" && -f "$test" && ! -e "$out" ]] || exit 2
[[ "$(ip -o link show | wc -l)" == 1 && -z "$(ip route show default)" && -z "$(ip -6 route show default)" ]] || {
  echo "Refusing emulator without loopback-only host network namespace" >&2; exit 2;
}
[[ -r /dev/kvm && -w /dev/kvm ]] || { echo "KVM unavailable" >&2; exit 2; }
mkdir -p "$out"
capture="$out/capture"
ip -o link show > "$out/network-interfaces.txt"
ip route show table all > "$out/network-routes.txt"
ip -6 route show table all > "$out/network-routes-v6.txt"
emulator -version > "$out/emulator-version.txt" 2>&1
emulator -avd "$avd" -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data \
  -gpu swiftshader_indirect -accel on -no-metrics -timezone UTC > "$out/emulator.log" 2>&1 &
emulator_pid=$!
a() { adb -s emulator-5554 "$@"; }
wait_transport() {
  for ((attempt=1;attempt<=20;attempt++)); do
    kill -0 "$emulator_pid" || return 1
    if [[ "$(timeout 5 adb -s emulator-5554 get-state 2>/dev/null || true)" == device ]]; then return 0; fi
    sleep 2
  done
  echo "Emulator transport did not recover" >&2
  return 1
}
cleanup() {
  code=$?
  trap - EXIT
  # Keep diagnostics on failure without claiming a completed manifest.
  if [[ $code != 0 ]]; then
    timeout 15 adb -s emulator-5554 logcat -d -b crash > "$out/crash.log" 2>&1 || true
    timeout 15 adb -s emulator-5554 logcat -d -t 300 -s AndroidRuntime TestRunner > "$out/test-diagnostics.log" 2>&1 || true
  fi
  timeout 10 adb -s emulator-5554 emu kill >/dev/null 2>&1 || true
  kill "$emulator_pid" 2>/dev/null || true
  adb kill-server >/dev/null 2>&1 || true
  exit "$code"
}
trap cleanup EXIT
timeout 300 adb -s emulator-5554 wait-for-device
for ((i=0;i<180;i++)); do
  if [[ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  kill -0 "$emulator_pid"
  sleep 2
done
[[ "$(a shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || { echo "Emulator boot incomplete" >&2; exit 1; }
a shell input keyevent 82
a shell cmd connectivity airplane-mode enable
a shell svc wifi disable
a shell svc data disable
# Do not overwrite wifi_on: the Wi-Fi service owns the persisted state.
a shell settings put global mobile_data 0
a shell settings put system accelerometer_rotation 0
a shell settings put system user_rotation 0
a shell getprop ro.product.cpu.abi > "$out/abi.txt"
a shell getprop persist.sys.locale > "$out/locale.txt"
a shell getprop ro.build.fingerprint > "$out/fingerprint.txt"
FORGE_DISPOSABLE_OFFLINE_EMULATOR=yes bash forge/visual-offline.sh emulator-5554 "$app" "$test" "$capture"
# The neutral layout capture disables global animations for deterministic geometry.
# Restore them for Sara's separately recorded motion and lifecycle regression evidence.
wait_transport
a shell settings put global window_animation_scale 1
a shell settings put global transition_animation_scale 1
a shell settings put global animator_duration_scale 1
mkdir -p "$out/sara"
recording=/sdcard/Movies/sara-ui-motion.mp4
a shell mkdir -p /sdcard/Movies
a shell "screenrecord --time-limit 180 --bit-rate 4000000 $recording >/dev/null 2>&1 & echo \$!" > "$out/screenrecord.pid"
recording_pid="$(tr -d '\r' < "$out/screenrecord.pid")"
[[ "$recording_pid" =~ ^[0-9]+$ ]] || { echo "Could not start Android screenrecord" >&2; exit 1; }
sleep 2
suite_failed=0
for suite in VisualHostLifecycleTest NativeSessionPersistenceTest UnifiedNotificationEngineTest SaraMascotVisualTest WorkspaceTouchRegressionTest SaraScheduleIntentTest; do
  wait_transport
  if timeout 240 adb -s emulator-5554 shell am instrument -w -r \
    -e class "my.aksara.nativeapp.$suite" my.aksara.nativeapp.test/androidx.test.runner.AndroidJUnitRunner > "$out/$suite.txt" \
    && grep -Eq '^OK \([1-9][0-9]* tests?\)' "$out/$suite.txt"; then
    printf 'PASS %s\n' "$suite"
  else
    echo "::error::Android instrumentation failed: $suite"
    grep -E '^(Error in |There (was|were) |Tests run:|INSTRUMENTATION_STATUS: stack=)' "$out/$suite.txt" | head -15 || true
    suite_failed=1
  fi
done
a shell kill -INT "$recording_pid" >/dev/null 2>&1 || true
sleep 2
wait_transport
a pull "$recording" "$out/sara-ui-motion.mp4"
test -s "$out/sara-ui-motion.mp4"
for name in sara-light.png sara-dark.png sara-home-light.png sara-home-dark.png sara-island-light.png sara-island-dark.png sara-completion-light.png sara-completion-dark.png sara-return-light.png sara-return-dark.png sara-motion-0.png sara-motion-1.png sara-motion-2.png sara-motion-3.png sara-motion-4.png sara-motion-5.png; do
  remote="/sdcard/Android/data/my.aksara.nativeapp/files/sara-visual-evidence/$name"
  if adb -s emulator-5554 shell test -f "$remote"; then a pull "$remote" "$out/sara/$name"; fi
done
mkdir -p "$out/askesis"
for theme in light dark; do
  remote="/sdcard/Android/data/my.aksara.nativeapp/files/askesis-ui-evidence/askesis-$theme.png"
  if a shell test -f "$remote"; then a pull "$remote" "$out/askesis/askesis-$theme.png"; fi
done
# Preserve independent suite diagnostics and captures, but never package an APK
# or emit an acceptance summary when any instrumentation suite failed.
((suite_failed==0)) || exit 1
for theme in light dark; do test -s "$out/askesis/askesis-$theme.png"; done
python3 - "$out" <<'PY'
import hashlib, json, pathlib, re, sys
root = pathlib.Path(sys.argv[1])
manifest = root / "capture/visual-manifest.json"
report = json.loads(manifest.read_text())
assert len(report["captures"]) == 44
suites = []
for name in ("VisualHostLifecycleTest", "NativeSessionPersistenceTest", "UnifiedNotificationEngineTest", "SaraMascotVisualTest", "WorkspaceTouchRegressionTest", "SaraScheduleIntentTest"):
    log = root / (name + ".txt")
    raw = log.read_bytes()
    match = re.search(rb"^OK \(([1-9][0-9]*) tests?\)", raw, re.M)
    if not match:
        raise SystemExit("Instrumentation did not pass: " + name)
    suites.append({"suite": name, "tests": int(match.group(1)), "logSha256": hashlib.sha256(raw).hexdigest()})
result = {"schema": 1, "commit": report["commit"], "status": "capture-and-device-contracts-passed",
          "captures": len(report["captures"]), "manifestSha256": hashlib.sha256(manifest.read_bytes()).hexdigest(),
          "networkIsolation": "Linux network namespace with loopback only",
          "abi": (root/"abi.txt").read_text().strip(), "suites": suites,
          "saraMascotThemeCaptures": {}, "saraHomeThemeCaptures": {},
          "saraIslandThemeCaptures": {}, "saraCompletionCaptures": {}, "saraAnchorReturnCaptures": {},
          "saraMotionFrames": {}, "saraMotionRecordingSha256": "",
          "goldenComparison": "not-run-no-approved-matching-baseline",
          "limitations": ["Debug x86_64 emulator, not physical ARM64 Cortex or real sensors.",
                          "Capture evidence is a candidate baseline, not approved visual equivalence."]}
def hashes(names):
    return {name: hashlib.sha256((root/"sara"/name).read_bytes()).hexdigest()
            for name in names if (root/"sara"/name).is_file()}
result["askesisThemeCaptures"] = {
    theme: hashlib.sha256((root/"askesis"/("askesis-"+theme+".png")).read_bytes()).hexdigest()
    for theme in ("light", "dark")
}
result["saraMascotThemeCaptures"] = hashes(("sara-light.png", "sara-dark.png"))
result["saraHomeThemeCaptures"] = hashes(("sara-home-light.png", "sara-home-dark.png"))
result["saraIslandThemeCaptures"] = hashes(("sara-island-light.png", "sara-island-dark.png"))
result["saraCompletionCaptures"] = hashes(("sara-completion-light.png", "sara-completion-dark.png"))
result["saraAnchorReturnCaptures"] = hashes(("sara-return-light.png", "sara-return-dark.png"))
result["saraMotionFrames"] = hashes(tuple("sara-motion-"+str(index)+".png" for index in range(6)))
result["saraMotionRecordingSha256"] = hashlib.sha256((root/"sara-ui-motion.mp4").read_bytes()).hexdigest()
assert len(result["saraMascotThemeCaptures"]) == 2, "Missing Sara mascot Light/Dark Android screenshots"
assert len(result["saraHomeThemeCaptures"]) == 2, "Missing Sara home Light/Dark Android screenshots"
assert len(result["saraIslandThemeCaptures"]) == 2, "Missing Dynamic Island Light/Dark Android screenshots"
assert len(result["saraCompletionCaptures"]) == 2, "Missing Sara completion Light/Dark Android screenshots"
assert len(result["saraAnchorReturnCaptures"]) == 2, "Missing Sara anchor return Light/Dark Android screenshots"
assert len(result["saraMotionFrames"]) == 6, "Missing Sara native motion sequence frames"
(root/"device-summary.json").write_text(json.dumps(result, indent=2)+"\n")
PY
