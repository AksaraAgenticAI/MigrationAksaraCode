"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const os=require("node:os");
const path=require("node:path");
const {spawnSync}=require("node:child_process");
const ci=path.join(__dirname,"../android-native/ci");
const source=fs.readFileSync(path.join(ci,"measure-performance.sh"),"utf8");
const parser=source.split("<<'PY'\n")[1]?.split("\nPY\n")[0];
assert.ok(parser,"Measurement parser missing");
function fixture(change) {
  const root=fs.mkdtempSync(path.join(os.tmpdir(),"aksara-performance-parser-"));
  try {
    const put=(name,value)=>fs.writeFileSync(path.join(root,name),value);
    for(const mode of ["cold","warm","hot"])for(let i=1;i<=10;i++)
      put(mode+"-"+i+".txt","Status: ok\nActivity: io.renaissance.dev/my.aksara.nativeapp.MainActivity\n"+(mode==="hot"&&i===1?"":"TotalTime: 100\n"));
    for(let i=1;i<=10;i++){
      put("warm-pid-before-"+i+".txt","123\n");put("warm-pid-after-"+i+".txt","123\n");
    }
    const trial={frameTotalNs:[-1,0,...Array.from({length:20},(_,i)=>(i+1)*1000000)],
      frameGpuNs:[-1],runtimeBefore:{},runtimeAfter:{},nativeHeapBytes:1024,javaHeapUsedBytes:2048};
    for(let i=1;i<=3;i++)put("streaming-"+i+".json",JSON.stringify(trial));
    put("meminfo.txt","TOTAL 100\n");
    put("installed-code-and-private.txt","100 code\n200 private\n");
    put("startup-framestats.txt","Total frames rendered: 20\n");
    if(change)change(put,trial);
    const run=spawnSync("python3",["-c",parser,root],{encoding:"utf8"});
    return {status:run.status,stderr:run.stderr,report:fs.existsSync(path.join(root,"summary.json"))?JSON.parse(fs.readFileSync(path.join(root,"summary.json"),"utf8")):null};
  } finally {fs.rmSync(root,{recursive:true,force:true});}
}
test("performance scripts are syntactically valid",()=>{
  for(const file of ["measure-performance.sh","measure-paired.sh","run-validation.sh","../../forge/performance-ci.sh"]){
    const run=spawnSync("bash",["-n",path.join(ci,file)],{encoding:"utf8"});
    assert.equal(run.status,0,run.stderr);
  }
});
test("measurement parser preserves missing launch values and exact valid nearest-rank p95 and p99",()=>{
  const result=fixture();
  assert.equal(result.status,0,result.stderr);
  assert.equal(result.report.hot.totalTimeMs[0],null);
  assert.equal(result.report.streaming[0].frames,20);
  assert.equal(result.report.streaming[0].p95Ms,19);
  assert.equal(result.report.streaming[0].p99Ms,20);
  assert.equal(result.report.streaming[0].gpuMedianMs,null);
});
test("measurement parser fails closed on missing or changed warm PID",()=>{
  for(const values of [["",""],["123","124"]]){
    const result=fixture(put=>{put("warm-pid-before-1.txt",values[0]);put("warm-pid-after-1.txt",values[1]);});
    assert.notEqual(result.status,0);
    assert.match(result.stderr,/missing or changed process/);
    assert.equal(result.report,null);
  }
});
test("measurement parser rejects a trial without valid frames",()=>{
  const result=fixture((put,trial)=>put("streaming-1.json",JSON.stringify({...trial,frameTotalNs:[-1,0]})));
  assert.notEqual(result.status,0);
  assert.match(result.stderr,/no valid positive frame durations/);
  assert.equal(result.report,null);
});

test("APK payload inventory counts compressed and uncompressed sizes without extracting",()=>{
  const script = [
    "import io, sys, zipfile",
    "sys.path.insert(0, sys.argv[1])",
    "from verify_local_generative_apk import payload_inventory",
    "buffer=io.BytesIO()",
    "with zipfile.ZipFile(buffer,'w') as z:",
    "    z.writestr('assets/', b'')",
    "    z.writestr('classes.dex', b'x'*100, compress_type=zipfile.ZIP_DEFLATED)",
    "    z.writestr('lib/arm64-v8a/libtest.so', b'y'*80)",
    "    z.writestr('assets/manifest.json', b'{}')",
    "with zipfile.ZipFile(buffer) as z:",
    "    result=payload_inventory(z)",
    "    assert result['groups']['dex']['uncompressed_bytes']==100",
    "    assert result['groups']['lib/arm64-v8a']['compressed_bytes']==80",
    "    assert result['groups']['assets']['entries']==1",
    "    assert result['uncompressed_payload_bytes']==182",
    "    assert result['compressed_payload_bytes']==sum(i.compress_size for i in z.infolist())",
    "    assert result['largest_entries'][0]['name']=='lib/arm64-v8a/libtest.so'",
  ].join("\n");
  const run=spawnSync("python3",["-c",script,ci],{encoding:"utf8",env:{...process.env,PYTHONDONTWRITEBYTECODE:"1"}});
  assert.equal(run.status,0,run.stderr);
});

