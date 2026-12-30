#!/usr/bin/env bash
set -euo pipefail
out=${1:?Output directory}
# This standalone entry point changes test settings and runs synthetic
# instrumentation. A paired caller is not a substitute for its own guard.
[[ "${AKSARA_DISPOSABLE_EMULATOR:-}" == 1 && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || {
  echo 'Refusing performance measurement outside a disposable emulator' >&2; exit 2;
}
mkdir -p "$out"
# Keep raw component memory evidence separate from timed startup measurements.
snapshot() {
  if ! bash android-native/ci/capture-resource-snapshot.sh "$out/resources/$1"; then
    printf "%s\n" "Snapshot $1 unavailable; see raw evidence" >> "$out/resource-snapshot-errors.txt"
  fi
}
package=io.renaissance.dev
component=$package/my.aksara.nativeapp.MainActivity
# Device conditions are actual values returned by the emulator; never
# interpret emulator battery/thermal sensors as physical power evidence.
conditions() {
  local label=$1 dir="$out/device-conditions/$1"
  mkdir -p "$dir"
  date -u +'%Y-%m-%dT%H:%M:%S.%NZ' > "$dir/utc.txt"
  for service in battery thermalservice power; do
    timeout 8 adb shell dumpsys "$service" > "$dir/$service.txt" 2> "$dir/$service-error.txt" || true
  done
  timeout 8 adb shell dumpsys batterystats "$package" > "$dir/batterystats.txt" 2> "$dir/batterystats-error.txt" || true
}
cpu_marker= cpu_pid=
cpu_stop() {
  if [[ -n "$cpu_marker" ]]; then
    rm -f "$cpu_marker"
    # Sampler failure is a missing metric, not a workload failure or zero CPU.
    wait "$cpu_pid" || printf '%s\n' "CPU sampler failed: $cpu_marker" >> "$out/resource-snapshot-errors.txt"
    cpu_marker= cpu_pid=
  fi
}
trap 'cpu_stop' EXIT
cpu_start() {
  local label=$1
  cpu_marker="$out/.cpu-$label-active"
  : > "$cpu_marker"
  bash android-native/ci/capture-process-cpu.sh "$out/cpu-phases/$label" "$cpu_marker" &
  cpu_pid=$!
}
adb shell getprop > "$out/device-properties.txt"
adb shell dumpsys display > "$out/display.txt"
adb shell cat /proc/cpuinfo > "$out/cpuinfo.txt"
adb shell cat /proc/meminfo > "$out/device-memory.txt"
adb shell dumpsys thermalservice > "$out/thermal-before.txt"
adb shell dumpsys battery > "$out/battery-before.txt"
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$setting" 1
done
adb shell settings put system font_scale 1.0
adb shell settings put secure immersive_mode_confirmations confirmed
launch() {
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$component"
}
for repetition in $(seq 1 10); do
  adb shell am force-stop "$package"
  launch > "$out/cold-$repetition.txt"
  sleep 4
  if [[ "$repetition" == 1 || "$repetition" == 10 ]]; then snapshot "cold-$repetition"; fi
  adb shell input keyevent KEYCODE_HOME
  sleep 1
  launch > "$out/hot-$repetition.txt"
  sleep 1
  if [[ "$repetition" == 1 || "$repetition" == 10 ]]; then snapshot "hot-$repetition"; fi
  if ! adb shell pidof "$package" > "$out/warm-pid-before-$repetition.txt"; then
    echo "warm-$repetition: target process absent before warm launch; inspect launch activity and permission state" >&2
    exit 1
  fi
  # Android 12+ Back on a root launcher activity only backgrounds the task.
  # CLEAR_TASK | NEW_TASK recreates the activity while retaining the process.
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
    -f 0x10008000 -n "$component" > "$out/warm-$repetition.txt"
  if ! adb shell pidof "$package" > "$out/warm-pid-after-$repetition.txt"; then
    echo "warm-$repetition: target process absent after warm launch" >&2
    exit 1
  fi
  sleep 4
  if [[ "$repetition" == 1 || "$repetition" == 10 ]]; then snapshot "warm-$repetition"; fi
done
snapshot idle-after-10-launch-cycles
# Distinct settled foreground idle window, outside timed cold/warm/hot launches.
conditions idle-before
cpu_start idle-foreground
sleep 10
cpu_stop
conditions idle-after
adb shell dumpsys gfxinfo "$package" framestats > "$out/startup-framestats.txt"
adb shell dumpsys meminfo "$package" > "$out/meminfo.txt"
adb shell dumpsys cpuinfo > "$out/cpuinfo-processes.txt"
adb shell dumpsys jobscheduler > "$out/jobscheduler.txt"
adb shell dumpsys alarm > "$out/alarms.txt"
adb shell dumpsys batterystats "$package" > "$out/batterystats.txt"
adb shell dumpsys thermalservice > "$out/thermal-after.txt"
adb shell dumpsys package "$package" > "$out/package.txt"
adb shell run-as "$package" du -sk . > "$out/app-private-footprint.txt"
apk_path=$(adb shell pm path "$package" | head -1 | tr -d '\r' | cut -d: -f2)
code_dir=${apk_path%/*}
adb shell run-as "$package" du -sk "$code_dir" . > "$out/installed-code-and-private.txt"
if [ -n "${APK_PATH:-}" ]; then
  stat -c %s "$APK_PATH" > "$out/apk-bytes.txt"
  sha256sum "$APK_PATH" > "$out/apk-sha256.txt"
fi
if [ -n "${TEST_APK_PATH:-}" ]; then
  stat -c %s "$TEST_APK_PATH" > "$out/test-apk-bytes.txt"
  sha256sum "$TEST_APK_PATH" > "$out/test-apk-sha256.txt"
fi
for repetition in 1 2 3; do
  result="$out/streaming-$repetition.txt"
  conditions "stream-$repetition-before"
  cpu_start "stream-$repetition"
  adb shell top -b -n 10 -d 1 > "$out/streaming-cpu-$repetition.txt" &
  cpu_sampler=$!
  # Observe selected resource state during the identical synthetic workload in both A and B.
  (sleep 5; snapshot "stream-$repetition-mid") &
  resource_sampler=$!
  adb shell am instrument -w -r -e class my.aksara.nativeapp.PerformanceFixtureTest \
    io.renaissance.dev.test/androidx.test.runner.AndroidJUnitRunner > "$result"
  cpu_stop
  conditions "stream-$repetition-after"
  wait "$cpu_sampler"
  wait "$resource_sampler"
  cat "$result"
  grep -Eq '^OK \([0-9]+ tests?\)' "$result"
  adb pull "/sdcard/Android/data/$package/files/streaming-render-fixture.json" "$out/streaming-$repetition.json"
  adb shell dumpsys gfxinfo "$package" framestats > "$out/streaming-framestats-$repetition.txt"
done
# The historical 1.89 GiB RSS was associated with BackupRestoreTest, not an
# idle process. Exercise the identical existing real restore method from each
# paired APK/test set. Only on the guarded disposable emulator: this method
# uses synthetic encrypted stores and ordinary Android APIs, no owner data.
if [[ "${AKSARA_DISPOSABLE_EMULATOR:-}" == 1 && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]; then
  adb shell am force-stop "$package"
  conditions backup-before
  cpu_start backup-restore
  adb shell am instrument -w -r -e class 'my.aksara.nativeapp.feature.backup.BackupRestoreTest#conversationsAndMemoryComeBackMergedOrReplaced' \
    io.renaissance.dev.test/androidx.test.runner.AndroidJUnitRunner > "$out/backup-restore.txt" &
  backup_pid=$!
  for index in 1 2 3 4; do
    sleep 2
    if ! kill -0 "$backup_pid" 2>/dev/null; then break; fi
    snapshot "backup-restore-$index"
  done
  wait "$backup_pid"
  cpu_stop
  conditions backup-after
  cat "$out/backup-restore.txt"
  grep -Eq '^OK \(1 test\)' "$out/backup-restore.txt"
fi
adb logcat -d -b crash > "$out/crashes.txt"
python3 android-native/ci/summarize-resource-snapshots.py "$out/resources" "$out/resource-summary.json"
python3 android-native/ci/summarize-process-cpu.py "$out" "$out/cpu-and-conditions-summary.json"
python3 - "$out" <<'PY'
import json, math, pathlib, re, statistics, sys
root = pathlib.Path(sys.argv[1])
report = {'method': 'API35 debug emulator, animations 1x; 10 launches per mode; 3 UI rendering trials. Software GPU; no physical-device/battery/voice-quality inference.'}
for mode in ('cold', 'warm', 'hot'):
    rows = []
    for i in range(1, 11):
        text = (root / f'{mode}-{i}.txt').read_text()
        if 'Status: ok' not in text:
            raise SystemExit(f'{mode}-{i}: launch did not succeed')
        activity = re.search(r'^Activity: (\S+)', text, re.M)
        if ((activity and activity.group(1) != 'io.renaissance.dev/my.aksara.nativeapp.MainActivity')
                or (not activity and mode != 'hot')):
            raise SystemExit(f'{mode}-{i}: unexpected or missing target activity')
        value = re.search(r'^TotalTime: (\d+)', text, re.M)
        if mode == 'warm':
            pid_before = (root / f'warm-pid-before-{i}.txt').read_text().strip()
            pid_after = (root / f'warm-pid-after-{i}.txt').read_text().strip()
            if not re.fullmatch(r'[1-9][0-9]*', pid_before) or pid_before != pid_after:
                raise SystemExit(f'warm-{i}: missing or changed process; sample is not a warm launch')
        rows.append(int(value.group(1)) if value else None)
    valid = [v for v in rows if v is not None]
    report[mode] = {'totalTimeMs': rows, 'medianMs': statistics.median(valid) if valid else None,
                    'note': 'Missing TotalTime is not treated as zero. Verify warm PID continuity from raw files.'}
report['streaming'] = []
for i in range(1, 4):
    trial = json.loads((root / f'streaming-{i}.json').read_text())
    frames = sorted(v for v in trial['frameTotalNs'] if v > 0)
    if not frames:
        raise SystemExit(f'streaming-{i}: no valid positive frame durations')
    gpu = [v for v in trial['frameGpuNs'] if v >= 0]
    counters = {}
    for name in ('art.gc.gc-count', 'art.gc.gc-time', 'art.gc.bytes-allocated', 'art.gc.bytes-freed'):
        before, after = trial['runtimeBefore'].get(name), trial['runtimeAfter'].get(name)
        counters[name] = int(after)-int(before) if before is not None and after is not None else None
    report['streaming'].append({'trial': i, 'frames': len(frames),
        'medianMs': statistics.median(frames)/1e6,
        'p95Ms': frames[math.ceil(len(frames)*.95)-1]/1e6,
        'p99Ms': frames[math.ceil(len(frames)*.99)-1]/1e6,
        'gpuMedianMs': statistics.median(gpu)/1e6 if gpu else None,
        'runtimeCounterDeltas': counters,
        'nativeHeapBytes': trial['nativeHeapBytes'], 'javaHeapUsedBytes': trial['javaHeapUsedBytes']})
memory = (root / 'meminfo.txt').read_text()
report['idleMemoryRawTotals'] = [line.strip() for line in memory.splitlines() if 'TOTAL' in line]
report['resourceSummaryFile'] = 'resource-summary.json' if (root/'resource-summary.json').is_file() else None
report['cpuAndConditionsSummaryFile'] = 'cpu-and-conditions-summary.json' if (root/'cpu-and-conditions-summary.json').is_file() else None
report['cpuAndConditionLimits'] = 'Per-PID sampled CPU intervals during settled foreground idle, synthetic streaming and backup; no startup CPU measurement (avoids timing interference), no physical power/battery/thermal claim.'
report['resourceSnapshots'] = sorted(str(path.relative_to(root)) for path in (root / 'resources').glob('*/status.txt'))
report['resourceSnapshotLimits'] = 'Raw per-PID meminfo/status/smaps when accessible; concurrent probe overhead applies equally and is not a leak verdict. Do not sum RSS across processes or invent missing values.'
report['backupRestore'] = None
backup = root/'backup-restore.txt'
if backup.exists():
    text = backup.read_text()
    if not re.search(r'^OK \(1 test\)', text, re.M):
        raise SystemExit('Real backup restore instrumentation did not pass')
    elapsed = re.search(r'^Time: ([0-9.]+)', text, re.M)
    report['backupRestore'] = {'result':'PASS','testElapsedSeconds':float(elapsed.group(1)) if elapsed else None,
        'sampledProcessSnapshots':sorted(str(path.relative_to(root)) for path in (root/'resources').glob('backup-restore-*/status.txt')),
        'note':'Existing Android real encrypted restore test; sampled, not peak RSS, and process may exit before capture.'}
footprint = (root / 'installed-code-and-private.txt').read_text().splitlines()
report['installedFootprintKiB'] = {'codeDirectory':int(footprint[0].split()[0]), 'appPrivate':int(footprint[1].split()[0]), 'note':'du code directory plus app-private data; excludes shared OS caches'}
report['startupFrameSummary'] = [line.strip() for line in (root / 'startup-framestats.txt').read_text().splitlines() if 'Total frames rendered:' in line or 'Janky frames:' in line]
if (root / 'apk-bytes.txt').exists():
    report['apkBytes'] = int((root / 'apk-bytes.txt').read_text())
    report['apkSha256'] = (root / 'apk-sha256.txt').read_text().split()[0]
if (root / 'test-apk-bytes.txt').exists():
    report['testApkBytes'] = int((root / 'test-apk-bytes.txt').read_text())
    report['testApkSha256'] = (root / 'test-apk-sha256.txt').read_text().split()[0]
(root / 'summary.json').write_text(json.dumps(report, indent=2))
print('AKSARA_PERFORMANCE_SUMMARY=' + json.dumps(report))
PY
