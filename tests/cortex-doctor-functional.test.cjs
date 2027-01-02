const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');
const {spawnSync}=require('node:child_process');

// Doctor 3.0 runs real tools; these tests put deliberately broken tools on PATH and require FAIL, never PASS.
const foundation=path.join(__dirname,'../android-native/app/src/cortex/assets/cortex-foundation');
const script=path.join(foundation,'aksara-doctor-functional');
const doctor=fs.readFileSync(path.join(foundation,'aksara-doctor'),'utf8');
const functional=fs.readFileSync(script,'utf8');
const basics=['bash','sh','env','mkdir','mktemp','rm','cat','tr','cut','grep','timeout','sleep','wc','mv','ln','chmod','readlink','tail','tty','test'];

function sandbox(fakes){
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-doctor3-test-'));
  const bin=path.join(dir,'bin');
  fs.mkdirSync(bin);
  for(const name of basics){
    const real=spawnSync('/bin/sh',['-c','PATH=/usr/bin:/bin; command -v "$1"','x',name],{encoding:'utf8'}).stdout.trim();
    if(real.startsWith('/'))fs.symlinkSync(real,path.join(bin,name));
  }
  for(const [name,body] of Object.entries(fakes))fs.writeFileSync(path.join(bin,name),'#!/bin/bash\n'+body+'\n',{mode:0o755});
  return {dir,bin};
}
function doctor3(fakes,args){
  const box=sandbox(fakes);
  try{
    const r=spawnSync(path.join(box.bin,'bash'),[script,...args],{encoding:'utf8',timeout:60000,
      env:{PATH:box.bin,HOME:path.join(box.dir,'home'),TMPDIR:box.dir}});
    return {status:r.status,out:r.stdout+r.stderr};
  }finally{fs.rmSync(box.dir,{recursive:true,force:true});}
}
const line=(out,label)=>out.split('\n').find(l=>l.includes('] '+label+' ('))||'';

test('runtime probes pass on a working shell and isolate HOME without leaving the workspace behind',()=>{
  const box=sandbox({});
  const before=fs.readdirSync(box.dir);
  const r=spawnSync(path.join(box.bin,'bash'),[script,'quick','fs','process','bash'],{encoding:'utf8',timeout:60000,
    env:{PATH:box.bin,HOME:path.join(box.dir,'real-home'),TMPDIR:box.dir}});
  try{
    assert.equal(r.status,0,r.stdout+r.stderr);
    assert.match(line(r.stdout,'Runtime filesystem'),/^\[PASS\]/);
    assert.match(line(r.stdout,'Runtime processes'),/^\[PASS\]/);
    assert.match(line(r.stdout,'Bash'),/^\[PASS\]/);
    assert.deepEqual(fs.readdirSync(box.dir).sort(),before.sort(),'temporary workspace removed');
    assert.ok(!fs.existsSync(path.join(box.dir,'real-home')),'real HOME untouched');
  }finally{fs.rmSync(box.dir,{recursive:true,force:true});}
});

test('a tool that exits 0 without doing the work is FAIL, not PASS',()=>{
  const r=doctor3({python3:'exit 0',node:'exit 0',git:'echo "git version 9.9"; exit 0'},['quick','python','node','git']);
  assert.equal(r.status,1);
  for(const label of ['Python 3','Node.js','Git'])assert.match(line(r.out,label),/^\[FAIL\]/,label);
  assert.doesNotMatch(r.out,/\[PASS\]/);
});

test('compilers that succeed without producing a runnable program are FAIL',()=>{
  const r=doctor3({gcc:'exit 0','g++':'exit 0',rustc:'exit 0',javac:'exit 0',java:'exit 0'},['full','c','cpp','rust','java']);
  assert.equal(r.status,1);
  for(const label of ['C (GCC)','C++ (G++)','Rust','Java (JDK)'])assert.match(line(r.out,label),/^\[FAIL\].*(compile|javac)/,label);
});

