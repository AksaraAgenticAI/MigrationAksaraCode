const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const manager=fs.readFileSync(root+'CortexSshManager.kt','utf8');
const screen=fs.readFileSync(root+'CortexPreviewScreen.kt','utf8');
const panel=fs.readFileSync(root+'CortexNativeAgentPanel.kt','utf8');
const cli=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace','utf8');
test('Named workspace dispatch binds destination, capability and session before confirmation',()=>{
 assert.match(screen,/onEnter=\{val value=input;if\(project!=null\)\{vm\.ssh\.review\(selectedSlot,value,vm\.automaticEngineering,vm::sshReady\)\}else if\(nativeSelected\)/);
 assert.match(manager,/val key=request\.target\.revision to request\.slot/);
 assert.match(manager,/CortexProjectRequest\(request\.target,prompt=request\.prompt,session=request\.session/);
 assert.match(manager,/selected!=request\.target\|\|!ready\(request\.slot\)\|\|!canSubmit\(request\.slot\)\|\|\s+session\(request\.slot\)!=request\.session\|\|vaultProfile\(request\.slot\)!=request\.vaultProfile/);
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
 assert.match(screen,/launchAgent\(slot,operation,project=target\)/);
 assert.match(screen,/project!=null&&vm\.hasProjectTerminal\(selectedSlot,project\)/);
 assert.match(screen,/if\(sshAuthentication\)Text/);
 // The composer appears once the runtime is ready; the installer owns the single action before that.
 assert.match(screen,/else if\(!projectTerminalVisible&&\(project!=null\|\|vm\.session!=null\|\|vm\.status=="Ready"\)\) CortexCommandBar/);
 assert.match(screen,/vm\.toggleProjectTerminal\(selectedSlot\)/);
 assert.match(manager,/onTerminal\(target,"connect"\)/);
 assert.match(manager,/onTerminal\(target,"shell"\)/);
 assert.match(manager,/onTerminal\(target,"sftp"\)/);
 assert.match(manager,/onTerminal\(target,"agent"\)/);
});

test('project Vault selection is local-only and manual MCP reuses the existing consent surface',()=>{
 const engine=require('./lib/cortex-engine-source.cjs').engineSource();
 assert.match(manager,/if\(target\.remote\|\|slot==CortexSlot\.MAIN\|\|checking\|\|taskLocked\)return/);
 assert.match(engine,/require\(kind=="project-turn"&&project\?\.target\?\.remote==false\)/);
 assert.match(engine,/CortexProfileVault\.selected\(context,slot\)\?\.takeIf\{it\.info==expected\}/);
 assert.match(engine,/credential\.applyTo\(environment\(\)\)/);
 assert.match(screen,/McpPluginsDialog\(onClose=\{closeDialog\(\)\}\)/);
 assert.doesNotMatch(manager,/McpIntegrationService|callTool\(/);
});

test('SSH and legacy project views share the revision-bound file and Git controls',()=>{
 const controller=fs.readFileSync(root+'CortexNativeAgentController.kt','utf8');
 const files=panel.slice(panel.indexOf('internal fun CortexProjectFiles('),panel.indexOf('internal fun CortexSharedAgentApproval('));
 assert.match(screen,/"Project Files" -> project\?\.let \{ target->/);
 assert.match(screen,/CortexProjectFiles\(inspector,vm,target\)/);
 assert.match(panel,/CortexProjectFiles\(slot,vm,target\)/);
 assert.match(files,/val request=CortexProjectRequest\(target\)/);
 assert.match(files,/remember\(slot,target\.revision\).*CortexProjectBuffer/);
 assert.match(files,/controller\.inspect\(slot,"project-files",project=request\)/);
 assert.match(files,/controller\.inspect\(slot,kind,project=request\)/);
 assert.match(controller,/if\(project!=null\|\|kind=="project-list"\)CortexAgentRuntime\.home\(app\)/);
});

test('Cortex Hub uses aligned shared rows and evidence-backed status',()=>{
 assert.match(manager,/AksaraSettingsRow\("SSH","ssh",open,value=uiStatusLabel\(status\)/);
 assert.match(screen,/value=githubStatus/);
 assert.match(screen,/CortexPanelProbe\.github\(context,false\)/);
 assert.match(screen,/AksaraSettingsRow\("Doctor","diagnostics",\{dialogOrigin="Cortex HUB";dialog="Doctor"\},iconColor/);
});
test('Adaptive selection stays in the named local or SSH workspace',()=>{
 const hub=screen.slice(screen.indexOf('"Cortex HUB" -> AksaraSettingsCluster'),screen.indexOf('"SSH" -> if(vm.status!="Ready")'));
 assert.doesNotMatch(hub,/Tasks|Terminal|Execution Environment|selectAutomaticEngineering/);
 assert.doesNotMatch(screen,/allowAutomatic|Text\(uiLabel\("Automatic"/);
 assert.doesNotMatch(screen,/uiLabel\("Local","Tempatan"\)/);
 // The environment follows the Terminal: no composer or Hub selector; local projects match the shell directory.
 assert.doesNotMatch(screen,/onEnvironment|CortexEnvironmentButton|"Execution Environment"/);
 assert.match(screen,/ssh\.profiles\.firstOrNull\{!it\.remote&&CortexComposerRoute\.within\(cwd,CortexComposerRoute\.localPath\(it\.label\)\)\}/);
 assert.match(screen,/canSubmitTask\(prompt:String\):Boolean=selectedSlot==CortexSlot\.MAIN&&ssh\.selected==null/);
 assert.match(manager,/automaticSlot\(\)\?:CortexSlot.valueOf\(EngineeringRoutePolicy.preferred\(\).name\)/);
 assert.match(manager,/automaticSlots\[request.target.revision\]=request.slot/);
 assert.doesNotMatch(manager,/fun CortexSshEnvironmentPanel|fun registerLocal/);
 assert.match(screen,/CortexSshConversation\(vm.ssh,selectedSlot,vm.automaticEngineering/);
 assert.match(manager,/AgentButton\("Switch to Local",enabled\)\{vm\.chooseSsh\(null\)\}/);
 assert.match(manager,/AgentButton\("Use SSH in Code",enabled\)\{vm\.chooseSsh\(target\)\}/);
});


test('SSH registration uses bounded IME-aware scroll with independent fixed actions',()=>{
 const modal=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraGlassModal.kt','utf8');
 const ssh=manager.slice(manager.indexOf('fun CortexSshManagerPanel('),manager.indexOf('fun CortexSshConversation('));
 assert.match(screen,/imeAware=title=="SSH"/);
 assert.match(screen,/"SSH" -> Modifier\.weight\(1f,fill=false\)\.fillMaxWidth\(\)/);
 assert.match(modal,/if\(imeAware\)Modifier\.imePadding\(\) else Modifier/);
 assert.match(ssh,/Column\(Modifier\.weight\(1f,fill=false\)\.fillMaxWidth\(\)\.verticalScroll\(rememberScrollState\(\)\)/);
 assert.match(ssh,/Row\(Modifier\.fillMaxWidth\(\),horizontalArrangement=Arrangement\.spacedBy\(8\.dp\)\)\s*\{\s*if\(!add\)/);
 assert.match(ssh,/AgentButton\("Register",enabled&&verifiedKey&&fingerprint!=null&&\(!keyAuth\|\|identity\.isNotBlank\(\)\)\)/);
 assert.match(panel,/LaunchedEffect\(focused,keyboardInset\)\{if\(focused\)requester\.bringIntoView\(\)\}/);
});
