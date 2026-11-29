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

test('health never mistakes missing Hermes configuration for readiness', t => {
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-test-'));
  t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
  fs.writeFileSync(path.join(tmp,'hermes'),'#!/bin/bash\nexit 0\n',{mode:0o755});
  const env={HOME:tmp,PATH:tmp+':'+process.env.PATH};
  assert.equal(run('cortex_agent_state hermes "$1"',[tmp],env).stdout.trim(),'Setup Required');
});
test('resilience contract never replays interrupted agent commands',()=>{
  const s=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
  assert.match(s,/cortex_session_lifecycle/);
  assert.match(s,/tiada tugasan diulang automatik/);
  const d=fs.readFileSync(path.join(assets,'aksara-doctor'),'utf8');
  assert.match(d,/--repair-apt/);
  assert.match(d,/--no-remove -f install/);
  assert.doesNotMatch(d,/rm[^\n]*\/var\/lib\/dpkg\/lock/);
});
