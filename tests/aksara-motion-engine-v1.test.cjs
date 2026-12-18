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
      "LocalAksaraPrecisionProtected provides (overlay in setOf(\"library\",\"novel\",\"literary-notice\",\"quote-library\",\"terminal\"))"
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
      "AksaraText(thinkingModeLabel(id)",
      "AksaraHaptics.play(hapticView,AksaraHapticEvent.SELECTION)",
      "if(enabled && index!=active)",
      "onMode(thinkingModeIds[index])",
      "semantics{selected=active==index}",
      "hapticFeedback=false",
      "aksaraMotionClick(enabled=enabled,hapticFeedback=false){select(index)}"
    ]
  ],
  [
    "Passive dialog exit and attachment stagger",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt",
    [
      "passiveDialog=kind !in setOf(\"voice\",\"voice-audio\")",
      "animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy",
      "aksaraMotionDismiss(closing)",
      "awaitPointerEvent().changes.forEach{it.consume()}",
      "motionIndex*AksaraMotionTokens.staggerMs",
      "onPickAttachment(category);onClose()"
    ]
  ],
  [
    "Connector and clipboard navigation",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt",
    [
      "FeatureRow(\"Connector\",\"\",\"attachment-connector\"",
      "FeatureRow(\"Smart Clipboard\",\"\",\"cortex-paste\"",
      "onNavigate(\"connectors\")",
      "aksaraMotionEntrance(kind,enabled=!state.busy)",
      "onNavigate(\"smart-clipboard\")"
    ]
  ],
  [
    "Settings page and notice",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt",
    [
      "aksaraMotionEntrance(listOf(expanded,privacyPage,advancedPage,customizePage,memoryPage),enabled=!state.busy)",
      "aksaraBouncyClick(onClick=toggle)",
      "aksaraMotionEntrance(notice,enabled=!state.busy)"
    ]
  ],
  [
    "Adaptive provider status",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt",
    [
      "aksaraMotionColor(aiModelStatusInk(normalized))",
      "aksaraBouncyClick{onExpandedChange",
      "AdaptiveProviderGlyph("
    ]
  ],
  [
    "Active-only header motion and send",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt",
    [
      "iconPhase(motionVisible && active, 800)",
      "status in setOf(VoiceLinkState.LIVE,VoiceLinkState.CONNECTING)",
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
      "state.phase==\"listening\" && state.mic && (!state.pushToTalk || state.talkHeld) && state.capturingAudio",
      "state.phase==\"speaking\" && state.speaker && state.volume>0f && state.playbackWriting",
      "state.phase==\"paused\" -> SaraMotionState.INTERRUPTED",
      "val audioMotion=aksaraMotionAllowed()&&!preview",
      "if(audioMotion)tween(95) else snap()",
      "motionEnabled=audioMotion,audioLevel=measuredLevel",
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
    "Search and History",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSearchHub.kt",
    [
      "aksaraBouncyClick(enabled = canManage)",
      "onRestoreSession(session.startId)"
    ]
  ],
  [
    "Cortex engine selector and runtime navigation",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt",
    [
      "onAutomatic=vm::selectAutomaticEngineering,onSelect=vm::selectSlot,",
      "val selected=!automatic&&slot==selectedSlot",
      'CortexSelectorItem("Aksara Askesis",false',
      "aksaraBouncyClick{expanded=false;onAutomatic()}",
      "aksaraBouncyClick(onClick={expanded=false;onSelect(slot)})",
      "AksaraSettingsRow(\"System Monitor\",\"system-monitor\",{dialog=\"Settings:Runtime\"}"
    ]
  ],
  [
    "OpenCode and Hermes factual progress",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt",
    [
      "aksaraMotionChange(s.liveOperation)",
      "aksaraMotionEntrance(s.status)",
      "aksaraMotionProgress(progress?:0f)",
      "360f*easedProgress",
      "completed.toFloat()/stages.size"
    ]
  ]
];
for(const [name,file,needles] of checks) test(name,()=>{
  const source=fs.readFileSync(path.join(__dirname,"..",file),"utf8");
  for(const needle of needles)assert.ok(source.includes(needle),`${file}: missing ${needle}`);
});

test("Voice motion uses actual capture, playback and interruption owners",()=>{
  const source=fs.readFileSync(path.join(__dirname,"..","android-native/engine/voice/src/main/java/my/aksara/engine/voice/LiveVoiceClient.kt"),"utf8");
  for(const needle of ["input.read(frame, 0, frameBytes, AudioRecord.READ_BLOCKING)","VoiceAudioPolicy.rms(frame,n)","socket?.send(packet)==true","val capturing=sent && VoiceAudioPolicy.captureAllowed","playback.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_BLOCKING)","VoiceAudioPolicy.rms(bytes,count)","capturingAudio=enabled&&it.capturingAudio","playbackWriting=enabled&&it.playbackWriting","micLevel=0f,capturingAudio=false","playbackWriting=false,playbackLevel=0f"]) assert.ok(source.includes(needle),needle);
  const mascot=fs.readFileSync(path.join(__dirname,"..","android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/SaraMascot.kt"),"utf8");
  assert.match(mascot,/audioLevel\.coerceIn\(0f, 1f\)/);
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
 assert.match(code,/indexedContextFingerprint = null\s*engine\.rebuildIndex\(semanticCorpus, memoryEnabled = true, factStamps = factStamps\)\s*indexedContextFingerprint = fingerprint/);
 assert.match(code,/val priorFingerprint = indexedContextFingerprint[\s\S]*?val baseMatches = engine != null && priorFingerprint != null[\s\S]*?ChatContextFingerprint\.compute\(indexedCorpus\)[\s\S]*?indexedContextFingerprint == priorFingerprint[\s\S]*?indexedContextFingerprint = null[\s\S]*?if \(indexed && baseMatches\)[\s\S]*?ChatContextFingerprint\.compute\(/);
});

test("performance work preserves canonical fingerprint and avoids idle ambient polling",()=>{
 const base="android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/";
 const source=p=>fs.readFileSync(path.join(__dirname,"..",base+p),"utf8");
 const vm=source("ChatViewModel.kt"),screen=source("AksaraScreen.kt"),fp=source("ChatContextFingerprint.kt");
 const coordinator=source("ChatDerivedContextCoordinator.kt");
 const ready=coordinator.slice(coordinator.indexOf("suspend fun retrieveReady("),coordinator.indexOf("suspend fun retrieve("));
 assert.match(ready,/!derivedIndexMutex\.tryLock\(\)/);
 assert.match(ready,/withTimeoutOrNull\(budgetMs\)[\s\S]*?withContext\(Dispatchers.Default\)[\s\S]*?ChatContextFingerprint\.compute\(semanticCorpus\)\s*\{\s*ensureActive\(\)\s*\}[\s\S]*?indexedContextFingerprint!=fingerprint[\s\S]*?engine\.retrieve\(/);
 assert.match(vm,/foregroundRecallStarted/);
 assert.match(vm,/withTimeoutOrNull\(remaining\)\{NativeSemanticRetrieval\.rank/);
 assert.match(fp,/messages.forEach \{ row ->\s*checkActive\(\)/);
 assert.match(screen,/if\(!ambientEligible\)\{snapshotFlow \{ ambientEligible \}.first \{ it \};continue\}/);
 assert.doesNotMatch(screen,/if\(!ambientEligible\)\{kotlinx.coroutines.delay\(1000L\)/);
});
