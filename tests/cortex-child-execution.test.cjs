const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {spawnSync}=require('node:child_process');
const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor','utf8');
const start=script.indexOf('    execution_probe() {');
const end=script.indexOf('    export LC_ALL=C',start);
assert.ok(start>=0 && end>start);
const probe=script.slice(start,end);
function run(command){
  return spawnSync('bash',['-c','failed=0\n'+probe+'\n'+command+'\nexit "$failed"'],{encoding:'utf8',timeout:10000});
}
test('child probe verifies marker, not exit code alone',()=>{
  let r=run("execution_probe good bash -c 'printf CORTEX_CHILD_OK'");
  assert.equal(r.status,0); assert.match(r.stdout,/\[PASS\] good/);
  r=run("execution_probe false_success bash -c 'printf wrong'");
  assert.equal(r.status,1); assert.match(r.stdout,/\[FAIL 0\] false_success/);
});
test('child probe classifies denial without printing arbitrary output',()=>{
  const r=run("execution_probe denied bash -c 'echo permission denied private-details >&2; exit 126'");
  assert.equal(r.status,1); assert.match(r.stdout,/EACCES/); assert.doesNotMatch(r.stdout,/private-details/);
});
test('execution matrix includes absolute and physical Bash plus Node Python and agent boundary',()=>{
  for(const label of ['Bash guest path','Bash rootfs path','Bash nested child and pipeline','Python subprocess -> Bash','Node child_process -> Bash','Python subprocess -> Git','Python subprocess -> FFmpeg','Antigravity CLI launcher (version only)'])assert.ok(script.includes(label));
  assert.match(script,/launcher success is not tool success/);
});
