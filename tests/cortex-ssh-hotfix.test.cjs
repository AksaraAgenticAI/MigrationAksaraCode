const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const manager=fs.readFileSync(root+'CortexSshManager.kt','utf8');
const screen=fs.readFileSync(root+'CortexPreviewScreen.kt','utf8');
const panel=fs.readFileSync(root+'CortexNativeAgentPanel.kt','utf8');
const cli=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace','utf8');
test('SSH composer dispatch is explicitly separated from the local branch',()=>{
 assert.match(screen,/onEnter=\{val value=input;if\(remote!=null\)\{if\(vm\.sshReady\(selectedSlot\)\)vm\.ssh\.review\(selectedSlot,value\)\}else if\(nativeSelected\)/);
 assert.match(manager,/val key=request\.target\.revision to request\.slot/);
 assert.match(manager,/CortexProjectRequest\(request\.target,prompt=request\.prompt,session=session/);
 assert.match(manager,/if\(!success\)verified=verified-request\.target\.revision/);
 assert.doesNotMatch(manager,/requestNative\(|vm\.submit\(/);
});
test('SSH profile verification and removal preserve pinned host identity',()=>{
 assert.match(manager,/listOf\("dispatch",target\.name,target\.revision,"\/bin\/true"\)/);
 assert.match(manager,/listOf\("remove",target\.name,"--revision",target\.revision\)/);
 assert.match(cli,/if args\.revision is not None:\s+require\(args\.revision == revision/);
 assert.match(cli,/StrictHostKeyChecking=yes/);
 assert.match(manager,/I verified this fingerprint independently/);
 assert.match(manager,/Enter passwords only in the SSH terminal/);
 assert.match(screen,/sshMasters\.remove\(entry\.key\)\?\.let\(ssh::invalidate\)/);
});
test('SSH UI reuses the existing approval and terminal owners',()=>{
 assert.ok(screen.indexOf('CortexSshHubRow(vm.ssh)')<screen.indexOf('AksaraSettingsRow("GitHub"'));
 assert.match(panel,/CortexSharedAgentApproval\(slot,controller\)/);
 assert.match(manager,/CortexSharedAgentApproval\(it,manager\.controllerForApproval\(\)\)/);
 assert.match(screen,/launchAgent\(slot,"connect",project=target\)/);
 assert.match(screen,/if\(sshAuthentication\)Text/);
});

test('Cortex Hub uses aligned shared rows and evidence-backed status',()=>{
 assert.match(manager,/AksaraSettingsRow\("SSH","server",open,value=uiStatusLabel\(status\)/);
 assert.match(screen,/value=githubStatus/);
 assert.match(screen,/CortexPanelProbe\.github\(context,false\)/);
 assert.match(screen,/value=if\(runtimeMetrics!=null\)uiLabel\("Monitoring","Memantau"\)/);
});
test('Aksara Local is the second selector route, explicitly returning from SSH; no separate local dock',()=>{
 const selector=screen.slice(screen.indexOf('private fun CortexEngineSelector('),screen.indexOf('private fun CortexAgentSlotPreview('));
 const order=['Cortex Ubuntu','Aksara Local','Aksara Askesis','Hermes Agent','OpenCode-ZEN'].map(label=>selector.indexOf('CortexSelectorItem("'+label+'"'));
 assert.ok(order.every((n,i)=>n>=0&&(i===0||n>order[i-1])));
 assert.doesNotMatch(selector,/allowAutomatic|Text\(uiLabel\("Automatic"/);
 assert.doesNotMatch(screen,/uiLabel\("Local","Tempatan"\)/);
 assert.match(screen,/if\(!vm\.ssh\.taskLocked\)\{vm\.chooseSsh\(null\);vm\.selectAutomaticEngineering\(\)\}/);
 assert.match(manager,/AgentButton\("Use SSH in Code",enabled\)\{vm\.chooseSsh\(target\)\}/);
});
