'use strict';
// Cortex runtime reliability: the pinned upstream runtime, the installed-system refresh, the Doctor's functional
// probes run for real on this machine (PTY, package lifecycle, failure classification), the sectioned health
// contract and multiline input to the shell through a real Bash/Readline on a real pseudo-terminal.
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');
const {spawnSync}=require('node:child_process');

const repo=path.join(__dirname,'..');
const linux=path.join(repo,'android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/');
const foundation=path.join(repo,'android-native/app/src/cortex/assets/cortex-foundation/');
const read=file=>fs.readFileSync(file,'utf8');
const have=cmd=>spawnSync('bash',['-c',`command -v ${cmd}`]).status===0;
const functional=path.join(foundation,'aksara-doctor-functional');

test('two attested upstream pins: the base of the workstation image and the runtime of the application',()=>{
  const base=read(path.join(repo,'android-native/scripts/prepare-cortex-preview.sh'));
  const prepare=read(path.join(repo,'android-native/scripts/prepare-cortex-runtime.sh'));
  const runtime=read(linux+'CortexPreviewRuntime.kt');
  const license=read(path.join(repo,'android-native/app/src/main/assets/licenses/CORTEX-WORKSTATION-UPSTREAM.txt'));
  const pin=prepare.match(/^PIN=([0-9a-f]{40})$/m)[1];
  assert.equal(base.match(/^TAG=(v[0-9.]+)$/m)[1],'v1.30.11');
  assert.equal(prepare.match(/^TAG=(v[0-9.]+)$/m)[1],'v1.40.2');
  assert.match(runtime,new RegExp(`const val sourceRevision = "${pin}"`));
  assert.ok(license.includes(`ssfuisu/cortex/blob/${pin}/LICENSE`));
  // Both are fetched by tag, checked against the pin, checksummed and attestation-verified.
  for(const [script,file] of [[base,'"$APK"'],[prepare,'"$PACKAGE.zip"']]){
    assert.ok(script.includes('test "$(git -C "$TEMP/source" rev-parse HEAD)" = "$PIN"'));
    assert.match(script,/sha256sum -c selected\.sha256/);
    assert.ok(script.includes(`gh attestation verify ${file} --repo "$UPSTREAM" --source-digest "$PIN"`));
  }
  // Every build of the application gets the runtime after the base; the workstation image is built from the base alone.
  const release=read(path.join(repo,'.github/workflows/aksara-cortex-preview.yml'));
  const [workstation,application]=release.split('\n  workstation:\n')[1].split('\n  cortex:\n');
  assert.doesNotMatch(workstation,/run: bash .*prepare-cortex-runtime/);
  for(const text of [application,read(path.join(repo,'android-native/ci/prepare_cortex_online.sh'))])
    assert.match(text,/prepare-cortex-preview\.sh\s+bash (android-native\/)?scripts\/prepare-cortex-runtime\.sh/);
  assert.doesNotMatch(read(path.join(repo,'android-native/ci/workstation_cache_recipe.py')),/prepare-cortex-runtime/);
});

