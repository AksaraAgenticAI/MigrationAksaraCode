const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const assets = path.resolve('android-native/app/src/cortex/assets/cortex-foundation');
function run(code, args = [], env = {}) {
  return spawnSync('bash', ['-c', 'source "$1"; shift; '+code, 'test', path.join(assets,'aksara-resilience'), ...args], {encoding:'utf8',timeout:12000,env:{...process.env,...env}});
}
test('all scripts have valid shell syntax', () => {
  for(const f of ['aksara-resilience','aksara-agents','aksara-doctor']) {
    const r=spawnSync('bash',['-n',path.join(assets,f)],{encoding:'utf8'});
    assert.equal(r.status,0,r.stderr);
  }
});
test('missing or broken binary is not installed', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  let r=run('cortex_agent_state cortex_fake_missing "$1"',[tmp]);
  assert.equal(r.stdout.trim(),'Not Installed');
  const bin=path.join(tmp,'cortex_fake_missing');
  fs.writeFileSync(bin,'#!/bin/bash\nexit 127\n',{mode:0o755});
  const env={PATH:tmp+':'+process.env.PATH};
  r=run('cortex_agent_state cortex_fake_missing "$1"',[tmp],env);
  assert.equal(r.stdout.trim(),'Degraded');
  fs.writeFileSync(bin,'#!/bin/bash\nexit 0\n',{mode:0o755});
  r=run('cortex_agent_state cortex_fake_missing "$1"',[tmp],env);
  assert.equal(r.stdout.trim(),'Installed');
  fs.writeFileSync(path.join(tmp,'install-pending-cortex_fake_missing'),'');
  r=run('cortex_agent_state cortex_fake_missing "$1"',[tmp],env);
  assert.equal(r.stdout.trim(),'Interrupted');
});
test('invalidating failed stage preserves earlier receipt', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  for (const s of ['venv','python-deps','config','products','complete']) fs.writeFileSync(path.join(tmp,s+'.ok'),'pin');
  assert.equal(run('cortex_invalidate_stages "$1" python-deps',[tmp]).status,0);
  assert.deepEqual(fs.readdirSync(tmp),['venv.ok']);
});
test('atomic receipt and low storage guard', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  assert.equal(run('cortex_receipt "$1/receipt" verified',[tmp]).status,0);
  assert.equal(fs.readFileSync(path.join(tmp,'receipt'),'utf8'),'verified\n');
  assert.notEqual(run('cortex_space_guard "$1" 9999999999999',[tmp]).status,0);
  assert.equal(run('cortex_space_guard "$1" 0',[tmp]).status,0);
});

test('verified cache is accepted without network; invalid bytes cannot be published', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  const archive=path.join(tmp,'archive');
  fs.writeFileSync(archive,'payload');
  const hash=require('node:crypto').createHash('sha256').update('payload').digest('hex');
  const r=run('cortex_download_verified https://invalid.invalid "$1" "$2"',[hash,archive]);
  assert.equal(r.status,0,r.stderr);
  const fake=path.join(tmp,'curl');
  fs.writeFileSync(fake,'#!/bin/bash\nexit 7\n',{mode:0o755});
  fs.writeFileSync(path.join(tmp,'sleep'),'#!/bin/bash\nexit 0\n',{mode:0o755});
  fs.writeFileSync(archive+'.part','corrupt');
  fs.unlinkSync(archive);
  const bad=run('cortex_download_verified https://invalid.invalid "$1" "$2"',[hash,archive],{PATH:tmp+':'+process.env.PATH});
  assert.notEqual(bad.status,0);
  assert.equal(fs.existsSync(archive),false);
});

test('Hermes is installed without manual setup, never verified without current managed profile', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  fs.writeFileSync(path.join(tmp,'hermes'),'#!/bin/bash\nexit 0\n',{mode:0o755});
  const env={HOME:tmp,PATH:tmp+':'+process.env.PATH};
  assert.equal(run('cortex_agent_state hermes "$1"',[tmp],env).stdout.trim(),'Installed');
  fs.writeFileSync(path.join(tmp,'ready-hermes'),'old receipt');
  assert.equal(run('cortex_agent_state hermes "$1"',[tmp],env).stdout.trim(),'Installed');
});
test('resilience contract never replays interrupted agent commands',()=>{
  const s=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
  assert.match(s,/cortex_session_lifecycle/);
  assert.match(s,/no task is repeated automatically/);
  const d=fs.readFileSync(path.join(assets,'aksara-doctor'),'utf8');
  assert.match(d,/--repair-apt/);
  assert.match(d,/--no-remove -f install/);
  assert.doesNotMatch(d,/rm[^\n]*\/var\/lib\/dpkg\/lock/);
});

