#!/usr/bin/env bash
# The caller must create a fresh Linux network namespace with loopback only.
# All emulator and ADB processes live inside it. No credentials are required.
set -euo pipefail
[[ $# == 5 || $# == 6 ]] || { echo "Usage: visual-ci.sh AVD APP_APK|none TEST_APK NEW_EVIDENCE_DIR UPGRADE_DIR|none [all|capture|suites|suites-1|suites-2|suites-3|upgrade]" >&2; exit 2; }
avd=$1; app=$2; test=$3; out=$4; upgrade=$5
# CI runs the parts on separate machines at the same time; "all" runs everything here.
part=${6:-all}
case "$part" in
  all|upgrade) ;;
  capture|suites|suites-[123]) [[ "$app" != none ]] || { echo "$part needs the application" >&2; exit 2; } ;;
  *) echo "Unknown part: $part" >&2; exit 2 ;;
esac
[[ "$app" != none || "$upgrade" != none ]] || { echo "Nothing to verify" >&2; exit 2; }
[[ "$app" == none || ( -f "$app" && -f "$test" ) ]] || exit 2
[[ "$upgrade" == none || ( -f "$upgrade/n.apk" && -f "$upgrade/n1.apk" && -f "$upgrade/test.apk" ) ]] || exit 2
[[ ! -e "$out" ]] || exit 2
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
# SwiftShader, used before, crashed the emulator process (SIGSEGV) in three of four runs, each at another point.
# Lavapipe is the software renderer the emulator itself falls back to.
emulator -avd "$avd" -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data \
  -gpu lavapipe -accel on -no-metrics -timezone UTC > "$out/emulator.log" 2>&1 &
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
# On the CI image Wi-Fi came back after this script had turned it off (wifi_on=2, on in airplane mode), so one request
# is not enough. Asks again until the service says it is off; visual-offline.sh still decides whether to go on.
wifi_off() {
  for ((attempt=1;attempt<=30;attempt++)); do
    a shell svc wifi disable || true
    sleep 2
    if grep -Fxq 'Wifi is disabled' <<< "$(a shell cmd wifi status 2>/dev/null | tr -d '\r')"; then return 0; fi
  done
  echo "Wi-Fi did not turn off" >&2
  return 1
}
cleanup() {
  code=$?
  trap - EXIT
  # Keep diagnostics on failure without claiming a completed manifest.
  if [[ $code != 0 ]]; then
    timeout 15 adb -s emulator-5554 logcat -d -b crash > "$out/crash.log" 2>&1 || true
    # The emulator's own crash reports; it keeps them out of its log.
    find /tmp/android-* -maxdepth 4 -name '*.dmp' -newer "$out/emulator-version.txt" -size -64M -exec cp {} "$out/" \; 2>/dev/null || true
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
wifi_off
a shell svc data disable
# Do not overwrite wifi_on: the Wi-Fi service owns the persisted state.
a shell settings put global mobile_data 0
a shell settings put system accelerometer_rotation 0
a shell settings put system user_rotation 0
a shell getprop ro.product.cpu.abi > "$out/abi.txt"
a shell getprop persist.sys.locale > "$out/locale.txt"
a shell getprop ro.build.fingerprint > "$out/fingerprint.txt"
# One at a time: this check installs and removes io.renaissance, the suites below use io.renaissance.dev.
upgrade_failed=0
if [[ "$upgrade" != none ]]; then
  if timeout 900 python3 android-native/ci/validate_upgrade.py "$upgrade/n.apk" "$upgrade/n1.apk" "$upgrade/test.apk" \
      --version-code 1 --serial emulator-5554 > "$out/upgrade.txt" 2>&1; then
    echo "PASS upgrade from build N to N+1"
  else
    echo "::error::Upgrade continuity failed"
    tail -40 "$out/upgrade.txt"
    upgrade_failed=1
  fi
  rm -f "$upgrade"/*.apk
fi
[[ "$app" != none ]] || exit "$upgrade_failed"
wait_transport
wifi_off
# Follows the tests, so the last one before an emulator crash stays on record.
a logcat -v time -s TestRunner AndroidRuntime > "$out/test-progress.log" 2>&1 &
if [[ "$part" != suites* ]]; then
  FORGE_DISPOSABLE_OFFLINE_EMULATOR=yes bash forge/visual-offline.sh emulator-5554 "$app" "$test" "$capture"
else
  a install -r "$app"
  a install -r "$test"
  a shell settings put system font_scale 1.0
  a shell settings put secure immersive_mode_confirmations confirmed
fi
suites=()
suite_failed=0
if [[ "$part" != capture ]]; then
  # The neutral layout capture disables global animations for deterministic geometry.
  # Restore them for the workspace’s separately recorded motion and lifecycle regression evidence.
  wait_transport
  a shell settings put global window_animation_scale 1
  a shell settings put global transition_animation_scale 1
  a shell settings put global animator_duration_scale 1
  recording=/sdcard/Movies/workspace-ui-motion.mp4
  a shell mkdir -p /sdcard/Movies
  a shell "screenrecord --time-limit 180 --bit-rate 4000000 $recording >/dev/null 2>&1 & echo \$!" > "$out/screenrecord.pid"
  recording_pid="$(tr -d '\r' < "$out/screenrecord.pid")"
  [[ "$recording_pid" =~ ^[0-9]+$ ]] || { echo "Could not start Android screenrecord" >&2; exit 1; }
  sleep 2
  suites=(VisualHostLifecycleTest LiquidGlassOpticalGateTest NativeSessionPersistenceTest VoiceDetectorDeviceTest KeptTypefacesTest StreamSavedStateDeviceTest UnifiedNotificationEngineTest WorkspaceTouchRegressionTest InteractiveMotionTest feature.chat.ChatEdgeUiTest feature.sara.SaraOnScreenTest feature.voice.VoiceSessionDeviceTest feature.voice.VoicePageLightTest feature.voice.VoicePageDarkAndGlassTest feature.chat.SheetsOnScreenTest
    PortalLayoutTest BisikBrandingDeviceTest ConcatAppearanceDeviceTest ChatJourneyTest feature.chat.AdaptiveProvidersUiTest CameraPermissionJourneyTest
    CortexComposerPositionTest VisualEffectsTest DashboardAppsOpenTest AndromedaAppearanceDeviceTest MochyAppearanceDeviceTest AppearanceSnapshotContractTest AppearanceColdLightSetupTest AppearanceColdLightVerificationTest AppearanceColdDarkSetupTest AppearanceColdDarkVerificationTest AppearanceColdRestartSetupTest AppearanceColdRestartVerificationTest MusicNotificationTest feature.chat.MarkdownScrollTest SelectedTextTest feature.card.PoemCardTest
    feature.backup.BackupRestoreTest RestoreRecoveryDeviceTest feature.library.BookListenTest feature.chat.DreamingMemoryUiTest feature.graph.GraphUiTest)
  # The suites are divided by how long they take. Parts 2 and 3 name what they run; part 1 is everything else, so a new suite always runs.
  # The water is drawn on the CPU here, so it goes after a short suite: right after boot Android itself is still busy.
  second=(MusicNotificationTest VisualEffectsTest feature.graph.GraphUiTest feature.voice.VoicePageLightTest feature.voice.VoicePageDarkAndGlassTest)
  third=(DashboardAppsOpenTest AndromedaAppearanceDeviceTest MochyAppearanceDeviceTest AppearanceSnapshotContractTest AppearanceColdLightSetupTest AppearanceColdLightVerificationTest AppearanceColdDarkSetupTest AppearanceColdDarkVerificationTest AppearanceColdRestartSetupTest AppearanceColdRestartVerificationTest feature.chat.AdaptiveProvidersUiTest feature.chat.DreamingMemoryUiTest feature.sara.SaraOnScreenTest)
  case "$part" in
    suites-1)
      first=()
      for suite in "${suites[@]}"; do [[ " ${second[*]} ${third[*]} " == *" $suite "* ]] || first+=("$suite"); done
      suites=("${first[@]}") ;;
    suites-2) suites=("${second[@]}") ;;
    suites-3) suites=("${third[@]}") ;;
  esac
  for suite in "${suites[@]}"; do
    wait_transport
    if [[ "$suite" == AppearanceCold*VerificationTest ]]; then
      # Previous suite committed separate owner swatches; cold-start the actual
      # disposable APK and its hosted module processes without clearing data.
      a shell am force-stop io.renaissance.dev
    fi
    # Each wait inside a suite has its own limit and says what is missing. This one only ends a suite that hangs.
    if timeout 600 adb -s emulator-5554 shell am instrument -w -r \
      -e class "my.aksara.nativeapp.$suite" io.renaissance.dev.test/androidx.test.runner.AndroidJUnitRunner > "$out/$suite.txt" \
      && grep -Eq '^OK \([1-9][0-9]* tests?\)' "$out/$suite.txt"; then
      # How much memory the app held at the end: a suite that grows here is killed on a phone first.
      held=$(timeout 15 adb -s emulator-5554 logcat -d -b events 2>/dev/null | grep -aE 'am_kill.*,io\.renaissance\.dev,.*finished inst,' | tail -1 | grep -oE '[0-9]+\]?$' | tr -d ']' || true)
      printf 'PASS %s (%s MB)\n' "$suite" "$(( ${held:-0} / 1024 ))"
    else
      echo "::error::Android instrumentation failed: $suite"
      grep -E '^(Error in |There (was|were) |Tests run:|INSTRUMENTATION_STATUS: stack=)' "$out/$suite.txt" | head -15 || true
      # A test process that is killed or stops leaves no failed test, only how it ended.
      tail -8 "$out/$suite.txt" | cut -c1-400 || true
      timeout 15 adb -s emulator-5554 logcat -d -b all -v time 2>/dev/null | grep -aE 'lowmemorykiller|lmkd|am_kill|am_proc_died|am_crash|am_anr|Fatal signal|Process io\.renaissance|Killing [0-9]+:io\.renaissance' | tail -25 | cut -c1-300 || true
      timeout 15 adb -s emulator-5554 logcat -d -t 4000 -s TestRunner AksaraChatTiming AndroidRuntime DEBUG concat | tail -70 || true
      timeout 30 adb -s emulator-5554 logcat -d -v time > "$out/$suite-logcat.txt" 2>&1 || true
      suite_failed=1
    fi
  done
  timeout 30 adb -s emulator-5554 pull /sdcard/Android/data/io.renaissance.dev/files/evidence "$out/screens" >/dev/null 2>&1 || true
  a shell kill -INT "$recording_pid" >/dev/null 2>&1 || true
  sleep 2
  wait_transport
  a pull "$recording" "$out/workspace-ui-motion.mp4"
  test -s "$out/workspace-ui-motion.mp4"
  mkdir -p "$out/askesis"
  for theme in light dark; do
    remote="/sdcard/Android/data/io.renaissance.dev/files/askesis-ui-evidence/askesis-$theme.png"
    if a shell test -f "$remote"; then a pull "$remote" "$out/askesis/askesis-$theme.png"; fi
  done
fi
# Preserve independent suite diagnostics and captures, but never package an APK
# or emit an acceptance summary when any instrumentation suite failed.
((suite_failed==0 && upgrade_failed==0)) || exit 1
if [[ " ${suites[*]} " == *" AndromedaAppearanceDeviceTest "* ]]; then
  python3 forge/module-appearance-evidence.py "$out/screens" "$out/andromeda-module-appearance.json"
fi
# WorkspaceTouchRegressionTest draws these.
if [[ " ${suites[*]} " == *" WorkspaceTouchRegressionTest "* ]]; then
  for theme in light dark; do test -s "$out/askesis/askesis-$theme.png"; done
fi
FORGE_PART="$part" FORGE_COMMIT="$(git rev-parse HEAD)" python3 - "$out" "$upgrade" "${suites[@]}" <<'PY'
import hashlib, json, os, pathlib, re, runpy, sys
root = pathlib.Path(sys.argv[1])
manifest = root / "capture/visual-manifest.json"
part = os.environ["FORGE_PART"]
captures = None
if not part.startswith("suites"):
    report = json.loads(manifest.read_text())
    assert report["commit"] == os.environ["FORGE_COMMIT"]
    captures = len(report["captures"])
    assert captures == runpy.run_path("forge/visual-evidence.py")["CAPTURES"]
if part != "capture":
    assert len(sys.argv) > 3
suites = []
for name in sys.argv[3:]:
    log = root / (name + ".txt")
    raw = log.read_bytes()
    match = re.search(rb"^OK \(([1-9][0-9]*) tests?\)", raw, re.M)
    if not match:
        raise SystemExit("Instrumentation did not pass: " + name)
    suites.append({"suite": name, "tests": int(match.group(1)), "logSha256": hashlib.sha256(raw).hexdigest()})
status = ("capture-passed" if part == "capture" else "device-contracts-passed" if part.startswith("suites")
          else "capture-and-device-contracts-passed")
result = {"schema": 2, "part": part, "commit": os.environ["FORGE_COMMIT"], "status": status, "captures": captures,
          "manifestSha256": hashlib.sha256(manifest.read_bytes()).hexdigest() if captures else None,
          "networkIsolation": "Linux network namespace with loopback only",
          "abi": (root/"abi.txt").read_text().strip(), "suites": suites,
          "upgrade": "not-run" if sys.argv[2] == "none" else "passed",
          "goldenComparison": "not-run-no-approved-matching-baseline",
          "limitations": ["Debug x86_64 emulator, not physical ARM64 Cortex or real sensors.",
                          "Capture evidence is a candidate baseline, not approved visual equivalence."]}
if "AndromedaAppearanceDeviceTest" in sys.argv[3:]:
    result["moduleAppearanceEvidenceSha256"] = hashlib.sha256((root/"andromeda-module-appearance.json").read_bytes()).hexdigest()
if "CortexComposerPositionTest" in sys.argv[3:]:
    capture = runpy.run_path("forge/module-appearance-evidence.py")["capture"]
    result["cortexAppearanceCaptures"] = [capture(root/"screens", "andromeda-cortex-"+phase) for phase in ("ivory","dark","ivory-return")]
if "WorkspaceTouchRegressionTest" in sys.argv[3:]:
    result["askesisThemeCaptures"] = {
        theme: hashlib.sha256((root/"askesis"/("askesis-"+theme+".png")).read_bytes()).hexdigest()
        for theme in ("light", "dark")
    }
(root/"device-summary.json").write_text(json.dumps(result, indent=2)+"\n")
PY
