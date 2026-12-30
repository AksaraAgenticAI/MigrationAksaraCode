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