test("build timing report preserves missing values and real receipts only",()=>{
  const script=[
    "import runpy, sys",
    "from pathlib import Path",
    "summarize=runpy.run_path(str(Path(sys.argv[1])/'build-performance-report.py'))['summarize']",
    "assert summarize([])['log_span_seconds'] is None",
    "report=summarize([",
    "  '2026-12-09T07:00:00.1000000Z start',",
    "  '2026-12-09T07:00:01Z echo Workstation reuse source: cache; valid=true',",
    "  '2026-12-09T07:00:02Z Workstation reuse source: artifact; valid=true',",
    "  '2026-12-09T07:07:14.1000000Z BUILD SUCCESSFUL in 7m 14s',",
    "  '2026-12-09T07:07:15.1000000Z BUILD FAILED in 1s'])",
    "assert report['log_span_seconds']==435",
    "assert report['workstation_reuse_receipts']==[{'source':'artifact','verified':True}]",
    "assert report['gradle_builds']==[{'outcome':'successful','duration_seconds':434},{'outcome':'failed','duration_seconds':1}]",
  ].join("\n");
  const run=spawnSync("python3",["-c",script,ci],{encoding:"utf8"});
  assert.equal(run.status,0,run.stderr);
});

test("startup parser rejects permission controller masquerading as successful launch",()=>{
  const result=fixture(put=>put("cold-2.txt","Status: ok\nActivity: com.google.android.permissioncontroller/com.android.permissioncontroller.permission.ui.GrantPermissionsActivity\nTotalTime: 0\n"));
  assert.notEqual(result.status,0);
  assert.match(result.stderr,/unexpected or missing target activity/);
  assert.equal(result.report,null);
});

test("disposable Android memory snapshots select exact target PIDs and preserve unavailable data",()=>{
  const root=fs.mkdtempSync(path.join(os.tmpdir(),"aksara-memory-snapshot-"));
  try {
    const adb=path.join(root,"adb");
    fs.writeFileSync(adb,`#!/bin/sh
case "$*" in
  'shell getprop ro.kernel.qemu') echo 1;;
  'shell getprop ro.product.cpu.abilist') echo x86_64;;
  'shell ps -A -o PID,NAME') printf 'PID NAME\\n10 io.renaissance.dev\\n11 io.renaissance.dev:music\\n12 io.renaissance.dev.test\\n13 com.other\\n';;
  'shell dumpsys meminfo -a 10'|'shell dumpsys meminfo -a 11') echo 'TOTAL PSS: 1234';;
  'shell cat /proc/10/status'|'shell cat /proc/11/status') echo 'VmRSS: 1234 kB';;
  'shell cat /proc/10/smaps_rollup'|'shell cat /proc/11/smaps_rollup') echo 'Permission denied' >&2; exit 1;;
  *) exit 8;;
esac
`,{mode:0o755});
    const script=path.join(ci,"capture-resource-snapshot.sh");
    const out=path.join(root,"snapshot");
    const env={...process.env,PATH:root+path.delimiter+process.env.PATH,AKSARA_DISPOSABLE_EMULATOR:"1"};
    const run=spawnSync("bash",[script,out],{encoding:"utf8",env});
    assert.equal(run.status,0,run.stderr);
    assert.deepEqual(fs.readdirSync(out).filter(v=>v.startsWith("pid-")).sort(),["pid-10","pid-11"]);
    assert.match(fs.readFileSync(path.join(out,"pid-10","identity.txt"),"utf8"),/same PID/);
    assert.match(fs.readFileSync(path.join(out,"pid-10","smaps_rollup-status.txt"),"utf8"),/unavailable/);
    assert.equal(fs.readFileSync(path.join(out,"pid-10","smaps_rollup.txt"),"utf8"),"");
    const denied=spawnSync("bash",[script,path.join(root,"denied")],{encoding:"utf8",env:{...env,AKSARA_DISPOSABLE_EMULATOR:"0"}});
    assert.equal(denied.status,2);
    assert.equal(fs.existsSync(path.join(root,"denied")),false);
  } finally {fs.rmSync(root,{recursive:true,force:true});}
});