test('the runtime replaces loader, libraries, tools and sources, and refuses a library Android would not load',()=>{
  const script=`
import importlib.util,struct,sys,tempfile,zipfile
from pathlib import Path
spec=importlib.util.spec_from_file_location('i',sys.argv[1]);i=importlib.util.module_from_spec(spec);spec.loader.exec_module(i)
def elf(machine=183,align=16384,flags=5,stack=6):
    head=b'\\x7fELF\\x02\\x01\\x01'+bytes(9)+struct.pack('<HHIQQQIHHHHHH',3,machine,1,0,64,0,0,64,56,2,0,0,0)
    return head+struct.pack('<IIQQQQQQ',1,flags,0,0,0,9,9,align)+struct.pack('<IIQQQQQQ',0x6474e551,stack,0,0,0,0,0,16)
with tempfile.TemporaryDirectory() as t:
    t=Path(t);app=t/'s/app/src/main';out=t/'out'
    for base,mark in ((app,'new'),(out,'old')):
        java=base/'java/org/cortex/terminal'
        for part in ('runtime','pty','documents'):(java/part).mkdir(parents=True)
        for name in ('runtime/A.kt','pty/B.kt','documents/DocumentPaths.kt'):(java/name).write_text(mark)
        (base/'assets/scripts').mkdir(parents=True);(base/'assets/scripts'/(mark+'.sh')).write_text(mark)
    (t/'s/LICENSE').write_text('licence');(out/'assets/cortex-licenses').mkdir();(out/'jniLibs/arm64-v8a').mkdir(parents=True)
    for target in i.LIBRARIES.values():(out/target).write_text('old')
    (out/'assets/bootstrap-arm64.tar.zst').write_text('image');(out/'assets/devpkgs-arm64.tar').write_text('glibc')
    def package(**k):
        with zipfile.ZipFile(t/'p.zip','w') as z:
            for name in i.LIBRARIES:z.writestr('d/jniLibs/arm64-v8a/'+name,elf(**k))
            z.writestr('d/LICENSE.zstd','zstd')
        i.install(t/'s',t/'p.zip','d',out)
    for bad in (dict(machine=62),dict(align=4096),dict(flags=7),dict(stack=7)):
        try:package(**bad);raise SystemExit('accepted '+str(bad))
        except ValueError:pass
        assert (out/'assets/scripts/old.sh').is_file(),'changed before it was checked'
    package()
    assert all((out/x).read_bytes()==elf() for x in i.LIBRARIES.values())
    assert [p.name for p in (out/'assets/scripts').iterdir()]==['new.sh']
    assert all(p.read_text()=='new' for p in out.rglob('*.kt'))
    assert (out/'assets/bootstrap-arm64.tar.zst').read_text()=='image' and (out/'assets/devpkgs-arm64.tar').read_text()=='glibc'
`;
  const r=spawnSync('python3',['-c',script,path.join(repo,'android-native/ci/install_cortex_runtime.py')],{encoding:'utf8'});
  assert.equal(r.status,0,r.stderr+r.stdout);
});

test('an installed workspace gets the tools of a newer runtime and the name servers of the network in use',()=>{
  const runtime=read(linux+'CortexPreviewRuntime.kt');
  const installed=runtime.slice(runtime.indexOf('if (!installing) {'),runtime.indexOf('val developerReady = runCatching'));
  const steps=['updateInstalledSystem(context)','ensureHookLibrary(context','refreshRuntimeTools(context)','CortexGuestNetwork.refresh(context'].map(s=>installed.indexOf(s));
  assert.ok(steps.every((at,i)=>at>0&&(i===0||at>steps[i-1])),steps.join());
  // Aksara's own scripts are put back after the runtime's.
  assert.ok(runtime.indexOf('refreshRuntimeTools(context) }')<runtime.indexOf('        installFoundationScripts(context)\n        runCatching'));
  assert.match(read(linux+'CortexPreviewViewModel.kt'),/CortexGuestNetwork\.servers\(app\)\.collect/);
});