test('a compiled program with the wrong output is FAIL at execution',()=>{
  const r=doctor3({gcc:'out=; while [ $# -gt 0 ]; do [ "$1" = -o ] && out=$2; shift; done; printf "#!/bin/sh\\necho WRONG\\n" > "$out"; chmod 755 "$out"'},['full','c']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'C (GCC)'),/^\[FAIL\].*execute/);
});

test('Go without GOROOT is FAIL with the real cause; an absent toolchain behind the wrapper is NOT INSTALLED',()=>{
  let r=doctor3({go:'echo "go: cannot find GOROOT directory: /data/app/lib/libcortex-exec.so" >&2; exit 2'},['full','go']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'Go'),/^\[FAIL\].*Go cannot find GOROOT/);
  r=doctor3({go:fs.readFileSync(path.join(foundation,'go'),'utf8').replace(/^#!.*\n/,'')},['full','go']);
  assert.equal(r.status,0);
  assert.match(line(r.out,'Go'),/^\[NOT INSTALLED\] Go \(optional\)/);
});

test('missing required tools fail the run; missing optional tools do not',()=>{
  let r=doctor3({},['quick','sqlite']);
  assert.equal(r.status,0);
  assert.match(line(r.out,'SQLite CLI'),/^\[NOT INSTALLED\].*\(optional\)/);
  r=doctor3({},['quick','node']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'Node.js'),/^\[NOT INSTALLED\] Node\.js \(required\)/);
  assert.match(r.out,/Summary: PASS 0 · FAIL 0 · DEGRADED 0 · LIMITED 0 · NOT INSTALLED 1/);
});

test('FFmpeg that writes nothing is FAIL; without ffprobe a real round trip is only DEGRADED',()=>{
  let r=doctor3({ffmpeg:'exit 0'},['full','ffmpeg']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'FFmpeg'),/^\[FAIL\].*encode/);
  r=doctor3({ffmpeg:'for last; do :; done; [ "$last" = - ] || printf data > "$last"'},['full','ffmpeg']);
  assert.equal(r.status,0);
  assert.match(line(r.out,'FFmpeg'),/^\[DEGRADED\].*ffprobe is not installed/);
});

// Reproduces the device fault: gh resolves its own path to the ELF loader, writes a helper that cannot run gh
// and still exits 0. Doctor 2.0 reported this as "gh auth setup-git failed (exit 0)".
const fakeGit=`
if [ "$1" = config ]; then cat "$GIT_CONFIG_GLOBAL" 2>/dev/null; exit 0; fi
if [ "$1" = credential ]; then
  helper=$(grep -v '^$' "$GIT_CONFIG_GLOBAL" | tail -n 1); exe=\${helper#!}; exe=\${exe%% *}
  "$exe" auth git-credential get; exit $?
fi
exit 0`;
const fakeGh=helperPath=>`
case "$1 $2" in
  "--version ") echo "gh version 2.46.0"; exit 0 ;;
  "auth setup-git") printf '\\n!%s auth git-credential\\n' "${helperPath}" > "$GIT_CONFIG_GLOBAL"; exit 0 ;;
  "auth git-credential") printf 'username=x-access-token\\npassword=%s\\n' "$GH_TOKEN"; exit 0 ;;
esac
exit 1`;

test('gh setup-git that exits 0 but writes a helper for another executable is a precise FAIL',()=>{
  const r=doctor3({git:fakeGit,gh:fakeGh('/data/app/lib/libcortex-exec.so')},['quick','gh']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'GitHub CLI'),/^\[FAIL\].*helper that runs \/data\/app\/lib\/libcortex-exec\.so, which is not GitHub CLI.*GH_PATH/);
  assert.doesNotMatch(r.out,/failed \(exit 0\)/);
});

test('gh helper that cannot return credentials to Git is FAIL; a full round trip is PASS without printing the token',()=>{
  let r=doctor3({git:fakeGit.replace('"$exe" auth git-credential get; exit $?','exit 0'),gh:fakeGh('$0')},['quick','gh']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'GitHub CLI'),/^\[FAIL\].*could not obtain credentials/);
  r=doctor3({git:fakeGit,gh:fakeGh('$0')},['quick','gh']);
  assert.equal(r.status,0,r.out);
  assert.match(line(r.out,'GitHub CLI'),/^\[PASS\].*git credential fill/);
  assert.doesNotMatch(r.out,/password=/);
});