test('profile restore rejects traversal and keeps old profile on invalid backup', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-profile-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  const py=path.join(assets,'aksara-profile.py');
  const home=path.join(tmp,'home'), profile=path.join(home,'.hermes');
  fs.mkdirSync(profile,{recursive:true});
  fs.writeFileSync(path.join(profile,'config.yaml'),'old');
  const env={...process.env,HOME:home,HERMES_HOME:profile};
  const call=(...args)=>spawnSync('python3',[py,...args],{env,encoding:'utf8'});
  const b=call('backup'); assert.equal(b.status,0,b.stderr);
  const filename=b.stdout.trim().split(': ')[1];
  fs.writeFileSync(path.join(profile,'config.yaml'),'new');
  const restore=call('restore',filename); assert.equal(restore.status,0,restore.stderr);
  assert.equal(fs.readFileSync(path.join(profile,'config.yaml'),'utf8'),'old');
  assert.ok(fs.readdirSync(profile).some(x=>x.startsWith('.aksara-rollback-')));
  const store=path.join(home,'.local/state/aksara-agents/backups');
  const bad=path.join(store,'bad.tar.gz');
  const make=spawnSync('python3',['-c','import sys,tarfile,io; t=tarfile.open(sys.argv[1],"w:gz"); i=tarfile.TarInfo("../escape"); i.size=1; t.addfile(i,io.BytesIO(b"x")); t.close()',bad]);
  assert.equal(make.status,0); fs.chmodSync(bad,0o600);
  assert.notEqual(call('restore','bad.tar.gz').status,0);
  assert.equal(fs.readFileSync(path.join(profile,'config.yaml'),'utf8'),'old');
  assert.equal(fs.existsSync(path.join(home,'escape')),false);
});
test('headless supervisor preserves exit status',()=>{
  const r=spawnSync('python3',[path.join(assets,'aksara-supervisor.py'),'bash','-c','exit 23'],{timeout:5000});
  assert.equal(r.status,23);
});
test('supervisor forwards termination to its own group',async t=>{
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-proc-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  const marker=path.join(tmp,'started');
  const {spawn}=require('node:child_process');
  const child=spawn('python3',[path.join(assets,'aksara-supervisor.py'),'bash','-c','echo ready > "$1"; sleep 30','test',marker],{stdio:'ignore'});
  t.after(()=>{try{child.kill('SIGKILL')}catch{}});
  const result=new Promise(resolve=>child.once('exit',(code,signal)=>resolve({code,signal})));
  for(let i=0;i<50&&!fs.existsSync(marker);i++) await new Promise(r=>setTimeout(r,50));
  assert.ok(fs.existsSync(marker));
  child.kill('SIGTERM');
  const done=await result;
  assert.equal(done.code,143);
});