test("paired backup benchmark uses existing real restore entry point and rejects a failing result",()=>{
  assert.match(source,/AKSARA_DISPOSABLE_EMULATOR[\s\S]*BackupRestoreTest#conversationsAndMemoryComeBackMergedOrReplaced/);
  const missing=fixture();
  assert.equal(missing.report.backupRestore,null);
  const valid=fixture(put=>put("backup-restore.txt","Time: 3.42\n\nOK (1 test)\n"));
  assert.equal(valid.status,0,valid.stderr);
  assert.equal(valid.report.backupRestore.testElapsedSeconds,3.42);
  const failed=fixture(put=>put("backup-restore.txt","FAILURES!!!\nTests run: 1, Failures: 1\n"));
  assert.notEqual(failed.status,0);
  assert.match(failed.stderr,/backup restore instrumentation did not pass/);
});

test("resource summary distinguishes per-PID RSS PSS USS, categories and missing identities",()=>{
  const script=`
import pathlib, tempfile, runpy
summarize=runpy.run_path(__import__('sys').argv[1])['summarize']
with tempfile.TemporaryDirectory() as tmp:
 root=pathlib.Path(tmp)
 first=root/'backup-restore-1'/'pid-10'; first.mkdir(parents=True)
 (first/'identity.txt').write_text('same PID and process name observed after capture')
 (first/'process-name.txt').write_text('io.renaissance.dev')
 (first/'status.txt').write_text('VmRSS: 900 kB\\nRssAnon: 400 kB\\nRssFile: 300 kB\\nRssShmem: 200 kB\\n')
 (first/'smaps_rollup.txt').write_text('Rss: 890 kB\\nPss: 700 kB\\nPrivate_Clean: 40 kB\\nPrivate_Dirty: 500 kB\\n')
 (first/'meminfo.txt').write_text('App Summary\\n Java Heap: 150 220\\n Graphics: 70 100\\n TOTAL PSS: 710 TOTAL RSS: 895 TOTAL SWAP PSS: 0\\n')
 second=root/'backup-restore-1'/'pid-11'; second.mkdir()
 (second/'identity.txt').write_text('same PID and process name observed after capture')
 (second/'meminfo.txt').write_text(' Pss Private Private SwapPss Rss\\n Total Dirty Clean Dirty Total\\n TOTAL 800 400 60 0 1000\\nApp Summary\\n Native Heap: 410 490\\n TOTAL PSS: 800 TOTAL RSS: 1000\\n')
 changed=root/'backup-restore-1'/'pid-12'; changed.mkdir()
 (changed/'identity.txt').write_text('target changed or identity unconfirmed')
 (changed/'status.txt').write_text('VmRSS: 8888 kB\\n')
 rows=summarize(root)['snapshots'][0]['processes']
 assert (rows[0]['rssKiB'],rows[0]['pssKiB'],rows[0]['ussKiB'])==(890,700,540)
 assert rows[0]['androidMeminfo']['categories']['Graphics']['pssKiB']==70
 assert rows[0]['procStatusKiB']['RssShmem']==200
 assert (rows[1]['rssKiB'],rows[1]['pssKiB'],rows[1]['ussKiB'])==(1000,800,460)
 assert rows[1]['ussSource']=='dumpsys_meminfo_private_clean_dirty'
 assert rows[2]['rssKiB'] is None and not rows[2]['identityConfirmed']
`;
  const result=spawnSync("python3",["-c",script,path.join(ci,"summarize-resource-snapshots.py")],{encoding:"utf8"});
  assert.equal(result.status,0,result.stderr);
});

test("offline Android benchmark admission waits for actual telephony, connectivity and Wi-Fi services",()=>{
 const script=fs.readFileSync(path.join(ci,"../../forge/performance-ci.sh"),"utf8");
 const admission=script.slice(script.indexOf("service_ready()"),script.indexOf("adb shell input keyevent 82"));
 assert.ok(admission.includes('service_ready phone && service_ready connectivity && service_ready wifi'));
 // No real emulator/ADB: exercise the actual admission shell with a service that appears late.
 const stub=`
set -euo pipefail
pid=$$
adb() {
  if [[ "$*" == 'shell service check phone' && ( ! -f "$CHECK" || "$NEVER" == 1 ) ]]; then
    echo 'Service phone: not found'
  else
    echo "Service $4: found"
  fi
}
sleep(){ echo ready > "$CHECK"; }
`;
 const r=spawnSync("bash",["-c",stub+"\n"+admission+"\n[[ -f \"$CHECK\" ]]"],{
   encoding:"utf8",env:{...process.env,CHECK:path.join(os.tmpdir(),"aksara-service-test-"+process.pid),NEVER:"0"}});
 try {
   assert.equal(r.status,0,r.stderr);
   const failed=spawnSync("bash",["-c",stub+"\n"+admission],{encoding:"utf8",
     env:{...process.env,CHECK:path.join(os.tmpdir(),"aksara-service-test-"+process.pid),NEVER:"1"}});
   assert.equal(failed.status,1);
   assert.match(failed.stderr,/service not ready: phone/);
 }
 finally { fs.rmSync(path.join(os.tmpdir(),"aksara-service-test-"+process.pid),{force:true}); }
 assert.ok(script.indexOf("service_ready phone")<script.indexOf("adb shell svc data disable"));
 assert.match(script,/settings get global airplane_mode_on/);
 assert.match(script,/grep -Fxq 'Wifi is disabled'/);
});
