const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const workflow = fs.readFileSync('.github/workflows/android-source-check.yml', 'utf8');
const emulator = fs.readFileSync('forge/visual-ci.sh', 'utf8');
const ledger = fs.readFileSync('docs/android-rebuild/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md', 'utf8');

test('the full Forge audit and offline instrumentation gates stay available', () => {
  for (const report of ['audit', 'graph', 'history', 'observatory', 'model-check']) {
    assert.match(workflow, new RegExp(`node forge/forge\\.cjs ${report}`));
  }
  const suites = emulator.match(/suites=\(([^)]+)\)/)[1].split(/\s+/);
  for (const suite of ['VisualHostLifecycleTest', 'NativeSessionPersistenceTest', 'UnifiedNotificationEngineTest', 'WorkspaceTouchRegressionTest',
    'PortalLayoutTest', 'ChatJourneyTest', 'feature.chat.AdaptiveProvidersUiTest', 'CameraPermissionJourneyTest',
    'CortexComposerPositionTest', 'VisualEffectsTest', 'DashboardAppsOpenTest', 'MusicNotificationTest']) {
    assert.ok(suites.includes(suite), suite);
    assert.ok(fs.existsSync(`android-native/app/src/androidTest/java/my/aksara/nativeapp/${suite.replace(/\./g, '/')}.kt`), suite);
  }
  // Each suite runs and counts as evidence from one list.
  assert.match(emulator, /for suite in "\$\{suites\[@\]\}"/);
  assert.match(emulator, /for name in sys\.argv\[3:\]/);
  assert.match(emulator, /validate_upgrade\.py "\$upgrade\/n\.apk"/);
  assert.match(emulator, /suite_failed==0 && upgrade_failed==0/);
  assert.match(emulator, /settings put global animator_duration_scale 1/);
  assert.match(emulator, /screenrecord --time-limit 180 --bit-rate 4000000/);
  assert.match(emulator,/workspace-ui-motion\.mp4/);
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

test('Chat preserves intent through shared execution, memory and connector owners', () => {
  const chat = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt', 'utf8');
  assert.match(chat, /val question=rawQuestion\n/);
  assert.match(chat, /AutonomousCore\.isRequest\(question\)/);
  assert.match(chat, /AutonomousTaskQueue\.isControl\(question\)/);
  // Connectors are selected only by the provider's typed proposal; no wording-based MCP routing.
  assert.doesNotMatch(chat, /McpChatTools\.explicitRequest|McpChatTools\.registeredIntent|McpChatTools\.nativeComposition/);
  const actions = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatTypedActions.kt', 'utf8');
  assert.match(actions, /"connector\.use" ->/);
  assert.match(chat, /memoryQuestion=if\(turn\.localOnly\)LocalChatRoute\.question\(question\) else question/);
  // Natural requests reach the selected model; typed proposals execute through one validated handler.
  assert.doesNotMatch(chat, /autonomousObservation|LiveExecutionIntent|naturalCommand\(/);
  assert.match(chat, /actionHandler=\{typedActions\.run\(turn,offer,it\)\}/);
  const screen = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt', 'utf8');
  assert.match(screen, /fun submit\(text:String\):Boolean = currentSend\(text\)/);
  assert.doesNotMatch(screen, /SaraAssistantToggle|saraMode|Ask Sara anything/);
  assert.match(screen, /uiLabel\("Ask Aksara Anything\.\.\.","Tanya Aksara Apa Sahaja\.\.\."\)/);
  assert.doesNotMatch(screen, /pluginContext=guide/);
});

test('Forge evidence builds run on the x86_64 emulator without changing the distributed ABI', () => {
  const compile = workflow.slice(workflow.indexOf('name: Compile the Cortex application and run JVM unit tests'), workflow.indexOf('name: Verify retired Voice renderer'));
  assert.match(compile, /assembleDebugAndroidTest/);
  assert.match(compile, /:app:testDebugUnitTest/);
  assert.match(compile, /:app:assembleDebug/);
  const emulatorBuild = compile.slice(compile.indexOf('"$EMULATOR" == true'), compile.indexOf(' fi\n'));
  assert.match(emulatorBuild, /:app:assembleDebugAndroidTest/);
  assert.match(emulatorBuild, /-PaksaraEmulatorAbi=true/);
  // The distributed package is built and checked before, and without, the emulator ABI.
  const distributed = workflow.indexOf('name: Package the unsigned release application');
  const upgrade = workflow.indexOf('name: Package release builds N and N+1 for the upgrade check');
  assert.ok(distributed > 0 && distributed < upgrade);
  assert.doesNotMatch(workflow.slice(distributed, workflow.indexOf('name: Test release signing')), /aksaraEmulatorAbi/);
  assert.equal(workflow.split('aksaraEmulatorAbi').length, 4);
  // Both jobs that start an emulator prepare it, run it and keep its evidence, in that order.
  const job = name => workflow.slice(workflow.indexOf(`\n  ${name}:\n`)).split(/\n  (?=[\w-]+:\n)/)[1];
  const [device, release] = [job('android-device'), job('android-release')];
  for (const [text, upload] of [[device, 'name: Upload Forge visual evidence and failure diagnostics'], [release, 'name: Upload the upgrade evidence']]) {
    const setupVisual = text.indexOf('name: Prepare disposable Forge API 35 x86_64 emulator');
    const visual = text.indexOf('name: Run isolated Forge visual and device verification');
    assert.ok(setupVisual >= 0 && setupVisual < visual && visual < text.indexOf(upload), upload);
    if (text === release) for (const step of [text.slice(setupVisual, visual), text.slice(visual, text.indexOf(upload))])
      assert.match(step, /if: env\.UPGRADE == 'true'/);
  }
  assert.match(device, /if: \$\{\{ [^\n]*needs\.scope\.outputs\.emulator != 'false'/);
  assert.match(device, /part: \[capture, suites-1, suites-2, suites-3\]/);
  // A scope that could not be decided runs the check.
  assert.match(workflow, /EMULATOR: \$\{\{ needs\.scope\.outputs\.emulator != 'false'/);
  assert.match(workflow, /UPGRADE: \$\{\{ github\.event_name == 'pull_request' && needs\.scope\.outputs\.upgrade != 'false' \}\}/);
});

test('ordinary opening chat keeps opted-in Dreaming context without a greeting filter', () => {
  const runtime = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt','utf8');
  const payload = fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatInferencePayloadBuilder.kt','utf8');
  assert.doesNotMatch(runtime, /standaloneGreeting/);
  assert.match(runtime, /val isolated=turn\.publicOnly\|\|route\.functionExpression!=null/);
  assert.match(payload, /memoryEnabled = savedContext\.memoryEnabled && !isolatedContext/);
  assert.match(payload, /ordinaryQuestionOnly=personalRoute==null&&!adaptiveContextAllowed/);
});

test('Sherpa microphone keeps capturing across decoder endpoints and drains Stop', () => {
  const voice='android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/';
  const capture=fs.readFileSync(voice+'BundledSpeech.kt','utf8');
  const input=fs.readFileSync(voice+'AksaraSpeechInput.kt','utf8');
  assert.ok(capture.includes('while (!finishRequested.get())'));
  assert.ok(capture.includes('decoder.resetUtterance()'));
  assert.ok(capture.includes('if (autoTurn && text.isNotBlank()) return text.toString()'));
  assert.ok(capture.includes('decoder.finish()'));
  assert.ok(capture.includes('appendSpeech(text, segmenter.finish())'));
  assert.ok(input.includes('sherpaJob?.cancel()'));
  assert.ok(input.includes('if(generation==token&&!stopping)'));
  assert.ok(!capture.slice(capture.indexOf('internal class SherpaMicCapture')).includes('VoiceNoteRecorder'));
});