test('profile restore rejects archive symlinks and leaves existing files unchanged', t=>{
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-link-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  const home=path.join(tmp,'home'), profile=path.join(home,'.hermes'), store=path.join(home,'.local/state/aksara-agents/backups');
  fs.mkdirSync(profile,{recursive:true}); fs.mkdirSync(store,{recursive:true});
  fs.writeFileSync(path.join(profile,'config.yaml'),'keep');
  const bad=path.join(store,'link.tar.gz');
  assert.equal(spawnSync('python3',['-c','import sys,tarfile; t=tarfile.open(sys.argv[1],"w:gz"); i=tarfile.TarInfo("config.yaml"); i.type=tarfile.SYMTYPE; i.linkname="/etc/passwd"; t.addfile(i); t.close()',bad]).status,0);
  fs.chmodSync(bad,0o600);
  const r=spawnSync('python3',[path.join(assets,'aksara-profile.py'),'restore','link.tar.gz'],{env:{...process.env,HOME:home,HERMES_HOME:profile}});
  assert.notEqual(r.status,0);
  assert.equal(fs.readFileSync(path.join(profile,'config.yaml'),'utf8'),'keep');
});
test('direct installs and repairs take the agent session lock',()=>{
  const s=fs.readFileSync(path.join(assets,'aksara-agents'),'utf8');
  assert.match(s,/session-\$agent\.lock" bash \/usr\/local\/bin\/aksara-agents install-session-locked/);
  assert.match(s,/session-\$agent\.lock" bash \/usr\/local\/bin\/aksara-agents repair-locked/);
});

test('Cortex GitHub browser bridge runs inside Ubuntu and queues a bounded device-flow URL', t => {
  const browser = path.join(assets, 'aksara-browser');
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'cortex-browser-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));
  fs.mkdirSync(path.join(root, 'tmp'), { recursive: true });
  const url = 'https://github.com/login/device';
  const env = { ...process.env, CORTEX_ROOT: root };
  const opened = spawnSync('bash', [browser, url], { encoding: 'utf8', env });
  assert.equal(opened.status, 0, opened.stderr);
  assert.equal(fs.readFileSync(path.join(root, 'tmp', 'aksara-browser-request'), 'utf8'), url + '\n');
  const rejected = spawnSync('bash', [browser, 'file:///etc/passwd'], { encoding: 'utf8', env });
  assert.equal(rejected.status, 2);
});

test('Cortex GitHub uses a guest browser path and a persistent projects folder without legacy UI copy', () => {
  const runtime = fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt', 'utf8');
  const screen = fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt', 'utf8');
  assert.ok(runtime.includes('"BROWSER=/usr/local/bin/aksara-browser"'));
  assert.ok(!runtime.includes('File(Environment.getCortexRoot(context),"usr/local/bin/aksara-browser").absolutePath'));
  assert.ok(runtime.includes('private fun ensureTermuxHome(context: Context)'));
  assert.ok(runtime.includes('listOf("bin", "projects", "tmp", "storage")'));
  assert.ok(runtime.includes('git rev-parse --show-toplevel'));
  assert.ok(!screen.includes('Termux workspace: ~/projects'));
  assert.ok(!screen.includes('Clone with: gh repo clone OWNER/REPO'));
  assert.ok(screen.includes('Open Projects Folder'));
  assert.ok(screen.includes('CortexModalAction("Open Projects Folder","cortex-folder")'));
  const artwork = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt', 'utf8');
  assert.match(artwork, /"cortex-folder" to "cortex-folder"/);
  assert.match(artwork, /"cortex-folder" to R\.drawable\.humanistic_cortex_folder/);
});

// Regression: FFmpeg rejects GNU --version (exit 8). Doctor must probe each
// executable with its real version flag and classify genuine failures.
function fakeBin(dir, name, body) { fs.writeFileSync(path.join(dir,name),'#!/bin/bash\n'+body+'\n',{mode:0o755}); }
const ffmpegLike = 'if [ "$1" = -version ]; then echo "ffmpeg version 8.0.1"; exit 0; fi; echo "Unrecognized option \'$1\'." >&2; exit 8';
test('cortex_probe uses -version for FFmpeg family and --version elsewhere', () => {
  const r=run('for b in ffmpeg ffprobe ffplay /usr/bin/ffmpeg git node; do cortex_version_args "$b"; done');
  assert.equal(r.stdout.trim().split('\n').join(' '),'-version -version -version -version --version --version');
});
test('cortex_probe: healthy, missing, broken, invalid, permission and timed-out executables', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-probe-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  const env={PATH:tmp+':'+process.env.PATH};
  const probe=(name,limit='5')=>{const r=run('cortex_probe "$1" "$2"; rc=$?; printf "%s|%s" "$rc" "$CORTEX_PROBE_REASON"',[name,limit],env); return r.stdout;};
  fakeBin(tmp,'ffmpeg',ffmpegLike);
  assert.equal(probe('ffmpeg'),'0|ok');
  assert.equal(probe('cortex_absent_tool'),'127|binary missing');
  fakeBin(tmp,'brokenlib','echo "brokenlib: error while loading shared libraries: libavcodec.so.61: cannot open shared object file" >&2; exit 127');
  assert.equal(probe('brokenlib'),'127|missing shared library');
  fakeBin(tmp,'badflag',ffmpegLike.replace('-version','-never'));
  assert.equal(probe('badflag'),'8|invalid invocation');
  fakeBin(tmp,'failing','exit 3');
  assert.equal(probe('failing'),'3|non-zero exit 3');
  fakeBin(tmp,'hang','sleep 30');
  assert.equal(probe('hang','1'),'124|timeout');
  fs.writeFileSync(path.join(tmp,'noexec'),'#!/bin/bash\nexit 0\n',{mode:0o644});
  // command -v ignores non-executable files: a non-executable file is not a usable binary.
  assert.match(probe('noexec'),/^(127\|binary missing|126\|permission failure)$/);
  fs.writeFileSync(path.join(tmp,'badelf'),'\x7fELF\x02garbage',{mode:0o755});
  assert.match(probe('badelf'),/^\d+\|(loader failure|permission failure|non-zero exit \d+)$/);
});
test('dependency report passes when every required probe genuinely passes, fails with a reason otherwise', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-deps-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  for (const b of ['curl','python3','git','node','npm','rg','gcc','readelf']) fakeBin(tmp,b,'[ "$1" = --version ] || exit 2; echo ok');
  fakeBin(tmp,'ffmpeg',ffmpegLike);
  fakeBin(tmp,'dpkg-query','printf "ii  1.0"');
  const env={PATH:tmp+':'+process.env.PATH};
  let r=run('cortex_dependency_report',[],env);
  assert.equal(r.status,0,r.stdout);
  assert.match(r.stdout,/\[PASS\] Media -> ffmpeg -> ffmpeg \(ii  1\.0\)/);
  assert.doesNotMatch(r.stdout,/MISSING\/DEGRADED/);
  fakeBin(tmp,'ffmpeg','echo "ffmpeg: error while loading shared libraries: libswscale.so.8" >&2; exit 127');
  r=run('cortex_dependency_report',[],env);
  assert.equal(r.status,1);
  assert.match(r.stdout,/\[MISSING\/DEGRADED\] Media -> ffmpeg -> ffmpeg \(ii  1\.0\): missing shared library/);
});
test('every FFmpeg probe in Cortex scripts uses -version', () => {
  for (const f of fs.readdirSync(assets)) {
    const p=path.join(assets,f); if (!fs.statSync(p).isFile()) continue;
    assert.doesNotMatch(fs.readFileSync(p,'utf8'),/ff(mpeg|probe)["']?,?\s*["']?--version/,f);
  }
});