test('gh setup-git that does not run is reported as an execution failure, distinct from configuration',()=>{
  const r=doctor3({git:fakeGit,gh:'echo "fork/exec /usr/bin/git: permission denied" >&2; exit 1'},['quick','gh']);
  assert.equal(r.status,1);
  assert.match(line(r.out,'GitHub CLI'),/^\[FAIL\].*did not run: EACCES/);
});

test('gh wrapper points GH_PATH at a stable gh path and keeps a valid user value',()=>{
  const box=sandbox({});
  try{
    const realDir=path.join(box.dir,'real');
    fs.mkdirSync(realDir);
    fs.writeFileSync(path.join(realDir,'gh'),'#!/bin/sh\nprintf "%s" "$GH_PATH"\n',{mode:0o755});
    fs.copyFileSync(path.join(foundation,'gh'),path.join(box.bin,'gh'));
    fs.chmodSync(path.join(box.bin,'gh'),0o755);
    const run=extra=>spawnSync(path.join(box.bin,'gh'),['auth','setup-git'],{encoding:'utf8',env:{PATH:box.bin+':'+realDir,...extra}});
    assert.equal(run({}).stdout,fs.realpathSync(path.join(box.bin,'gh')));
    const user=path.join(realDir,'gh');
    assert.equal(run({GH_PATH:user}).stdout,user);
    assert.equal(run({GH_PATH:'/nonexistent/gh'}).stdout,fs.realpathSync(path.join(box.bin,'gh')));
    const missing=spawnSync(path.join(box.bin,'gh'),['--version'],{encoding:'utf8',env:{PATH:box.bin}});
    assert.equal(missing.status,127);
    assert.match(missing.stderr,/GitHub CLI is not installed/);
  }finally{fs.rmSync(box.dir,{recursive:true,force:true});}
});

test('Doctor keeps its existing commands, adds quick and full, and is never run at startup',()=>{
  assert.match(doctor,/=== Aksara Cortex Doctor 3\.0 ===/);
  assert.match(doctor,/--quick\|--full\)\n[^\n]*\n\s+exec bash \/usr\/local\/bin\/aksara-doctor-functional "\$\{1#--\}"/);
  for(const mode of ['--dependencies)','--execution)','--filesystem)','--network)'])assert.ok(doctor.includes(mode),mode);
  assert.match(doctor,/aksara-doctor-functional full gh/);
  assert.doesNotMatch(doctor,/gh auth setup-git failed \(exit/);
  for(const isolation of ['GIT_CONFIG_NOSYSTEM=1','GIT_CONFIG_GLOBAL=','GH_CONFIG_DIR=','GOPROXY=off','CARGO_NET_OFFLINE=true','http_proxy=http://127.0.0.1:9',"trap 'rm -rf -- \"$work\"' EXIT"])
    assert.ok(functional.includes(isolation),isolation);
  assert.match(functional,/unset GH_TOKEN GITHUB_TOKEN/);
  const runtime=fs.readFileSync(path.join(__dirname,'../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt'),'utf8');
  assert.match(runtime,/"aksara-doctor-functional", "go", "gh"\)/);
  const build=fs.readFileSync(path.join(__dirname,'../android-native/scripts/build-cortex-workstation.sh'),'utf8');
  assert.match(build,/cortex-foundation\/gh "\$root\/usr\/local\/bin\/gh"/);
});

