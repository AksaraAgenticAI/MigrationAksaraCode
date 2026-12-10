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
      "pressMs=95",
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
    "App resource budget and literary protection",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt",
    [
      "NativeResourceGovernor.allowExtraWork(context)",
      "Lifecycle.State.RESUMED",
      "LocalAksaraMotionBudget provides motionBudget",
      "LocalAksaraMotionLocked provides (overlay in setOf(\"library\",\"novel\",\"literary-notice\"))"
    ]
  ],
  [
    "Main Chat stable message identity and error feedback",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt",
    [
      "remember(message.id)",
      "seenMotionMessages.add(message.id)",
      "aksaraMotionEntrance(message.id,enabled=animateMessage)",
      "aksaraMotionEntrance(state.error,enabled=!state.busy)",
      "ReactiveSendButton(enabled=canSubmit)"
    ]
  ],
  [
    "Thinking discrete choices with Hermes logo and no slider",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt",
    [
      "thinkingModeIds.forEachIndexed",
      "AksaraIcon(thinkingModeIcon(id),Modifier.size(32.dp),tint)",
      "semantics{selected=active==index}",
      "hapticFeedback=false",
      "CircleShape"
    ]
  ],
  [
    "Passive dialog exit and attachment stagger",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt",
    [
      "passiveDialog=kind in setOf(\"thinking\",\"attachments\",\"plugins\",\"connection\")",
      "animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy",
      "aksaraMotionDismiss(closing)",
      "awaitPointerEvent().changes.forEach{it.consume()}",
      "motionIndex*AksaraMotionTokens.staggerMs",
      "onPickAttachment(category);onClose()"
    ]
  ],
  [
    "Empty Plugins and navigation",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt",
    [
      "FeatureRow(\"Plugins\",\"\",\"plugin\"",
      "onNavigate(\"plugins\")",
      "aksaraMotionEntrance(kind,enabled=!state.busy)",
      "Spacer(Modifier.height(112.dp)"
    ]
  ],
  [
    "Settings page and notice",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt",
    [
      "aksaraMotionEntrance(Triple(expanded,privacyPage,advancedPage),enabled=!state.busy)",
      "aksaraBouncyClick(onClick=toggle)",
      "aksaraMotionEntrance(notice,enabled=!state.busy)"
    ]
  ],
  [
    "Adaptive provider status",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt",
    [
      "aksaraMotionColor(ProviderStatusPalette.color(normalized))",
      "aksaraBouncyClick{onExpandedChange",
      "active&&aksaraMotionAllowed()"
    ]
  ],
  [
    "Active-only header motion and send",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt",
    [
      "iconPhase(motionVisible && active, 800)",
      "status in setOf(VoiceLinkState.LIVE,VoiceLinkState.CONNECTING)",
      "aksaraBouncyClick(enabled=enabled, onClick=onClick)"
    ]
  ],
  [
    "Voice real microphone level",
    "android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt",
    [
      "state.micLevel.toFloat().coerceIn(0f,1f)",
      "state.phase==\"listening\"",
      "aksaraMotionChange(state.phase)",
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
    "Cortex tabs and runtime",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt",
    [
      "aksaraMotionColor(if(selected) pale else muted)",
      "aksaraMotionChange(selectedSlot)",
      "aksaraBouncyClick(onClick=onMonitor)",
      "role=Role.Tab"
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
