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

test('one pinned upstream Cortex runtime: script, runtime revision and license agree',()=>{
  const prepare=read(path.join(repo,'android-native/scripts/prepare-cortex-preview.sh'));
  const runtime=read(linux+'CortexPreviewRuntime.kt');
  const license=read(path.join(repo,'android-native/app/src/main/assets/licenses/CORTEX-WORKSTATION-UPSTREAM.txt'));
  const pin=prepare.match(/^PIN=([0-9a-f]{40})$/m)[1];
  assert.equal(prepare.match(/^TAG=(v[0-9.]+)$/m)[1],'v1.30.11');
  assert.match(runtime,new RegExp(`const val sourceRevision = "${pin}"`));
  assert.ok(license.includes(`ssfuisu/cortex/blob/${pin}/LICENSE`));
  // The release is still fetched by tag, checked against the pin, checksummed and attestation-verified.
  assert.match(prepare,/test "\$\(git -C "\$TEMP\/source" rev-parse HEAD\)" = "\$PIN"/);
  assert.match(prepare,/sha256sum -c selected\.sha256/);
  assert.match(prepare,/gh attestation verify "\$APK" --repo "\$UPSTREAM" --source-digest "\$PIN"/);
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
  assert.match(result.stdout,/\[PASS\] Package extraction \(required\): tar gzip\/xz\/zstd, dpkg-deb build and extract \(zstd, xz\), dpkg install, configure, run, remove/,result.stdout+result.stderr);
  assert.equal(result.status,0);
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

test('the health command emits the six Doctor categories in the order the screen shows them',()=>{
  const doctor=read(path.join(foundation,'aksara-doctor'));
  const health=read(linux+'CortexDoctorHealth.kt');
  const screen=read(linux+'CortexPreviewScreen.kt');
  const sections=[...doctor.matchAll(/printf '@section ([^\\]+)\\n'/g)].map(m=>m[1]);
  const categories=JSON.parse('['+health.match(/val CATEGORIES = listOf\(([^)]*)\)/)[1]+']');
  assert.deepEqual(sections,categories);
  assert.deepEqual(categories,['Runtime','Developer Tools','Python Environment','Node Environment','Agent Dependencies','Network']);
  // Network evidence is tagged; a bare "HTTP 200" line is gone.
  assert.match(doctor,/\[PASS\] HTTPS \(required\): github\.com answered HTTP %s over TLS/);
  assert.doesNotMatch(doctor,/printf 'HTTP %s\\n'/);
  // The screen never derives a category or a status from label words.
  assert.doesNotMatch(screen,/Limited \/ observed|checks\.groupBy|label\.contains\("python"\)/);
});

test('Doctor screen: one scroll, health overview without icons or chevrons, maintenance moved out',()=>{
  const screen=read(linux+'CortexPreviewScreen.kt');
  const panel=screen.slice(screen.indexOf('private fun CortexDoctorPanel('),screen.indexOf('/** Refresh local inventory'));
  assert.doesNotMatch(panel,/LazyColumn|verticalScroll|heightIn\(max=/);
  assert.doesNotMatch(panel,/AksaraIcon|chevron|CortexModalAction|AksaraGlassSurface/);
  assert.equal((panel.match(/AksaraSettingsCluster \{/g)||[]).length,3,'health, controls, inventory');
  const doctorBranch=screen.slice(screen.indexOf('"Doctor" -> CortexDoctorPanel('),screen.indexOf('"Uninstall Ubuntu" -> {'));
  assert.doesNotMatch(doctorBranch,/Clean Installer Cache|Uninstall Ubuntu|Self-Diagnostic|Functional Check/);
  const storage=screen.slice(screen.indexOf('"Storage" -> {'),screen.indexOf('CortexStorageBrowser(',screen.indexOf('"Storage" -> {')));
  assert.match(storage,/Clean Installer Cache/);
  const ubuntu=screen.slice(screen.indexOf('"Ubuntu","OpenCode","Hermes" -> {'),screen.indexOf('"Privacy" ->'));
  assert.match(ubuntu,/slot==CortexSlot\.MAIN && vm\.status !in setOf\("Setup","Installing","Checking"\) && !vm\.busy/);
  assert.match(ubuntu,/dialog="Uninstall Ubuntu"/);
  // The confirmation stays a separate, explicit step and returns to Ubuntu settings.
  assert.match(screen,/dialog=="Uninstall Ubuntu" -> "Settings:Ubuntu"/);
  assert.match(screen,/CortexModalAction\(uiLabel\("Keep Ubuntu","Kekalkan Ubuntu"\),"close"\)\{dialog="Settings:Ubuntu"\}/);
});

test('composer input of several lines reaches the shell as a bracketed paste',()=>{
  const screen=read(linux+'CortexPreviewScreen.kt');
  const submit=screen.slice(screen.indexOf('    fun submit(text: String) {'),screen.indexOf('private fun startInstall()'));
  assert.match(submit,/\|\| text\.contains\('\\n'\)\) \{/);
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