test('Installer 2.0 verifies with Doctor quick once after install, never at startup, and reports only measured progress',()=>{
  const linux=path.join(__dirname,'../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/');
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const runtime=fs.readFileSync(linux+'CortexPreviewRuntime.kt','utf8');
  const install=screen.slice(screen.indexOf('private fun startInstall()'),screen.indexOf('fun retryInstall()'));
  const check=screen.slice(screen.indexOf('fun checkRuntime()'),screen.indexOf('fun submit(text: String)'));
  assert.match(install,/CortexPreviewRuntime\.quickDoctor\(app\)/);
  assert.doesNotMatch(check,/quickDoctor|aksara-doctor/);
  assert.match(runtime,/exec bash \/usr\/local\/bin\/aksara-doctor-functional quick/);
  // An unhealthy or unverifiable report is never presented as healthy.
  assert.match(install,/if \(!doctor\.healthy\)/);
  assert.match(install,/catch \(e: Exception\) \{ doctorFailure = e\.message\?\.take\(240\); CortexDoctorReport\(-1, emptyList\(\)\) \}/);
  // Island: the current measurable stage's percent, otherwise no number.
  assert.match(install,/view\.current in setOf\(CortexInstallStage\.DOWNLOAD, CortexInstallStage\.EXTRACT\)/);
  assert.match(install,/\?: "idle"/);
  // Storage preflight for both distributions, before the install marker is created.
  const installer=fs.readFileSync(linux+'CortexInstall.kt','utf8');
  assert.match(runtime,/override fun preflight\(\) \{[\s\S]{0,200}storagePreflight\(context, manifest, basic\)/);
  assert.ok(installer.indexOf('steps.preflight()')>0&&installer.indexOf('steps.preflight()')<installer.indexOf('transaction.begin()\n'));
  assert.match(runtime,/context\.assets\.openFd\("bootstrap-arm64\.tar\.zst"\)/);
  // Uninstall never follows links and requires the separate confirmation dialog.
  assert.match(runtime,/CortexInstallMaintenance\.deleteTree\(root\)/);
  assert.match(screen,/"Uninstall Ubuntu" -> \{/);
  assert.match(screen,/CortexModalAction\(uiLabel\("Uninstall Ubuntu","Nyahpasang Ubuntu"\),"trash"\)\{dialog="Uninstall Ubuntu"\}/);
  assert.doesNotMatch(screen,/AlertDialog\(/);
  // Lifecycle: foreground lease for background installs; cancel leaves an incomplete, never-healthy install for Retry.
  assert.match(install,/busy = true[\s\S]*updateRuntimeLease\(\)/);
  assert.match(screen,/fun cancelInstall\(\) \{ if \(status == "Installing"\) runtimeJob\?\.cancel\(\) \}/);
  assert.match(install,/catch \(e: CancellationException\) \{\s+tracker\.fail\(\)[\s\S]*?status = "Error"[\s\S]*?throw e/);
});

test('Installer cancellation at any stage never reports readiness and never repeats a finished extraction',()=>{
  const linux=path.join(__dirname,'../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/');
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const runtime=fs.readFileSync(linux+'CortexPreviewRuntime.kt','utf8');
  const service=fs.readFileSync(path.join(__dirname,'../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraRuntimeService.kt'),'utf8');
  const install=screen.slice(screen.indexOf('private fun startInstall()'),screen.indexOf('fun retryInstall()'));
  const body=runtime.slice(runtime.indexOf('fun install(context: Context, report'),runtime.indexOf('fun completeInstall('));
  const installer=fs.readFileSync(linux+'CortexInstall.kt','utf8');
  const lifecycle=installer.slice(installer.indexOf('fun run(report'),installer.indexOf('fun finish() = transaction.complete()'));
  // Installed is decided by the transaction; extraction completion is recorded only after validation and never
  // when cancelled, and configuration/verification run while the installation is still recorded incomplete.
  assert.match(runtime,/transaction\(context\)\.access\(BootstrapManager\.isBootstrapInstalled\(context\), hasWorkstation\(context\)\)/);
  assert.match(runtime,/fun installed\(context: Context\) = access\(context\) == CortexInstallTransaction\.Access\.READY/);
  assert.ok(lifecycle.indexOf('steps.cancelled()')<lifecycle.indexOf('transaction.extracted()'));
  assert.ok(lifecycle.indexOf('transaction.extracted()')<lifecycle.indexOf('steps.configure()'));
  assert.match(body,/override fun configure\(\) = BootstrapManager\.initializeFileSystem\(context\)/);
  assert.doesNotMatch(body,/complete\(\)|marker\.delete\(\)/);
  assert.doesNotMatch(lifecycle,/complete\(\)|marker\.delete\(\)/);
  // Interrupts reach the installer instead of being recorded as a degraded component.
  // Developer overlay, package record completion, workstation verification, the installed-system update and the runtime's own tools before the session.
  assert.equal((runtime.match(/rethrowInterrupt\(it\)/g)||[]).length,5);
  // Doctor is interruptible; completion happens only after a Doctor check that ran to its end, together with the session.
  assert.match(install,/runInterruptible\(Dispatchers\.IO\) \{\s+try \{ CortexPreviewRuntime\.quickDoctor\(app\) \}/);
  assert.ok(install.indexOf('check(doctor.completed)')<install.indexOf('completeInstall(app)'));
  assert.match(install,/withContext\(NonCancellable\) \{\s+withContext\(Dispatchers\.IO\) \{ CortexPreviewRuntime\.completeInstall\(app\) \}\s+if\(status == "Installing"\) startSession\(developerReady\)/);
  // The lease is released when the installation ends without a session; Stop leaves the busy flag to the
  // worker it cancels (a check, an installation or a removal), so nothing can start over one that still runs.
  assert.match(install,/finally \{[\s\S]*busy = false/);
  assert.match(screen,/runtimeBusy=value\s+updateRuntimeLease\(\)/);
  const stop=screen.slice(screen.indexOf('private fun stopSession()'),screen.indexOf('internal fun selectSlot('));
  assert.match(stop,/runtimeJob\?\.cancel\(\)/);
  assert.doesNotMatch(stop,/busy = /);
  for(const start of ['fun checkRuntime()','private fun startInstall()','fun uninstallUbuntu()']){
    const text=screen.slice(screen.indexOf(start));
    assert.match(text.slice(0,120),/if \(busy/);
    assert.match(text,/runtimeJob = viewModelScope\.launch \{[\s\S]*?finally \{[\s\S]*?busy = false/);
  }
  // Stopping closes the session and the command bar with it, so the page itself offers the way back.
  assert.match(screen,/vm\.status=="Stopped"&&!vm\.busy\) CortexModalAction\([^\n]*vm\.checkRuntime\(\)/);
  assert.match(service,/if \(!lease.update\(sessions, operations\)\) \{\s+instance\?\.retire\(\)/);
  assert.match(service,/if \(!lease.wanted\) retire\(\)/);
  assert.match(service,/lease.stop\(\)\s+stopTerminal\?\.invoke\(\)/);
  const main=fs.readFileSync(path.join(__dirname,'../android-native/app/src/main/java/my/aksara/nativeapp/MainActivity.kt'),'utf8');
  assert.doesNotMatch(main,/AksaraRuntimeService\.(start|update)/);
  // An interrupted installation found at startup is explained, not shown as ready or silently reset.
  const check=screen.slice(screen.indexOf('fun checkRuntime()'),screen.indexOf('fun submit(text: String)'));
  assert.match(check,/interruptedInstallNotice\(phase, cancelled = false\)/);
});

test('a check that cannot start is reported as failed instead of left out',()=>{
  const {spawnSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path');
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'doctor-'));
  try{
    const source=fs.readFileSync(path.join(__dirname,'../android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor-functional'),'utf8');
    const broken=source.replace(/^probe_dir\(\) .*$/m,'probe_dir() { return 1; }');
    assert.notEqual(broken,source);
    const script=path.join(dir,'doctor');fs.writeFileSync(script,broken);
    const r=spawnSync('bash',[script,'quick','bash','python'],{encoding:'utf8',env:{...process.env,CORTEX_ROOT:'',TMPDIR:dir}});
    assert.equal(r.status,1);
    assert.match(r.stdout,/\[FAIL\] Check bash \(required\)/);
    if(spawnSync('python3',['-V']).status===0)assert.match(r.stdout,/\[FAIL\] Check python \(required\)/);
  }finally{fs.rmSync(dir,{recursive:true,force:true})}
});
