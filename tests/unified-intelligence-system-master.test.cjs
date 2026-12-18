const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const workflow = fs.readFileSync('.github/workflows/android-source-check.yml', 'utf8');
const emulator = fs.readFileSync('forge/visual-ci.sh', 'utf8');
const ledger = fs.readFileSync('docs/android-rebuild/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md', 'utf8');

test('the consolidated Master branch opts into the full Forge and offline instrumentation gates', () => {
  assert.match(workflow, /github\.head_ref == 'forge\/unified-intelligence-system-master'/);
  for (const report of ['audit', 'graph', 'history', 'observatory', 'model-check']) {
    assert.match(workflow, new RegExp(`node forge/forge\\.cjs ${report}`));
  }
  assert.match(emulator, /for suite in VisualHostLifecycleTest NativeSessionPersistenceTest UnifiedNotificationEngineTest SaraMascotVisualTest/);
  assert.match(emulator, /WorkspaceTouchRegressionTest SaraScheduleIntentTest/);
  assert.match(emulator, /settings put global animator_duration_scale 1/);
  assert.match(emulator, /screenrecord --time-limit 180 --bit-rate 4000000/);
  assert.match(emulator, /sara-motion-5\.png/);
  assert.match(emulator, /sara-completion-light\.png/);
  assert.match(emulator, /sara-return-dark\.png/);
  assert.match(emulator, /sara-light\.png/);
  assert.match(emulator, /sara-dark\.png/);
});

test('the Master evidence ledger contains each of the 35 locked domains exactly once', () => {
  const rows = [...ledger.matchAll(/^\|\s*(\d{1,2})\s*\|\s*([^|]+)\|\s*([^|]+)\|/gm)]
    .map(([, number, domain, classification]) => [Number(number), domain.trim(), classification.trim()])
    .filter(([number]) => number >= 1 && number <= 35);
  assert.deepEqual(rows.map(([number]) => number), Array.from({ length: 35 }, (_, index) => index + 1));
  assert.equal(new Set(rows.map(([, domain]) => domain)).size, 35);
  const classifications = new Set(['Implemented and verified', 'Implemented but partially verified', 'Confirmed implementation gap', 'Environment-blocked', 'Explicitly owner-deferred', 'Not applicable']);
  assert.equal(rows.filter(([, , classification]) => classifications.has(classification)).length, 35);
});

test('Sara normalizes intent through shared execution, memory and connector owners', () => {
  const chat = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt', 'utf8');
  assert.match(chat, /val routeQuestion = SaraPersonalAssistant\.request\(question\)/);
  assert.match(chat, /AutonomousCore\.isRequest\(routeQuestion\)/);
  assert.match(chat, /AutonomousTaskQueue\.isControl\(routeQuestion\)/);
  assert.match(chat, /McpChatTools\.explicitRequest\(routeQuestion\)/);
  assert.match(chat, /memoryQuestion=if\(localOnly\)LocalChatRoute\.question\(routeQuestion\) else routeQuestion/);
  assert.match(chat, /NativeRuntimePlanner\.autonomousObservation\(routeQuestion\)/);
  const screen = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt', 'utf8');
  assert.match(screen, /fun submit\(text:String\):Boolean = currentSend\(text\)/);
  assert.doesNotMatch(screen, /SaraAssistantToggle|saraMode|Ask Sara anything/);
  assert.match(screen, /uiLabel\("Ask Aksara Anything\.\.\.","Tanya Aksara Apa Sahaja\.\.\."\)/);
  assert.match(screen, /vm\.send\(q,[\s\S]*pluginContext=guide/);
});

test('combined QA skips only emulator execution and uploads one verified isolated APK', () => {
  const compile = workflow.slice(workflow.indexOf('name: Compile Android app and run JVM unit tests'), workflow.indexOf('name: Verify retired Voice renderer'));
  assert.match(compile, /AKSARA_COMBINED_QA.*FORGE_IR_ENABLED/);
  assert.match(compile, /assembleDebugAndroidTest/);
  assert.doesNotMatch(compile, /aksaraPreviewSuffix/);
  assert.match(compile, /:app:testDebugUnitTest/);
  assert.match(compile, /:app:assembleDebug/);
  const setupVisual = workflow.indexOf('name: Prepare disposable Forge API 35 x86_64 emulator');
  const visual = workflow.indexOf('name: Run isolated Forge visual and device verification');
  const visualUpload = workflow.indexOf('name: Upload Forge visual evidence and failure diagnostics');
  assert.ok(setupVisual >= 0 && setupVisual < visual && visual < visualUpload);
  const scopedGuard = "if: env.AKSARA_COMBINED_QA != 'true' && (steps.forge-ir.outputs.enabled == 'true' || github.head_ref == 'sara')";
  assert.ok(workflow.slice(setupVisual, visual).includes(scopedGuard));
  assert.ok(workflow.slice(visual, visualUpload).includes(scopedGuard));
  assert.match(workflow, /Android emulator execution excluded for this draft/);
  const packageQa = workflow.indexOf('name: Assemble isolated combined QA APK after existing gates');
  const upload = workflow.indexOf('name: Upload single combined Aksara QA APK');
  assert.ok(visual >= 0 && visual < packageQa && packageQa < upload);
  const packaging = workflow.slice(packageQa, upload);
  assert.match(packaging, /aksaraPreviewSuffix/);
  assert.match(packaging, /verify_local_generative_apk\.py/);
  assert.match(packaging, /test "\$application_id" = "my\.aksara\.nativeapp\$suffix"/);
  assert.match(workflow.slice(upload), /aksara-combined-qa\/Aksara-Combined-QA\.apk/);
});

test('ordinary opening chat keeps opted-in Dreaming context without a greeting filter', () => {
  const runtime = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt','utf8');
  const payload = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatInferencePayloadBuilder.kt','utf8');
  assert.doesNotMatch(runtime, /standaloneGreeting/);
  assert.match(runtime, /val isolatedContext = publicOnly \|\| functionExpression!=null/);
  assert.match(payload, /memoryEnabled = savedContext\.memoryEnabled && !isolatedContext/);
  assert.match(payload, /ordinaryQuestionOnly=personalRoute==null&&!adaptiveContextAllowed/);
});

test('Whisper microphone keeps capture until confirm or an actual recorder stop', () => {
  const voice='android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/';
  const input=fs.readFileSync(voice+'AksaraSpeechInput.kt','utf8');
  const recorder=fs.readFileSync(voice+'VoiceNoteRecorder.kt','utf8');
  const start=input.slice(input.indexOf('private fun startOffline'),input.indexOf('private fun finishOffline'));
  const finish=input.slice(input.indexOf('private fun finishOffline'),input.indexOf('private fun best'));
  assert.match(start,/VoiceNoteRecorder\(context\)/);
  assert.match(start,/phase=="idle"\)\{finishOffline\(app\)/);
  assert.doesNotMatch(start,/elapsedMs|armTimeout|DurationMs/);
  assert.doesNotMatch(recorder,/setMaxDuration|setMaxFileSize/);
  assert.doesNotMatch(finish,/armTimeout|withTimeout/);
  assert.match(finish,/OfflineSpeechModels\.transcribe\(app,file,offlineLanguage,fallbackModel=true\)/);
  assert.match(finish,/sessionSegments\.preview\(text\)/);
  assert.match(input,/offlineJob\?\.cancel\(\)/);
});
