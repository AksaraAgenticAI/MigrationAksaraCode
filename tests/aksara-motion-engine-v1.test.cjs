"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
// Source contracts only. The Android device acceptance suite must verify actual motion and frame timing.
const checks=[
  [
    "Shared press and haptics",
    "android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt",
    [
      "pressMs=90",
      "pressScale=.96f",
      "collectIsPressedAsState",
      "AksaraHaptics.play",
      "view.performHapticFeedback(effect)",
      "Settings.System.HAPTIC_FEEDBACK_ENABLED",
      "vibrator.areAllPrimitivesSupported",
      "vibrator.areEnvelopeEffectsSupported()",
      "VibrationAttributes.USAGE_TOUCH",
      "playAdvanced(view,event)||view.performHapticFeedback(effect)",
      "view.isHapticFeedbackEnabled",
      "onClick()"
    ]
  ],
  [
    "Reduced motion and resource budget",
    "android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt",
    [
      "ValueAnimator.areAnimatorsEnabled()",
      "LocalAksaraMotionBudget.current",
      "!LocalAksaraMotionLocked.current",
      "!motion -> snap()"
    ]
  ],
  [
    "App resource budget and literary typography protection",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt",
    [
      "NativeResourceGovernor.observeExtraWork(context)",
      "Lifecycle.State.RESUMED",
      "LocalAksaraMotionBudget provides motionBudget",
      "LocalAksaraMotionBudget provides (destinationReady && motionBudget)",
      "LocalAksaraPrecisionProtected provides (overlay in setOf(\"library\",\"novel\",\"quote-library\"))"
    ]
  ],
  [
    "Main Chat stable message identity and error feedback",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt",
    [
      "remember(message.id)",
      "seenMotionMessages.add(message.id)",
      "aksaraMotionEntrance(message.id,enabled=animateMessage)",
      "LocalWorkspaceChatState provides workspaceChatState",
      "LocalWorkspaceDismiss provides {attachmentError=null;vm.dismissError()}",
      "ReactiveSendButton(enabled=canSubmit,controlSize=40.dp)"
    ]
  ],
  [
    "Thinking discrete text choices, selection and deliberate haptic",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt",
    [
      "thinkingModeIds.forEachIndexed",
      "AksaraSettingsLine(thinkingModeLabel(id)",
      "AksaraHaptics.play(hapticView,AksaraHapticEvent.SELECTION)",
      "if(enabled && index!=active)",
      "onMode(thinkingModeIds[index])",
      "semantics{selected=active==index}",
      "hapticFeedback=false",
      "aksaraMotionClick(enabled=enabled,hapticFeedback=false){select(index)}"
    ]
  ],
  [
    "Passive dialog exit",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt",
    [
      "passiveDialog=kind !in setOf(\"voice\",\"voice-audio\")",
      "animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy",
      "aksaraMotionDismiss(closing)",
      "awaitPointerEvent().changes.forEach{it.consume()}"
    ]
  ],
  [
    "Connector and clipboard navigation",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt",
    [
      "onNavigate={open(it)}",
      "onSmartClipboard={open(\"smart-clipboard\")}"
    ]
  ],
  [
    "Settings page and notice",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt",
    [
      "aksaraMotionEntrance(listOf(expanded,privacyPage,customizePage,memoryPage),enabled=!state.busy)",
      "aksaraMotionEntrance(notice,enabled=!state.busy)",
      "AksaraSettingsRow(\"System Monitor\",\"system-monitor\",{expanded=\"System Monitor\"}"
    ]
  ],
  [
    "Adaptive provider status",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt",
    [
      "aksaraMotionColor(aiModelStatusInk(normalized))",
      "aksaraBouncyClick(onClick=onClick)",
      "AdaptiveProviderGlyph("
    ]
  ],
  [
    "Active-only header motion and send",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt",
    [
      "aksaraMotionClick(enabled=enabled,hapticFeedback=false,onClick=onClick)",
      "if (!enabled || !allowMotion) return rememberUpdatedState(0f)"
    ]
  ],
  [
    "Voice real microphone level",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt",
    [
      "state.micLevel.coerceIn(0f,1f)",
      "(state.playbackLevel * state.volume).coerceIn(0f,1f)",
      "val audioMotion=aksaraEffectsAllowed()&&!preview",
      "if(audioMotion)tween(95) else snap()",
      "aksaraModalEntrance()"
    ]
  ],
  [
    "Today cards",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/today/TodayScreen.kt",
    [
      "modifier.aksaraBouncyClick(onClick=onClick)"
    ]
  ],
  [
    "Dashboard and History",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/dashboard/DashboardPanel.kt",
    [
      "aksaraBouncyClick(onClick=onClick)",
      "aksaraMotionCombinedClick(enabled=enabled",
      "onRestore(session.startId)"
    ]
  ],
  [
    "Cortex unified Terminal and runtime navigation",
    "Cortex workspace",
    [
      "if(taskInFront&&taskSlot!=null)CortexNativeAgentPanel(taskSlot,vm",
      "else if(project==null&&mainSelected&&vm.composer.routeComposer(value)){setInput(\"\")}",
      "navigation?.fromDirectory(WorkspaceDestination.CODE,\"settings\")"
    ]
  ],
  [
    "OpenCode factual progress",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt",
    [
      "aksaraMotionChange(live)",
      "aksaraMotionEntrance(s.status)",
    ]
  ]
];
for(const [name,file,needles] of checks) test(name,()=>{
  const source=file==="Cortex workspace"?require("./lib/ui-source.cjs").cortexWorkspace():fs.readFileSync(path.join(__dirname,"..",file),"utf8");
  for(const needle of needles)assert.ok(source.includes(needle),`${file}: missing ${needle}`);
});

