const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {spawnSync}=require('node:child_process');
const root='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const assets='android-native/app/src/cortex/assets/cortex-foundation/';
const engine=require('./lib/cortex-engine-source.cjs').engineSource();
const controller=fs.readFileSync(root+'CortexNativeAgentController.kt','utf8');
const screen=fs.readFileSync(root+'CortexPreviewScreen.kt','utf8');
const panel=fs.readFileSync(root+'CortexNativeAgentPanel.kt','utf8');
const shell=fs.readFileSync(assets+'aksara-agents','utf8');
test('native UI default, existing raw PTY remains explicit',()=>{
 assert.match(screen,/val nativeSelected=!mainSelected && \(!vm\.raw\(selectedSlot\)\|\|project==null&&vm\.session==null&&vm\.rawActive\(selectedSlot\)\)/);
 assert.match(screen,/ssh\.selected\?\.let \{ target->project\?\.target==target&&!projectTerminalHidden\(selectedSlot\) \} \?: \(project\?\.sshScoped!=true\)/);
 assert.match(screen,/CortexNativeAgentPanel\(selectedSlot/);
 assert.match(screen,/TerminalView\(ctx,null\)/);
 assert.match(screen,/nativeAgents.cancelAll\(\)/);
 assert.match(screen,/nativeAgents.activeSlots\(\)/);
});
test('native install uses existing locking and fixed progress IDs',()=>{
 assert.equal(spawnSync('bash',['-n',assets+'aksara-agents']).status,0);
 assert.match(shell,/native-install\)/);
 assert.match(shell,/native_event preflight running/);
 assert.match(shell,/native_event receipt completed/);
 assert.match(shell,/session-\$agent\.lock/);
 assert.match(engine,/stageIds/);
});
test('official structured streams and literal prompt transport',()=>{
 assert.match(engine,/"run","--format","json","--agent",mode/);
 assert.match(engine,/"--",prompt/);
 const policy=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/EngineeringRoutePolicy.kt','utf8');
 assert.match(engine,/EngineeringRoutePolicy\.hermesStreamArgs\(workspacePath,session\)/);
 assert.match(policy,/"chat","--oneshot","--format","stream-json","--query-file","-"/);
 assert.match(engine,/EngineeringRoutePolicy\.completedHermesResult\(finalCode\)/);
 assert.match(engine,/outputStream.use\{if\(id=="hermes"/);
 assert.match(engine,/terminal&&finalCode==0/);
 assert.match(engine,/step&&finalCode==null/);
 assert.match(engine,/answer.isNotBlank\(\)/);
 assert.match(engine,/"test","run"->taskArgs/);
 assert.match(shell,/opencode run --standalone/);
 assert.match(engine,/No Engine Event \/ Startup Timeout/);
 assert.match(engine,/withContext\(NonCancellable\)/);
});
test('execution requires confirmation; native credentials are not regular model fields',()=>{
 assert.match(controller,/pending=CortexNativeRequest/);
 assert.match(controller,/val req=old.pending\?:return/);
 assert.match(panel,/uiLabel\("Approve Execution","Luluskan Pelaksanaan"\)/);
 // A request explains itself only: warnings of an earlier task are never part of its approval.
 const approval=panel.slice(panel.indexOf('s.pending?.let{request->'),panel.indexOf('if(s.operation=="install"&&(busy'));
 assert.doesNotMatch(approval,/s\.diagnostic|s\.status/);assert.match(approval,/request\.issue/);
 assert.match(approval,/Show full prompt/);assert.doesNotMatch(approval,/request\.prompt\.take/);
 assert.match(panel,/vm.confirmNative\(slot\)/);
 assert.match(panel,/Configure Provider/);
 assert.match(panel,/vm.showRaw\(slot,"provider"\)/);
 assert.doesNotMatch(panel,/AgentField\("API Key"/);
});
test('workspace and private files are checked, no fabricated agent stages',()=>{
 assert.match(engine,/dir.canonicalFile.parentFile==base/);
 assert.match(engine,/Files.isSymbolicLink/);
 assert.match(panel,/Text\("\$completed \/ \$\{stages\.size\} "\s*\+\s*uiLabel\("stages","tahap"\)/);
 assert.match(panel,/LinearProgressIndicator\(progress=\{completed\.toFloat\(\)\/stages\.size\}/);
 assert.match(panel,/completed=stages.count\{s.stages\[it.first\]=="completed"\}/);
 assert.match(controller,/event.type=="stage"\)s.stages\+\(event.label to event.text\)/);
});

test('Hermes bootstrap retries do not invalidate verified dependency receipts merely for absent legacy venv',()=>{
 assert.match(shell,/rm -f "\$checkpoints\/venv.ok"\s+prepare_pinned_uv\s+official_stage venv 1200/);
 assert.doesNotMatch(shell,/\$source\/\.venv\/bin\/python/);
 assert.match(shell,/return "\$rc"/);
});


test('native terminal keeps daily operations in shared conversation UI',()=>{
 assert.match(panel,/val conversation=s\.turns\.withIndex\(\)\.filter/);
 assert.match(panel,/CortexMessageSelection\(slot,text,fromUser,status,entry\?\.index,entry\?\.value\)/);
 assert.match(controller,/fun deleteLocalMessage/);
 assert.match(panel,/if\(!showSettings\)return@content/);
 assert.doesNotMatch(panel,/AgentButton\("Raw Terminal"\)/);
 assert.match(controller,/models.firstOrNull\{it=="opencode\/big-pickle"\}/);
 assert.match(shell,/--complete-native/);
 assert.match(shell,/native-core-v3/);
 assert.match(shell,/--native-core/);
});


test('both native agents default to execution and use Malaysian Malay guidance without changing the original UI objective',()=>{
 assert.match(controller,/val mode:String="build"/);
 assert.match(engine,/else if\(install\) "" else localizedObjective\(prompt,runCatching\{CortexRuntimeFacts\.collect\(context,folder\)\}/);
 assert.match(engine,/Bahasa Melayu Malaysia/);
 assert.match(engine,/if\(test\) "Reply only with AKSARA_OK/);
 assert.match(controller,/session=if\(req.operation=="run"&&event.session.isNotEmpty\(\)\)/);
 assert.match(panel,/FluidityMarkdown\(value,size=15f,line=23\.85f/);
 const renderer=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/design/FluidityMarkdown.kt','utf8');
 assert.match(renderer,/Markwon\.builder/);
 assert.match(renderer,/setParsedMarkdown/);
 assert.match(panel,/CortexAgentBubble\(slot,s.answer,fromUser=false/);
 assert.match(panel,/else AgentMarkdown\(value.take\(100000\)\)/);
 assert.match(panel,/Retry Task/);
});


test('display history is separately encrypted, bounded and never replayed',()=>{
 const h=fs.readFileSync(root+'CortexAgentHistory.kt','utf8');
 assert.match(h,/AES\/GCM\/NoPadding/);assert.match(h,/noBackupFilesDir/);assert.match(h,/takeLast\(12\)/);
 assert.match(h,/updateAAD\(slot.name/);assert.match(controller,/persistHistory\(slot\)/);
 assert.match(panel,/Clear Local History/);
});


test('session provider configuration does not place keys in prompts, argv or checkpoints',()=>{
 const c=fs.readFileSync(root+'CortexAgentCredential.kt','utf8');
 assert.match(c,/env\[variable\]=secret/);assert.match(c,/OPENROUTER_API_KEY/);
 assert.match(panel,/PasswordVisualTransformation/);assert.match(engine,/credential\?\.applyTo\(builder.environment\(\)\)/);
 assert.match(shell,/session credential requires standalone OpenCode/);
 assert.match(controller,/credentials.remove\(slot\)/);
 assert.match(engine,/val line=scrub\(rawLine\)/);
});


test('Hermes defaults to managed free routing, explicit personal route cannot fallback, and rejects legacy overrides',()=>{
 const bridge=fs.readFileSync(assets+'aksara_hermes_bridge.py','utf8');
 const router=fs.readFileSync(assets+'aksara_hermes_auto_free.py','utf8');
 assert.match(bridge,/from aksara_hermes_auto_free import BASE, MODEL, prepare, serve/);
 assert.match(bridge,/router\.last is None or router\.incomplete/);
 assert.match(router,/ROUTES = \("Kilo", "OVHcloud", "AI Horde"\)/);
 assert.match(router,/kilo-auto\/free/);
 assert.match(bridge,/PersonalRoute\(personal_provider, personal_model, personal_key\)/);
 assert.match(router,/routes = \(self.personal.provider,\) if self.personal is not None else ROUTES/);
 assert.doesNotMatch(engine,/fun configureHermes/);
 assert.doesNotMatch(controller,/CortexNativeAgentEngine\.configureHermes/);
 assert.match(shell,/manual provider setup is retired/);
});

test('ecosystem live status and artifact discovery use actual runtime events and filesystem observations',()=>{
 const art=fs.readFileSync(root+'CortexArtifacts.kt','utf8');
 assert.match(controller,/"tool"->event\.record\?\.kind/);
 assert.match(panel,/s\.liveActivity\.english/);
 // The Dynamic Island owns the timer and Stop; the panel repeats neither.
 assert.doesNotMatch(panel,/elapsedRealtime\(\)|uiLabel\("Stop","Henti"\)/);
 assert.doesNotMatch(panel,/CortexAgentOrbit\(slot,busy,health,[^\n]+Modifier.size\(32.dp\)\)/);
 assert.match(panel,/CortexEvidenceCard\(record\)/);assert.doesNotMatch(panel,/0xFF101010/);
 assert.match(art,/CortexPreviewRuntime.listStorage/);
 assert.match(art,/LinkOption.NOFOLLOW_LINKS/);
 assert.match(art,/TerminalSession\(/);
 assert.match(art,/Run in Terminal/);
 assert.match(controller,/CortexArtifacts.changes\(before,after,runStartedMs\)/);
 assert.match(screen,/Open \/ Preview/);
});
test('Hermes uses upstream real app IDs without suppressing ownership verification',()=>{
 const rt=fs.readFileSync(root+'CortexAgentRuntime.kt','utf8');
 const pr=fs.readFileSync(root+'CortexPreviewRuntime.kt','utf8');
 const diag=fs.readFileSync(assets+'aksara-hermes-diagnose.py','utf8');
 assert.match(rt,/hermesAppIdentity=scriptIndex>=0/);
 assert.match(pr,/android.os.Process.myUid\(\)/);
 assert.match(pr,/CORTEX_IDS=\$uid,\$uid,\$uid/);
 assert.match(diag,/root.lstat\(\).st_uid!=os.geteuid\(\)/);
});


test('operation bar stays outside scroll and shared artifact reader is used by both surfaces',()=>{
 assert.ok(panel.indexOf('s.liveActivity.english')<panel.indexOf('verticalScroll(scroll)'));
 const art=fs.readFileSync(root+'CortexArtifacts.kt','utf8');
 const common='android-native/app/src/main/java/my/aksara/nativeapp/';
 const card=fs.readFileSync(common+'feature/chat/AutonomousVideoCard.kt','utf8');
 const reader=fs.readFileSync(common+'core/storage/ArtifactReadPreview.kt','utf8');
 assert.match(art,/ArtifactReadPreview.readText/);assert.match(card,/ArtifactReadPreview.readText/);
 assert.match(reader,/PdfRenderer/);assert.match(reader,/NOFOLLOW_LINKS/);
});

test('Hermes execution policy remains an explicit owner choice with official profile configuration',()=>{
 assert.match(shell,/execution-policy-locked/);
 assert.match(shell,/consent "Apply this policy to the current Hermes profile\?"/);
 assert.match(shell,/hermes config set approvals.single_query_mode "\$policy"/);
 assert.match(panel,/Hermes Execution Policy/);
 assert.match(controller,/CortexTaskOutcome\.deliverable\(req\.prompt/);
 assert.match(fs.readFileSync(root+'CortexTaskActivity.kt','utf8'),/CortexTaskEvidence\.missing\(prompt,changed\)/);
});
test('Main Session uses the canonical agent root path without globally changing shell identity',()=>{
 assert.match(screen,/CortexPreviewRuntime.agentArgv\(app, "--rcfile", "\/usr\/local\/bin\/aksara-signature-terminal", "-i"\), shellEnv.map/);
 assert.match(screen,/val shellEnv=CortexPreviewRuntime.agentEnv\(app\)/);
 assert.match(screen,/CortexProfileVault.selected\(app,CortexSlot.MAIN\)/);
});

test('project Python uses isolated workspace environment and gateway recovery is owner initiated',()=>{
 assert.match(shell,/project-python\)/);
 assert.match(shell,/uv pip install --python "\$envdir\/bin\/python"/);
 assert.match(shell,/consent "Stop the current Hermes gateway and ensure a fresh runtime\?"/);
 assert.match(shell,/hermes gateway ensure --timeout 60/);
 assert.match(engine,/Markdown sah/);
});


test('integrated install uses explicit owner actions; obsolete OAuth route is retired',()=>{
 assert.match(screen,/fun installNative\(slot:CortexSlot\)/);
 assert.match(panel,/Install & Verify Agent/);
 assert.match(shell,/ffprobe:ffmpeg sqlite3:sqlite3/);
 assert.doesNotMatch(shell,/setup_antigravity\(\)/);
 assert.doesNotMatch(panel,/Setup Antigravity OAuth/);
 assert.match(shell,/Hermes Auto Free replaced manual OAuth setup/);
 assert.match(shell,/execution-policy-locked/);
});


test('workstation preflight is separate from core update and fails on broken executable',()=>{
 assert.match(shell,/ensure_agent_prerequisites "\$agent" workstation/);
 assert.match(shell,/ensure_agent_prerequisites "\$agent" core/);
 assert.match(shell,/Runtime dependency failed: \$cmd/);
 assert.match(shell,/ensure_agent_prerequisites opencode/);
});


test('Adaptive Agentic AI reads health from the active Cortex runtime instead of the legacy Kali rootfs',()=>{
 const provider=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt','utf8');
 assert.match(provider,/if\(BuildConfig\.CORTEX_PREVIEW\)[\s\S]*CortexAgentRuntime\.health\(context,"opencode"\)[\s\S]*CortexAgentRuntime\.health\(context,"hermes"\)/);
 assert.doesNotMatch(provider,/CORTEX · AGENT RUNTIME|KALI · AGENT RUNTIME/);
 assert.doesNotMatch(provider,/hermesPhase|CortexAgentRuntime\.home\(context\)/);
 assert.doesNotMatch(provider,/onOpenLinux|AksaraButton\(if\(active\)/);
 assert.doesNotMatch(provider,/AksaraLinuxRuntime\.requestAgent/);
 const overlay=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt','utf8');
 assert.doesNotMatch(overlay,/onOpenLinux=|onNavigate\("launch-"\+id\)/);
 const chat=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt','utf8');
 assert.match(chat,/else if\(BuildConfig\.CORTEX_PREVIEW\)[\s\S]*workspaceNavigation\?\.linux\(slot\)/);
 assert.match(chat,/AksaraLinuxRuntime\.requestAgent\(slot\)/);
});

test('Code and Main Chat use one terminal evidence reader with separate approval policy',()=>{
 assert.match(engine,/AutonomousOpenCodeProgress\(/);
 assert.match(engine,/interactive=operation=="run",expectedSession=if\(test\)"" else session/);
 assert.match(engine,/evidence\.accept\(row,silentProgress\)/);
 assert.match(engine,/rc==0&&evidence\?\.complete\(\)==true/);
 assert.match(engine,/evidence\?\.ownsSession\(e\.session\)!=true/);
});


test('Code and Chat share owned process tracking without crossing cancellation scopes',()=>{
 const ownership=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AutonomousArtifactIndex.kt','utf8');
 assert.match(engine,/AutonomousProcessSupervisor\.track\(builder\.start\(\),id,owner="code"\)/);
 assert.match(engine,/AutonomousProcessSupervisor\.releaseWithGrace\(running,10\)/);
 assert.match(ownership,/processes\.values\.filter\{it\.owner=="chat"\}/);
 assert.match(engine,/out\.length\(\)>8L\*1024\*1024/);
});

test('Cortex installation and consent labels follow the active locale without changing evidence',()=>{
 assert.match(panel,/uiLabel\("Environment Preflight","Semakan Awal Persekitaran"\)/);
 assert.match(panel,/uiLabel\("The agent can run commands and change files in Ubuntu, and sends this task to your selected provider, which may charge for it\./);
 assert.match(panel,/onLongClickLabel=uiLabel\("Message actions","Tindakan mesej"\)/);
 assert.match(panel,/Text\(uiStatusLabel\(status\)/);
 assert.match(panel,/The folder it starts in is not a sandbox/);
 assert.match(panel,/Its own permission prompts still apply/);
});

test('Code approval viewer consumes only accepted shared evidence and keeps rejected request records private',()=>{
 assert.match(engine,/val accepted=evidence\?\.takeApproval\(\)/);
 assert.match(engine,/accepted==null\|\|evidence\?\.failedEvidence\(\)!=false/);
 assert.match(engine,/e\.approval\?\.session!=accepted\.session/);
 assert.match(engine,/evidence\?\.invalidate\(\);continue/);
 assert.match(panel,/contentDescription=settingsDescription/);
 assert.match(panel,/uiStatusLabel\(turn\.status\)/);
});
