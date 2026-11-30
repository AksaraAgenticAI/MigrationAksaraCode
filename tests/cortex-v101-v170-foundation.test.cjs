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
  assert.match(screen,/CortexTriNode\(slot,health/);
  const terminal=section(screen,'Text(selectedSlot.label','HorizontalDivider(color=glassEdge.copy(alpha=.45f))');
  assert.match(terminal,/CortexTriNode\(slot,health/);
  assert.doesNotMatch(screen,/Text\("\$\{vm.activeCount\}\/3 Active"/);
  const chip=section(screen,'private fun CortexSessionChip','private fun CortexAgentSlotPreview');
  assert.match(chip,/height\(51.dp\)/);assert.doesNotMatch(chip,/Text\(status/);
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

test('provider catalog contains 28 explicit presets and key-only native setup',()=>{
 const catalog=read(kotlin+'CortexAgentCredential.kt');
 const rows=[...catalog.matchAll(/"([a-z0-9-]+)" to Preset\("([A-Z0-9_]+)","([^"]+)"\)/g)];
 assert.equal(rows.length,28);
 assert.equal(new Set(rows.map(r=>r[1])).size,28);
 assert.ok(rows.some(r=>r[1]==='openrouter'&&r[3]==='openrouter/free'));
 assert.match(bridge,/valid_key_provider\(provider,variable,registry_lookup\)/);
 assert.match(bridge,/if provider=="openrouter":\s+return variable=="OPENROUTER_API_KEY"/);
 assert.match(bridge,/variable in config.api_key_env_vars/);
 assert.match(bridge,/get_env_value_prefer_dotenv\(variable\)!=key/);
 assert.match(panel,/AksaraGlassModal\(onClose=\{providerMenu=false\}/);
 assert.match(panel,/Column\(Modifier.weight\(1f\).verticalScroll/);
 assert.doesNotMatch(panel,/Disimpan dalam profil Hermes; menggantikan/);
 assert.match(panel,/Text\(id,color=if\(selected==id\)agentGold else agentText/);
 assert.match(panel,/CortexAgentProviders.defaultModel\(slot,id\)/);
});
test('PNPM bundled tarball is checked and offline repair is tested',()=>{
 const build=read('android-native/scripts/build-cortex-workstation.sh');
 const runtime=read(kotlin+'CortexPreviewRuntime.kt');
 const smoke=read(root+'assets/cortex-foundation/aksara-workstation');
 const workflow=read('.github/workflows/aksara-cortex-preview.yml');
 assert.match(build,/pnpm_version=10\.34\.7/);
 assert.match(build,/test "\$actual" = "\$pnpm_integrity"/);
 assert.match(build,/PNPM repair: attempting bundled package/);
 assert.match(runtime,/stagePnpmRepair/);
 assert.match(runtime,/pnpmSha256/);
 assert.match(smoke,/npm --cache "\$cache" --offline install/);
 assert.match(workflow,/assets\/pnpm-10\.34\.7\.tgz/);
});
test('team handoff shares workspace and unresolved review survives queue recovery',()=>{
 const chat='android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
 const core=read(chat+'AutonomousCore.kt');
 const bundle=read(chat+'AutonomousAgentBundle.kt');
 const queue=read(chat+'AutonomousTaskQueue.kt');
 assert.match(core,/teamPlan=plan.take\(12000\),workspaceOverride=shared/);
 assert.match(core,/Team builder OpenCode tidak tersedia/);
 assert.match(bundle,/if\(reviewPassed==false\)"partial"/);
 assert.match(queue,/entry.state=="partial"\|\|artifactPartial/);
 assert.match(controller,/state\(it\).workspace==old.workspace/);
 assert.match(screen,/onMonitor=\{dialog="Runtime"\}/);
});

test('simple settings and storage icon keep advanced functionality opt-in',()=>{
 const c=read(kotlin+'CortexAgentCredential.kt');
 assert.match(c,/openrouter\/openrouter\/free/);
 assert.match(panel,/Change Model \(Optional\)/);
 assert.match(panel,/Advanced Settings/);
 assert.match(screen,/"Storage" to "cortex-folder"/);
 assert.match(screen,/private fun CortexFolderIcon/);
});
test('native queue persists before admission and never replays an interrupted task',()=>{
 const queue=read(kotlin+'CortexNativeQueue.kt');
 const history=read(kotlin+'CortexAgentHistory.kt');
 assert.match(queue,/if\(it.state=="Running"\)it.copy\(state="Interrupted"\)/);
 assert.match(queue,/indexOfFirst\{it.state=="Queued"\}/);
 assert.match(controller,/q=q.mark\(current,"Running"\)\s+persistQueue\(slot,q\)/);
 assert.match(controller,/receipt.await\(\)/);
 assert.match(controller,/if\(!success\)break/);
 assert.match(history,/cipher.updateAAD\(\("queue:"\+slot.name\)/);
 assert.match(history,/put\("durationMs",row.durationMs\)/);
 assert.match(panel,/Continue Remaining/);
});
test('approval recovery resumes an exact official session and offline audit is scoped',()=>{
 const agents=read(root+'assets/cortex-foundation/aksara-agents');
 assert.match(agents,/resume-approval-locked/);
 assert.match(agents,/exec hermes --resume "\$3"/);
 assert.match(panel,/Review in Hermes Session/);
 assert.match(doctor,/--skill-audit/);
 assert.match(doctor,/Shell heredoc/);
 assert.match(doctor,/--repair-workstation/);
 assert.match(doctor,/session-opencode.lock.*session-hermes.lock/);
});

test('locked signature terminal is installed and parsed as Bash',()=>{
 const runtime=read(kotlin+'CortexPreviewRuntime.kt');
 const script=root+'assets/cortex-foundation/aksara-signature-terminal';
 const rc=read(script);
 assert.match(runtime,/"aksara-signature-terminal"/);
 assert.match(screen,/"--rcfile", "\/usr\/local\/bin\/aksara-signature-terminal", "-i"/);
 for(const label of ['Aksara Linux • Cortex Engine Terminal','Developer Workstation Environment','Native ELF Loader','Android Sandbox','uname -r','uname -m','git symbolic-ref','CORTEX_PROMPT_EXIT'])assert.ok(rc.includes(label));
 assert.doesNotMatch(rc,/PTY Ready|Rootless|PRoot-free/);
 const result=require('node:child_process').spawnSync('bash',['-n',script],{encoding:'utf8'});
 assert.equal(result.status,0,result.stderr);
});
test('provider online requires successful inference; storage order and CPU are live',()=>{
 assert.match(controller,/inferenceOnline\[slot\]=result.exit==0&&result.answer.isNotBlank\(\)/);
 assert.match(screen,/nativeAgents.isOnline\(slot\) -> "Online"/);
 assert.match(screen,/"GitHub" to "repo-branch","Packages" to "grid","Doctor" to "activity","Storage" to "cortex-folder"/);
 const storage=section(screen,'private fun CortexStorageBrowser','private fun CortexSessionChip');
 assert.doesNotMatch(storage,/Text\("Refresh"/);
 assert.match(storage,/LaunchedEffect\(folder,resume\)/);
 assert.ok(storage.indexOf('Text("Import"')<storage.indexOf('Text("Export"')&&storage.indexOf('Text("Export"')<storage.indexOf('Text("Download"'));
 assert.match(screen,/Process.getElapsedCpuTime\(\)/);
 assert.match(screen,/Aksara app CPU, excludes Linux child processes/);
 assert.doesNotMatch(screen,/Text\("CPU aplikasi Aksara sahaja/);
});

test('Cortex Agent Chat uses aligned bubbles for current and saved turns',()=>{
 const bubble=section(panel,'private fun CortexAgentBubble','private fun AgentButton');
 assert.match(bubble,/if\(fromUser\)"Aksara Agent" else if\(slot==CortexSlot.OPENCODE\)"OpenCode Agent" else "Hermes Agent"/);
 assert.match(bubble,/if\(fromUser\)Alignment.CenterEnd else Alignment.CenterStart/);
 assert.match(bubble,/if\(fromUser\)Color\(0x26DFC18B\) else Color\(0x25101014\)/);
 assert.match(bubble,/else AgentMarkdown\(value.take\(100000\)\)/);
 assert.match(panel,/CortexAgentBubble\(slot,turn.prompt,fromUser=true\)/);
 assert.match(panel,/CortexAgentBubble\(slot,turn.answer,fromUser=false,status=turn.status\)/);
 assert.match(panel,/CortexAgentBubble\(slot,s.prompt,fromUser=true\)/);
 assert.match(panel,/CortexAgentBubble\(slot,s.answer,fromUser=false/);
 assert.doesNotMatch(panel,/Text\("❯ User"/);
 const header=section(panel,'Row(Modifier.fillMaxWidth().padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp))','if(!controller.historyReady(slot))');
 assert.ok(header.includes('Modifier.size(32.dp)'));
 assert.ok(header.includes('Agentic Coding Agent'));
 assert.ok(header.includes('Autonomous Intelligence Agent'));
 assert.ok(header.indexOf('Agentic Coding Agent')<header.indexOf('Text(health'));
 assert.ok(header.indexOf('Text(health')<header.indexOf('Text(s.model'));
 assert.ok(header.indexOf('Text(s.model')<header.indexOf('IconButton(onClick={showSettings'));
 assert.equal((header.match(/Row\(Modifier.fillMaxWidth\(\),verticalAlignment/g)||[]).length,2);
 assert.doesNotMatch(header,/Text\(slot.label|Autonomous Intelligence Engine|else "Autonomous"/);
 assert.doesNotMatch(panel,/AgentLine\("(Last Operation|Duration|Exit Code)"/);
 assert.match(panel,/s.exit\?\.let\{"Exit \$it"\}/);
 assert.match(panel,/scroll.scrollTo\(next\)/);
});