test("Voice motion uses actual capture, playback and interruption owners",()=>{
  const source=fs.readFileSync(path.join(__dirname,"..","android-native/engine/voice/src/main/java/my/aksara/engine/voice/LiveVoiceClient.kt"),"utf8");
  for(const needle of ["input.read(frame, 0, frameBytes, AudioRecord.READ_BLOCKING)","VoiceAudioPolicy.rms(frame,n)","socket?.sendPcm(frame,0,n-n%2)","val capturing=sent && VoiceAudioPolicy.captureAllowed","playback.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_BLOCKING)","VoiceAudioPolicy.rms(bytes,count)","capturingAudio=enabled&&it.capturingAudio","playbackWriting=enabled&&it.playbackWriting","micLevel=0f,capturingAudio=false","playbackWriting=false,playbackLevel=0f"]) assert.ok(source.includes(needle),needle);
});

test("Thinking selection does not resurrect retired icon or slider",()=>{
  const source=fs.readFileSync(path.join(__dirname,"..","android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt"),"utf8");
  assert.doesNotMatch(source,/thinkingModeIcon\(|\bSlider\s*\(/);
});
test("Provider status motion uses factual state and shared motion gate",()=>{
  const dir=path.join(__dirname,"..","android-native/app/src/main/java/my/aksara/nativeapp/feature/chat");
  const glyph=fs.readFileSync(path.join(dir,"AdaptiveProviderGlyph.kt"),"utf8");
  const controls=fs.readFileSync(path.join(dir,"ReactiveControls.kt"),"utf8");
  assert.ok(glyph.includes('iconPhase(refreshing, 600)'));
  assert.ok(glyph.includes('iconPhase(status.equals("online",true) && !refreshing, 1800)'));
  assert.ok(controls.includes('if (!enabled || !allowMotion) return rememberUpdatedState(0f)'));
});

test("derived context identity cannot survive a cleared, failed or incomplete index",()=>{
 const code=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatDerivedContextCoordinator.kt"),"utf8");
 const clear=code.slice(code.indexOf("suspend fun clearDerivedContext()"),code.indexOf("suspend fun ensureUnifiedContextEngine()"));
 assert.match(clear,/derivedIndexMutex\.withLock\s*\{[\s\S]*?indexedContextFingerprint = null[\s\S]*?semanticVectorIndex\.clear\(\)/);
 assert.match(code,/indexedContextFingerprint=null\s*val progress=engine\.prepareArchiveDreaming\(archive,stamps,fingerprint\)\{[^{}]*\}\s*if\(!isCurrent\(\)\)return@withLock null\s*if\(progress\.remaining>0\)return@withLock progress\s*indexedContextFingerprint=fingerprint/);
 assert.match(code,/val priorFingerprint = indexedContextFingerprint[\s\S]*?val baseMatches = engine != null && priorFingerprint != null[\s\S]*?ChatContextFingerprint\.compute\(indexedCorpus\)[\s\S]*?indexedContextFingerprint == priorFingerprint[\s\S]*?indexedContextFingerprint = null[\s\S]*?if \(indexed && baseMatches\)[\s\S]*?ChatContextFingerprint\.compute\(/);
});

test("performance work preserves canonical fingerprint and avoids idle ambient polling",()=>{
 const base="android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/";
 const source=p=>fs.readFileSync(path.join(__dirname,"..",base+p),"utf8");
 const vm=source("ChatViewModel.kt"),screen=source("AksaraScreen.kt"),fp=source("ChatContextFingerprint.kt");
 const coordinator=source("ChatDerivedContextCoordinator.kt");
 const ready=coordinator.slice(coordinator.indexOf("suspend fun retrieveReady("),coordinator.indexOf("suspend fun indexCompletedTurn("));
 assert.match(ready,/!derivedIndexMutex\.tryLock\(\)/);
 assert.match(source("NativeEmbeddingWork.kt"),/withTimeoutOrNull\(budgetMs\)\{work\.await\(\)\}/);
 assert.match(source("NativeEmbeddingWork.kt"),/lease.withLock \{ close\(\) \}/);
 assert.match(coordinator,/private val retirement=NativeEmbeddingRetirement\(derivedIndexMutex,cleanupScope\)/);
 assert.match(ready,/awaitOptionalLocalWork\(scope,budgetMs\)[\s\S]*?withContext\(Dispatchers.Default\)[\s\S]*?ChatContextFingerprint\.compute\(semanticCorpus\)\s*\{\s*ensureActive\(\)\s*\}[\s\S]*?indexedContextFingerprint!=fingerprint[\s\S]*?engine\.retrieve\(/);
 const document=coordinator.slice(coordinator.indexOf("suspend fun retrieveDocument("),coordinator.indexOf("private suspend fun <T> optionalEngineWork("));
 assert.match(document,/awaitOwnedLocalWork\(scope\)[\s\S]*?retirement.awaitIdle\(\)[\s\S]*?derivedIndexMutex.withLock[\s\S]*?engine\?\.retrieveDocument/);
 assert.doesNotMatch(document,/withTimeout|optionalEngineWork\(|tryLock\(|budgetMs/);
 const recall=source("ChatContextRecall.kt");
 assert.match(vm,/foregroundRecallMs/);
 // Local retrieval and the optional cloud ranking share one time budget.
 assert.match(recall,/budgetMs = remaining\(startedAtMs\)/);
 assert.match(recall,/val budget = remaining\(startedAtMs\)\.coerceAtMost\(1200L\)[\s\S]*?withTimeoutOrNull\(budget\) \{ NativeSemanticRetrieval\.rank/);
 assert.match(fp,/messages.forEach \{ row ->\s*checkActive\(\)/);
 assert.match(screen,/if\(!ambientEligible\)\{snapshotFlow \{ ambientEligible \}.first \{ it \};continue\}/);
 assert.doesNotMatch(screen,/if\(!ambientEligible\)\{kotlinx.coroutines.delay\(1000L\)/);
});

{
const assets=path.join(__dirname,"../android-native/app/src/main/assets/bisik");
const frames=JSON.parse(fs.readFileSync(path.join(assets,"clips.json"),"utf8"));
test("every Bisik clip has its state, its entrance, the shared canvas and its length at 32 fps",()=>{
 const routes=JSON.parse(fs.readFileSync(path.join(assets,"states.json"),"utf8"));
 assert.equal(Object.keys(routes).length,31);
 const reactions=["Ambient","Greeting","Completed","Error","Cancelled","Remembering"];
 for(const name of Object.values(routes)) assert.ok(name==="Working"||name in frames,name);
 // What goes round has an entrance, so a tool is brought once and not in every round.
 for(const name of Object.values(routes)) if(name!=="Working"&&name!=="Idle"&&!reactions.includes(name)) assert.ok(name+"In" in frames,name);
 for(const name of ["Open","Typing","Close","IdleStretch","IdlePlay","IdleNuzzle","IdleStartle","IdlePeek","IdleWave","Splash"]) assert.ok(name in frames,name);
 assert.deepEqual(fs.readdirSync(assets).filter(f=>f.endsWith(".webp")).sort(),Object.keys(frames).map(n=>n+".webp").sort());
 for(const [name,count] of Object.entries(frames)){
  const b=fs.readFileSync(path.join(assets,name+".webp"));
  assert.equal(b.toString("ascii",0,4),"RIFF",name);
  assert.equal(b.toString("ascii",8,12),"WEBP",name);
  let duration=0,actual=0,canvas=false;
  for(let offset=12;offset+8<=b.length;){
   const tag=b.toString("ascii",offset,offset+4),size=b.readUInt32LE(offset+4),p=offset+8;
   assert.ok(p+size<=b.length,name);
   if(tag==="VP8X"){
    assert.equal(b.readUIntLE(p+4,3)+1,256,name);
    assert.equal(b.readUIntLE(p+7,3)+1,256,name);
    canvas=true;
   }
   if(tag==="ANMF"){
    const ms=b.readUIntLE(p+12,3);
    duration+=ms; actual++;
   }
   offset=p+size+(size&1);
  }
  assert.ok(canvas,name);
  // WebP may coalesce identical neighbouring frames, but not shorten the clip.
  assert.ok(actual>=count*.9,name+" animation sample count "+actual);
  assert.equal(duration,count*31.25,name);
 }
});
}
