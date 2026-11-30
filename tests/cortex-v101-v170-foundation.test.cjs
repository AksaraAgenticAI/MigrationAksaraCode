const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/';
const kotlin=root+'java/my/aksara/nativeapp/core/linux/';
const read=name=>fs.readFileSync(name,'utf8');
const screen=read(kotlin+'CortexPreviewScreen.kt');
const probe=read(kotlin+'CortexPanelProbe.kt');
const controller=read(kotlin+'CortexNativeAgentController.kt');
const engine=read(kotlin+'CortexNativeAgentEngine.kt');
const panel=read(kotlin+'CortexNativeAgentPanel.kt');
const bridge=read(root+'assets/cortex-foundation/aksara_hermes_bridge.py');
const doctor=read(root+'assets/cortex-foundation/aksara-doctor');
function section(s,a,b){const i=s.indexOf(a),j=s.indexOf(b,i);assert.ok(i>=0&&j>i);return s.slice(i,j);}
test('dialog open auto loads; manual refresh and full inventory UI removed',()=>{
  const packages=section(screen,'private fun CortexPackagesPanel','private fun CortexGitHubPanel');
  const github=section(screen,'private fun CortexGitHubPanel','private fun CortexDoctorPanel');
  const doc=section(screen,'private fun CortexDoctorPanel','/** Refresh local inventory');
  assert.match(packages,/LaunchedEffect\(runtime,resume\)/);
  assert.match(github,/LaunchedEffect\(runtime,resume\)/);
  assert.doesNotMatch(packages,/Full Inventory|Text\("Refresh"/);
  assert.doesNotMatch(github,/Refresh Status/);
  assert.match(doc,/mutableIntStateOf\(1\)/);
  assert.match(doc,/quickDoctor/);
  for(const label of ['Run Full Diagnostics','Network Diagnostics','Dependency Inventory'])assert.ok(doc.includes(label));
  assert.ok(github.includes('Connect GitHub')&&github.includes('Trust Current Repository'));
});
test('quick doctor avoids network and build tasks, marks presence-only checks',()=>{
  const quick=section(probe,'private val QUICK_LOCAL','private val GITHUB_LOCAL');
  assert.doesNotMatch(quick,/curl |apt-get update|gcc -c|--network|--repair/);
  assert.match(quick,/present \(not execution tested\)/);
  assert.doesNotMatch(quick,/\$(?:CORTEX_ROOT|label|tool|failed)/);
  assert.ok(quick.length<1500);
  assert.match(doctor,/\[MISSING\].*failed=1/);
});
test('header maps each real slot individually and preserves animation gating',()=>{
  assert.match(screen,/CortexSlot.entries.forEach \{ slot ->\s+val health=vm.slotStatus\(slot\)/);
  assert.match(screen,/CortexTriCoreIcon\(slot,health/);
  assert.match(screen,/"GitHub" to "repo-branch"/);
  assert.match(screen,/private fun CortexRepoBranch/);
  assert.match(screen,/pulsing&&animate&&motion/);
});
test('Hermes configuration stage is bounded, allowlisted and credentials stay out of UI',()=>{
  assert.match(bridge,/CORTEX_CONFIG_STAGE=\x27\+stage/);
  for(const stage of ['payload','official_writer','read_profile','clear_stale_route','save_credential','save_route','verify_route'])assert.ok(bridge.includes("stage='"+stage+"'"));
  assert.match(engine,/log.length\(\)>65536L/);
  assert.match(engine,/stages\[line.substringAfter\('='/);
  assert.match(engine,/log.delete\(\)/);
  assert.match(controller,/hermesProfileConfigured.remove\(slot\)/);
});
test('elapsed duration comes from monotonic task clock; cards use observed artifacts',()=>{
  assert.match(controller,/val started=android.os.SystemClock.elapsedRealtime\(\)/);
  assert.match(controller,/durationMs=\(android.os.SystemClock.elapsedRealtime\(\)-started\)/);
  assert.match(panel,/s.artifacts.take\(3\)/);
  assert.match(panel,/previewArtifact=entry.relative/);
  assert.match(panel,/lifecycle.repeatOnLifecycle\(Lifecycle.State.RESUMED\)/);
});
