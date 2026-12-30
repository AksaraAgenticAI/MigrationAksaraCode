#!/usr/bin/env bash
set -euo pipefail
# This harness uninstalls the target and its test APK repeatedly. Never run on
# a physical device or an emulator whose data must be preserved.
if [ "${AKSARA_DISPOSABLE_EMULATOR:-}" != "1" ] || [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ]; then
  echo "Refusing paired measurement: select a disposable emulator and set AKSARA_DISPOSABLE_EMULATOR=1." >&2
  exit 2
fi
out=${1:-docs/android-rebuild/visual-comparison/performance/paired}
baseline=${2:-android-native/baseline-artifact}
candidate=${3:-android-native/build-artifact}
mkdir -p "$out"
PYTHONDONTWRITEBYTECODE=1 python3 android-native/ci/test_summarize_process_cpu.py
install_pair() {
  local root=$1
  # Disposable CI emulator only. Independent builds use different debug keys.
  adb uninstall io.renaissance.dev.test >/dev/null 2>&1 || true
  adb uninstall io.renaissance.dev >/dev/null 2>&1 || true
  # First-run permission dialogs are not the startup workload. Grant runtime
  # permissions equally for A, B and A on this guarded disposable emulator.
  adb install -g "$root/outputs/apk/debug/app-debug.apk"
  adb install "$root/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
}
measure() {
  local root=$1 label=$2
  install_pair "$root"
  APK_PATH="$root/outputs/apk/debug/app-debug.apk" \
    TEST_APK_PATH="$root/outputs/apk/androidTest/debug/app-debug-androidTest.apk" \
    bash android-native/ci/measure-performance.sh "$out/$label"
}
measure "$baseline" baseline-before
measure "$candidate" final
measure "$baseline" baseline-after
install_pair "$candidate"
adb shell am start -W -n io.renaissance.dev/my.aksara.nativeapp.MainActivity > "$out/final-installed-launch.txt"
python3 - "$out" <<'PY'
import json,pathlib,statistics,sys
root=pathlib.Path(sys.argv[1])
before=json.loads((root/'baseline-before/summary.json').read_text())
after=json.loads((root/'baseline-after/summary.json').read_text())
final=json.loads((root/'final/summary.json').read_text())
controls=before['streaming']+after['streaming']
result={'method':'Same emulator A-B-A: baseline 3 trials, final 3 trials, baseline 3 trials. Fresh permission-granted installs, 1x animations, identical measurement driver. Debug software GPU; finite samples, no physical-device claim.','metrics':{}}
for field in ('medianMs','p95Ms','p99Ms','gpuMedianMs','nativeHeapBytes','javaHeapUsedBytes'):
 a=[row[field] for row in controls if row[field] is not None]
 b=[row[field] for row in final['streaming'] if row[field] is not None]
 result['metrics'][field]={'baseline':a,'final':b,'baselineMedian':statistics.median(a) if a else None,'finalMedian':statistics.median(b) if b else None}
for field in ('art.gc.bytes-allocated','art.gc.gc-count','art.gc.gc-time'):
 a=[r['runtimeCounterDeltas'][field] for r in controls if r['runtimeCounterDeltas'][field] is not None]
 b=[r['runtimeCounterDeltas'][field] for r in final['streaming'] if r['runtimeCounterDeltas'][field] is not None]
 result['metrics'][field]={'baseline':a,'final':b,'baselineMedian':statistics.median(a) if a else None,'finalMedian':statistics.median(b) if b else None}
result['resourceSummaryFiles']={label:folder+'/'+row['resourceSummaryFile'] if row.get('resourceSummaryFile') else None for label,folder,row in [('baselineBefore','baseline-before',before),('candidate','final',final),('baselineAfter','baseline-after',after)]}
result['cpuAndConditionsSummaryFiles']={label:folder+'/'+row['cpuAndConditionsSummaryFile'] if row.get('cpuAndConditionsSummaryFile') else None for label,folder,row in [('baselineBefore','baseline-before',before),('candidate','final',final),('baselineAfter','baseline-after',after)]}
result['backupRestore']={label:row.get('backupRestore') for label,row in [('baselineBefore',before),('candidate',final),('baselineAfter',after)]}
if any(row is None or row['result']!='PASS' for row in result['backupRestore'].values()):
 raise SystemExit('Paired real backup restore workload missing or failed')
result['startup']={mode:{'baselineBefore':before[mode],'final':final[mode],'baselineAfter':after[mode]} for mode in ('cold','warm','hot')}
# Separate actual APK bytes from installed footprint; never infer one from the other.
result['apk']={}
for label, row in [('baselineBefore', before), ('candidate', final), ('baselineAfter', after)]:
 result['apk'][label]={'bytes':row.get('apkBytes'),'sha256':row.get('apkSha256'),
                       'installedFootprintKiB':row.get('installedFootprintKiB'),
                       'testApkBytes':row.get('testApkBytes'),'testApkSha256':row.get('testApkSha256')}
a,b,c=(result['apk'][label] for label in ('baselineBefore','candidate','baselineAfter'))
if not a['sha256'] or a['sha256']!=c['sha256'] or a['bytes']!=c['bytes'] or not b['sha256'] or not a['testApkSha256'] or a['testApkSha256']!=c['testApkSha256'] or a['testApkBytes']!=c['testApkBytes'] or not b['testApkSha256']:
 raise SystemExit('A-B-A APK identity missing or baseline changed between passes')
if a['bytes'] is None or b['bytes'] is None:
 raise SystemExit('Missing APK size evidence')
result['apk']['candidateMinusBaselineBytes']=b['bytes']-a['bytes']
result['frameRegressionOutsideObservedControlRange']=statistics.median(r['p95Ms'] for r in final['streaming'])>max(r['p95Ms'] for r in controls)
(root/'comparison.json').write_text(json.dumps(result,indent=2))
print('AKSARA_PAIRED_COMPARISON='+json.dumps(result))
if result['frameRegressionOutsideObservedControlRange']:
 raise SystemExit('Final median p95 exceeds every baseline control trial; investigate before merging.')
PY