test('an existing Ubuntu system receives the hook library of the app it runs with, before the probe',()=>{
  const runtime=read(linux+'CortexPreviewRuntime.kt');
  const verify=runtime.slice(runtime.indexOf('private fun verifyShell(context: Context, installing: Boolean)'),runtime.indexOf('private fun verifyWorkstationIfNeeded'));
  const update=verify.indexOf('BootstrapManager.updateInstalledSystem(context)');
  const hook=verify.indexOf('BootstrapManager.ensureHookLibrary(context, Environment.getCortexRoot(context))');
  assert.ok(update>0&&hook>update,'installed-system update, then the hook library');
  assert.ok(hook<verify.indexOf('ensureDeveloperOverlay(context)'));
  assert.ok(hook<verify.indexOf('CORTEX_PROBE_OK'));
  // Only for an installed system: a fresh extraction is configured by initializeFileSystem.
  assert.match(verify,/if \(!installing\) \{\s+runCatching \{ BootstrapManager\.updateInstalledSystem\(context\) \}/);
});

test('Native ELF Loader evidence is the child memory map, never the per-exec CORTEX_EXEC_BIN variable',()=>{
  const script=read(functional);
  const elf=script.slice(script.indexOf('probe_elf() {'),script.indexOf('probe_path() {'));
  assert.doesNotMatch(elf,/-z "\$\{CORTEX_EXEC_BIN/);
  assert.match(elf,/\/usr\/bin\/env bash --noprofile --norc -c/);
  assert.match(elf,/libcortex-exec\.so/);
  assert.match(elf,/libcortex-hook\.so/);
  assert.match(elf,/CORTEX_EXEC_RUNNER/);
});

function runFunctional(args,env={}) {
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-doctor-test-'));
  try {
    return spawnSync('bash',[functional,...args],{encoding:'utf8',timeout:240000,env:{...process.env,HOME:home,CORTEX_ROOT:'',...env}});
  } finally { fs.rmSync(home,{recursive:true,force:true}); }
}

test('Runtime PTY probe passes on a real pseudo-terminal: tty, termios, window size and ^C',{skip:!have('python3')&&'python3 missing'},()=>{
  const result=runFunctional(['full','pty']);
  assert.match(result.stdout,/\[PASS\] Runtime PTY \(optional\): \/dev\/pts\/\d+, termios, window size, \^C job control/,result.stdout+result.stderr);
});

test('package lifecycle probe: tar with each compressor, dpkg-deb build/extract, private dpkg install/run/remove',{skip:!['dpkg','dpkg-deb','zstd','xz','gzip'].every(have)&&'dpkg tools missing'},()=>{
  const result=runFunctional(['full','pkg']);
  assert.match(result.stdout,/\[PASS\] Package extraction \(required\): tar gzip\/xz\/zstd, dpkg-deb build and extract \(zstd, xz\), dpkg install, configure, run, remove of a root-owned package/,result.stdout+result.stderr);
  assert.equal(result.status,0);
});

test('post-build #754: the package fixture passes under the Android app umask 077 (control directory 0755, not 0700)',{skip:!['dpkg','dpkg-deb','zstd','xz','gzip'].every(have)&&'dpkg tools missing'},()=>{
  // Device evidence: "dpkg-deb --build (-Zzstd): exit 2: control directory has bad permissions 700". The fixture
  // sets real package modes itself; dpkg-deb's validation is unchanged.
  const source=read(functional);
  assert.match(source,/chmod 0755 "\$d\/pkg" "\$d\/pkg\/DEBIAN" "\$d\/pkg\/usr" "\$d\/pkg\/usr\/bin" "\$d\/pkg\/usr\/bin\/aksara-doctor-probe"/);
  assert.match(source,/chmod 0644 "\$d\/pkg\/DEBIAN\/control"/);
  assert.doesNotMatch(source,/--nocheck|umask 0?22/);
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-doctor-umask-'));
  try {
    const result=spawnSync('bash',['-c','umask 077; exec bash "$0" full pkg',functional],{encoding:'utf8',timeout:240000,env:{...process.env,HOME:home,CORTEX_ROOT:''}});
    assert.match(result.stdout,/\[PASS\] Package extraction \(required\)/,result.stdout+result.stderr);
    assert.equal(result.status,0);
  } finally { fs.rmSync(home,{recursive:true,force:true}); }
});

const userns=have('unshare')&&spawnSync('unshare',['--user','--map-user=1000','--map-group=1000','true']).status===0;
test('root ownership: the lifecycle uses a root-owned package like Ubuntu; an unmapped owner is separated from dpkg mechanics with the full reason',{skip:(!['dpkg','dpkg-deb','zstd','xz','gzip','cc'].every(have)||!userns)&&'dpkg tools, cc or user namespaces missing'},()=>{
  const source=read(functional);
  assert.match(source,/dpkg-deb --root-owner-group -Z"\$z" --build pkg/,'Ubuntu packages are root-owned; the fixture must be too');
  assert.match(source,/pkg_lifecycle "\$d" probe-zstd\.deb root\)/,'the root-owned package is installed first');
  // Inside a user namespace that maps only uid/gid 1000, chown to root fails with EINVAL (Codex's sandbox).
  const inNs=(env={})=>spawnSync('unshare',['--user','--map-user=1000','--map-group=1000','bash',functional,'full','pkg'],
    {encoding:'utf8',timeout:240000,env:{...process.env,HOME:os.tmpdir(),TMPDIR:os.tmpdir(),CORTEX_ROOT:'',...env}});
  let result=inNs();
  assert.match(result.stdout,/\[LIMITED\] Package extraction \(required\): not under the Cortex hook, which emulates root ownership; dpkg install, run and remove verified with a caller-owned package; root-owned: dpkg -i: exit 1: error setting ownership of '[^']+': Invalid argument/,result.stdout+result.stderr);
  // Under the Cortex hook, ownership emulation is the runtime's job: the same failure is a real FAIL.
  const lib=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-hook-'));
  try {
    fs.chmodSync(lib,0o755);
    fs.writeFileSync(path.join(lib,'h.c'),'int aksara_doctor_test_hook;\n');
    assert.equal(spawnSync('cc',['-shared','-fPIC','-o',path.join(lib,'libcortex-hook.so'),path.join(lib,'h.c')]).status,0);
    result=inNs({LD_PRELOAD:path.join(lib,'libcortex-hook.so')});
    assert.match(result.stdout,/\[FAIL\] Package extraction \(required\): dpkg works for caller-owned files but cannot apply root ownership, so Ubuntu packages fail to install \(ownership emulation is not effective\): dpkg -i: exit 1: error setting ownership of '[^']+': Invalid argument/,result.stdout+result.stderr);
    assert.equal(result.status,1);
  } finally { fs.rmSync(lib,{recursive:true,force:true}); }
});

test('failure reasons keep the specific error line instead of the first 160 characters of progress output',()=>{
  const source=read(functional);
  assert.match(source,/key_line\(\) \{/);
  assert.match(source,/printf 'exit %s: %s' "\$rc" "\$key"/);
  assert.match(source,/cut -c1-300/);
});

test('a crashing or ENOSYS tar is reported as a failure with the signal or errno, never as a pass',{skip:!['dpkg','dpkg-deb','zstd','xz','gzip'].every(have)&&'dpkg tools missing'},()=>{
  const fake=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-fake-tar-'));
  try {
    fs.writeFileSync(path.join(fake,'tar'),'#!/bin/bash\nkill -SEGV $$\n',{mode:0o755});
    let result=runFunctional(['full','pkg'],{PATH:fake+':'+process.env.PATH});
    assert.match(result.stdout,/\[FAIL\] Package extraction \(required\): tar --gzip round trip: .*Segmentation fault/);
    assert.equal(result.status,1);
    fs.writeFileSync(path.join(fake,'tar'),'#!/bin/bash\necho "tar: ./a: Cannot open: Function not implemented" >&2\nexit 2\n',{mode:0o755});
    result=runFunctional(['full','pkg'],{PATH:fake+':'+process.env.PATH});
    assert.match(result.stdout,/\[FAIL\] Package extraction \(required\): tar --gzip round trip: ENOSYS \(function not implemented\)/);
  } finally { fs.rmSync(fake,{recursive:true,force:true}); }
});

test('the health command emits the four Doctor categories in the order the screen shows them',()=>{
  const doctor=read(path.join(foundation,'aksara-doctor'));
  const health=read(linux+'CortexDoctorHealth.kt');
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const sections=[...doctor.matchAll(/^    section '?([^'\n]+?)'?$/gm)].map(m=>m[1]);
  const categories=JSON.parse('['+health.match(/val CATEGORIES = listOf\(([^)]*)\)/)[1]+']');
  assert.deepEqual(sections,categories);
  assert.deepEqual(categories,['Runtime','Development','Package Management','Network']);
  // Network evidence is tagged; HTTPS is Not Tested, not silently absent, when DNS fails.
  assert.match(doctor,/\[PASS\] HTTPS \(required\): github\.com answered HTTP %s over TLS/);
  assert.match(doctor,/'\[FAIL\] DNS \(required\): github\.com does not resolve' '\[NOT TESTED\] HTTPS \(required\): needs DNS'/);
  assert.doesNotMatch(doctor,/printf 'HTTP %s\\n'/);
  // The screen never derives a category or a status from label words.
  assert.doesNotMatch(screen,/Limited \/ observed|checks\.groupBy|label\.contains\("python"\)/);
});

function healthCommand(functionalPath,transform=source=>source) {
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-health-'));
  const doctor=path.join(dir,'aksara-doctor');
  fs.writeFileSync(doctor,transform(read(path.join(foundation,'aksara-doctor')))
    .replaceAll('/usr/local/bin/aksara-doctor-functional',functionalPath)
    .replaceAll('/usr/local/bin/aksara-resilience',path.join(foundation,'aksara-resilience')));
  return {dir,doctor};
}

function runHealth(functionalSource,transform) {
  const fake=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-fake-functional-'));
  const functionalPath=path.join(fake,'functional');
  fs.writeFileSync(functionalPath,functionalSource,{mode:0o755});
  // A stub network so the test never depends on this machine's internet access.
  const bin=path.join(fake,'bin'); fs.mkdirSync(bin);
  fs.writeFileSync(path.join(bin,'getent'),'#!/bin/sh\nexit 0\n',{mode:0o755});
  fs.writeFileSync(path.join(bin,'curl'),'#!/bin/sh\nprintf 200\n',{mode:0o755});
  const {dir,doctor}=healthCommand(functionalPath,transform);
  try {
    const started=Date.now();
    const result=spawnSync('bash',[doctor,'--health'],{encoding:'utf8',timeout:120000,env:{...process.env,HOME:dir,CORTEX_ROOT:'',PATH:bin+':'+process.env.PATH}});
    return {...result,ms:Date.now()-started};
  } finally { fs.rmSync(fake,{recursive:true,force:true}); fs.rmSync(dir,{recursive:true,force:true}); }
}

test('health: four closed sections; a crashing check is a FAIL of that check only and every other check still runs',()=>{
  // The fake functional script passes every probe except the PTY probe, which crashes after printing nothing.
  const result=runHealth('#!/bin/bash\nshift\nfor p in "$@"; do case "$p" in pty) kill -SEGV $$ ;; *) echo "[PASS] $p probe (required): ok" ;; esac; done\nexit 0\n');
  const lines=result.stdout.split('\n');
  const categories=['Runtime','Development','Package Management','Network'];
  assert.deepEqual(lines.filter(l=>l.startsWith('@section ')).map(l=>l.slice(9)),categories);
  assert.deepEqual(lines.filter(l=>l.startsWith('@end ')).map(l=>l.slice(5)),categories);
  assert.match(result.stdout,/\[PASS\] Native ELF Loader \(required\): ok; ok\n\[FAIL\] PTY \(required\): stopped by signal 11 \(SEGV\) before finishing\n\[PASS\] Shell \(required\): ok; ok; ok\n/);
  for(const label of ['GCC','Python','Node.js','npm'])assert.match(result.stdout,new RegExp('\\[PASS\\] '+label.replace('.','\\.')+' \\(required\\): ok'),label);
  assert.match(result.stdout,/\[PASS\] DNS \(required\)[^\n]*\n\[PASS\] HTTPS \(required\)/);
  assert.equal(result.status,1);
});

test('health: a hanging check is stopped at its own limit and reported, never a silent pass',{skip:!have('timeout')&&'timeout missing'},()=>{
  // A fake functional that hangs on the GCC probe only; the test copy lowers that check's limit to 2 s.
  assert.match(read(path.join(foundation,'aksara-doctor')),/check GCC 150 c/);
  const result=runHealth('#!/bin/bash\nshift\nfor p in "$@"; do case "$p" in c) exec sleep 600 ;; *) echo "[PASS] $p probe (required): ok" ;; esac; done\n',
    source=>source.replace('check GCC 150 c','check GCC 2 c'));
  assert.match(result.stdout,/\[FAIL\] GCC \(required\): did not finish within 2 s; the check and its child processes were stopped\n\[PASS\] Python/);
  assert.match(result.stdout,/@end Network/);
  assert.equal(result.status,1);
});

test('the health screen and the inventory never call an unfinished or stopped run verified',()=>{
  const health=read(linux+'CortexDoctorHealth.kt');
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const probe=read(linux+'CortexPanelProbe.kt');
  assert.match(health,/if\(line\.startsWith\("@end "\)\)/);
  assert.match(health,/val complete=!running&&!cancelled&&stopped==null&&exit in 0\.\.1&&ended\.containsAll\(CATEGORIES\)/);
  // Completion sound only for a complete run without failures; cancel and errors replace the previous report.
  assert.match(screen,/if\(parsed\.complete&&parsed\.categories\.none\{it\.status==CortexDoctorHealth\.Status\.FAILED\}\) AksaraSound\.COMPLETE else AksaraSound\.ERROR/);
  // Cancel is its own outcome (Cancelled), distinct from a failed or timed-out run.
  assert.match(screen,/catch\(e:CancellationException\)\{\n(\s*\/\/[^\n]*\n)?\s*record\(CortexDoctorHealth\.parse\(seen,-1,cancelled=true\)\)/);
  assert.match(screen,/color=if\(exit==0&&problem==null&&lines\.isNotEmpty\(\)&&passed==lines\.size\) AksaraSemanticColour\.success/);
  assert.match(probe,/Timed out after \$\{limit\/1000\} s/);
});

test('supervisor: cancelling a Doctor run kills its whole tree, including setsid and timeout process groups',{skip:!have('setsid')&&'setsid missing'},()=>{
  const kotlin=read(linux+'CortexPanelProbe.kt');
  const supervisor=kotlin.match(/internal val SUPERVISOR = """\n([\s\S]*?)\n\s*"""\.trimIndent\(\)/)[1]
    .replaceAll("${'$'}",'$').split('\n').map(l=>l.replace(/^ {8}/,'')).join('\n');
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-supervisor-'));
  const marks=path.join(dir,'pids');
  const sup=path.join(dir,'sup.sh'); fs.writeFileSync(sup,supervisor);
  const child=path.join(dir,'child.sh');
  fs.writeFileSync(child,`setsid sleep 300 & echo $! >>${marks}\ntimeout 300 sleep 301 & echo $! >>${marks}\n(sleep 302 & echo $! >>${marks}; wait) & echo $! >>${marks}\nwait\n`);
  try {
    const run=spawnSync('bash',['-c',`bash ${sup} bash ${child} & s=$!; for i in $(seq 50); do [ "$(wc -l <${marks} 2>/dev/null)" -ge 4 ] && break; sleep .1; done; sleep .3; kill -TERM $s; wait $s; echo "exit=$?"; sleep .3; for p in $(cat ${marks}); do st=$(cut -d")" -f2 /proc/$p/stat 2>/dev/null | cut -d" " -f2); [ -n "$st" ] && [ "$st" != Z ] && echo "alive=$p:$st"; done; pgrep -f "sleep 30[012]" | sed 's/^/stray=/'; true`],{encoding:'utf8',timeout:30000});
    assert.match(run.stdout,/exit=143/,run.stdout+run.stderr);
    assert.doesNotMatch(run.stdout,/alive=|stray=/,run.stdout);
    // (A killed process may linger as a zombie until its new parent reaps it; it no longer runs.)
    // A run that ends by itself passes its output and exit status through.
    const ok=spawnSync('bash',['-c',supervisor,'supervisor','bash','-c','echo hi; exit 3'],{encoding:'utf8'});
    assert.equal(ok.stdout,'hi\n'); assert.equal(ok.status,3);
  } finally { spawnSync('pkill',['-f','sleep 30[012]']); fs.rmSync(dir,{recursive:true,force:true}); }
});

test('Doctor screen: one scroll, health overview without icons or chevrons, maintenance moved out',()=>{
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const panel=require("./lib/ui-source.cjs").cortexPart('CortexDoctorPanel');
  assert.doesNotMatch(panel,/LazyColumn|verticalScroll|heightIn\(max=/);
  assert.doesNotMatch(panel,/AksaraIcon|chevron|CortexModalAction|AksaraGlassSurface/);
  assert.equal((panel.match(/AksaraSettingsCluster \{/g)||[]).length,3,'health, controls, inventory');
  const doctorBranch=screen.slice(screen.indexOf('"Doctor" -> CortexDoctorPanel('),screen.indexOf('"Uninstall Ubuntu" -> {'));
  assert.doesNotMatch(doctorBranch,/Clean Installer Cache|Uninstall Ubuntu|Self-Diagnostic|Functional Check/);
  const storage=screen.slice(screen.indexOf('"Storage" -> {'),screen.indexOf('CortexStorageBrowser(',screen.indexOf('"Storage" -> {')));
  assert.match(storage,/Clean Installer Cache/);
  const ubuntu=screen.slice(screen.indexOf('"Ubuntu","OpenCode" -> {'),screen.indexOf('"Privacy" ->'));
  assert.match(ubuntu,/slot==CortexSlot\.MAIN && vm\.status !in setOf\("Setup","Installing","Checking"\) && !vm\.busy/);
  assert.match(ubuntu,/dialog="Uninstall Ubuntu"/);
  // The confirmation stays a separate, explicit step and returns to Ubuntu settings.
  assert.match(screen,/dialog=="Uninstall Ubuntu" -> "Settings:Ubuntu"/);
  assert.match(screen,/CortexModalAction\(uiLabel\("Keep Ubuntu","Kekalkan Ubuntu"\),"close"\)\{dialog="Settings:Ubuntu"\}/);
});

test('composer input of several lines reaches the shell as a bracketed paste',()=>{
  const screen=require("./lib/ui-source.cjs").cortexWorkspace();
  const submit=screen.slice(screen.indexOf('    fun submit(text: String) {'),screen.indexOf('private fun startInstall()'));
  assert.match(submit,/\|\| text\.contains\('\\n'\) \|\| text\.contains\('\\t'\)\) \{/);
  assert.match(submit,/current\.emulator\?\.paste\(text\.trimEnd\('\\n','\\r'\)\) \?: current\.write\(text\)\n\s+current\.write\("\\r"\)/);
});

test('Readline: typed lines print a PS2 prompt per line, a bracketed paste prints none and runs the same script',{skip:!have('python3')&&'python3 missing'},()=>{
  const harness=String.raw`
import json, os, pty, re, select, time
def session(payload):
    pid, fd = pty.fork()
    if pid == 0:
        os.environ.update(TERM="xterm-256color", PS1="$ ", PS2="> ", INPUTRC="/dev/null")
        os.execvp("bash", ["bash", "--norc", "--noprofile", "-i"])
    out = b""
    def drain(seconds):
        nonlocal out
        end = time.time() + seconds
        while time.time() < end:
            ready, _, _ = select.select([fd], [], [], 0.05)
            if fd in ready:
                try: out += os.read(fd, 65536)
                except OSError: return
    drain(1.0); start = len(out)
    os.write(fd, payload); drain(2.0)
    os.write(fd, b"exit\r"); drain(0.5)
    os.waitpid(pid, 0)
    return re.sub(r"\x1b\[[0-9;?]*[A-Za-z]|\x08", "", out[start:].decode(errors="replace").replace("\r", ""))
script = "for i in 1 2 3\ndo\n  echo item-$i\ndone\ncat <<'EOF'\n  indented $HOME\nEOF"
typed = session((script + "\n").replace("\n", "\r").encode())
pasted = session(b"\x1b[200~" + script.replace("\n", "\r").encode() + b"\x1b[201~\r")
def summary(text):
    return {"ps2": len(re.findall(r"(?m)^> ", text)), "items": [l for l in text.splitlines() if re.fullmatch(r"item-\d", l)], "heredoc": "  indented $HOME" in text.splitlines()[max(i for i, l in enumerate(text.splitlines()) if l == "item-3"):] if "item-3" in text.splitlines() else False}
print(json.dumps({"typed": summary(typed), "pasted": summary(pasted)}))`;
  const result=spawnSync('python3',['-c',harness],{encoding:'utf8',timeout:30000});
  assert.equal(result.status,0,result.stderr);
  const {typed,pasted}=JSON.parse(result.stdout);
  assert.ok(typed.ps2>=5,'the old path printed a continuation prompt per line');
  assert.equal(pasted.ps2,0);
  assert.deepEqual(pasted.items,['item-1','item-2','item-3']);
  assert.deepEqual(typed.items,pasted.items);
  // The quoted heredoc runs after the loop, keeps its indentation and is not expanded.
  assert.equal(pasted.heredoc,true);
  assert.equal(typed.heredoc,true);
});

test('a program in the terminal starts with default signals, whatever the application ignores',()=>{
  // The PTY library itself, built for this machine with the few JNI types it names, on a real pseudo-terminal.
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-pty-'));
  try{
    fs.writeFileSync(path.join(dir,'jni.h'),`#pragma once
#include <stddef.h>
#define JNIEXPORT
#define JNICALL
typedef int jint,jsize;typedef void *jclass,*jobject,*jstring,*jobjectArray,*jintArray;typedef unsigned char jboolean;
struct JNINativeInterface;typedef const struct JNINativeInterface *JNIEnv;
struct JNINativeInterface{jclass(*FindClass)(JNIEnv*,const char*);jint(*ThrowNew)(JNIEnv*,jclass,const char*);jsize(*GetArrayLength)(JNIEnv*,void*);
jobject(*GetObjectArrayElement)(JNIEnv*,jobjectArray,jsize);jboolean(*ExceptionCheck)(JNIEnv*);const char*(*GetStringUTFChars)(JNIEnv*,jstring,jboolean*);
void(*ReleaseStringUTFChars)(JNIEnv*,jstring,const char*);void(*DeleteLocalRef)(JNIEnv*,jobject);void(*SetIntArrayRegion)(JNIEnv*,jintArray,jsize,jsize,const jint*);};`);
    fs.writeFileSync(path.join(dir,'t.c'),`#define _GNU_SOURCE
#include "${path.join(repo,'android-native/app/src/main/jni/termux/termux.c')}"
#include <poll.h>
int main(void){
  signal(SIGHUP,SIG_IGN);signal(SIGPIPE,SIG_IGN);signal(SIGINT,SIG_IGN);
  char*argv[]={"bash","--norc","-c","grep SigIgn /proc/self/status; stty size; trap 'echo hung up; exit 7' HUP; echo ready; read x",NULL};
  char*env[]={"PATH=/usr/bin:/bin",NULL};
  int pid=0,fd=create_subprocess(NULL,"/bin/bash","/",argv,env,&pid,33,101),n;
  char b[4096];int sent=0;struct pollfd p={fd,POLLIN,0};
  while(poll(&p,1,5000)>0&&(n=read(fd,b,sizeof b-1))>0){b[n]=0;fputs(b,stdout);if(!sent&&strstr(b,"ready")){sent=1;kill(pid,SIGHUP);}}
  int exit=Java_com_termux_terminal_JNI_waitFor(NULL,NULL,pid);printf("exit %d\\n",exit);return 0;}`);
    const built=spawnSync('gcc',['-w','-I',dir,path.join(dir,'t.c'),'-o',path.join(dir,'t')],{encoding:'utf8'});
    assert.equal(built.status,0,built.stderr);
    const ran=spawnSync(path.join(dir,'t'),[],{encoding:'utf8',timeout:30000});
    const said=ran.stdout.replace(/\r/g,'');
    assert.match(said,/SigIgn:\t0+\n/);
    assert.match(said,/^33 101$/m);
    assert.match(said,/hung up\nexit 7\n$/);
  }finally{fs.rmSync(dir,{recursive:true,force:true});}
});
