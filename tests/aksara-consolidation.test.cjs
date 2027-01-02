'use strict';
// Regression contracts for the post-#259 consolidation (voice, Cortex, chat, media).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const read = (p) => fs.readFileSync(path.join(root, p), 'utf8');
const {validate} = require('../gateway/netlify/functions/aksara-native-chat.js');
const request = (question) => ({nativeProtocol: 1, question, nativePlan: {purpose: 'chat', task: 'general', effort: 'medium', providers: ['gemini']}});
const app = 'android-native/app/src/main/java/my/aksara/nativeapp/';
const voice = 'android-native/engine/voice/src/main/java/my/aksara/engine/voice/';

test('Main Chat mic: capture opens and reports ready before the bundled model loads', () => {
  const s = read(app + 'feature/voice/BundledSpeech.kt');
  const listen = s.slice(s.indexOf('suspend fun listen('), s.indexOf('private suspend fun transcribe('));
  // A fresh capture is started here; a capture handed over by the Android engine is already live.
  const start = listen.indexOf('fresh.start(');
  const ready = listen.indexOf('ready()');
  const decode = listen.indexOf('BundledSpeech.decode(');
  assert.ok(start > 0 && ready > start && decode > ready, 'mic must be live and ready before model preparation');
  assert.match(listen, /shared\?\.takeIf \{ it\.isRunning \|\| it === recorded \}\?\.also \{ it\.rebind\(onLevel\)/, 'a handed-over capture keeps its microphone and buffer');
  assert.match(s, /var cursor = maxOf\(capture\.ring\.oldest\(\), from \?: 0L\) and 1L\.inv\(\)/, 'speech captured during preparation is decoded');
  const input = read(app + 'feature/voice/AksaraSpeechInput.kt');
  assert.match(input, /RECHECK_MS=24L\*60\*60\*1000/, 'Android recogniser refusal must expire');
});

test('Voice Chat: no local regex/keyword language classifier or drift-triggered reconnect', () => {
  const live = read(voice + 'LiveVoiceClient.kt');
  const policy = read(voice + 'VoiceRecoveryPolicy.kt');
  for (const symbol of ['suspectUnsupportedTranscript', 'suspectSpanish', 'explicitForeignLanguageRequest', 'languageDrift', 'foreignLanguageRequested']) {
    assert.ok(!live.includes(symbol), `LiveVoiceClient still uses ${symbol}`);
    assert.ok(!policy.includes(symbol), `VoiceRecoveryPolicy still defines ${symbol}`);
  }
  assert.ok(!/Regex\(/.test(policy), 'recovery policy must not classify language');
  const voicePolicy=read("android-native/app/src/main/assets/voice-adaptive-policy.txt");
  assert.match(voicePolicy,/(?:tekaan|hipotesis) ASR/, 'provider instruction treats ASR as a hypothesis');
  assert.match(voicePolicy,/jika tidak jelas/, 'provider decides mis-hearing recovery');
});

test('Chat: Skill Plugins and generic MCP are retired; official connectors and Cortex Skills/MCP remain', () => {
  const chat = app + 'feature/chat/';
  for (const gone of ['OfficialSkillLibrary.kt', 'OfficialPluginsDialog.kt', 'OfficialOrganizationMark.kt']) {
    assert.ok(!fs.existsSync(path.join(root, chat + gone)), `${gone} must be removed`);
  }
  for (const gone of ['core/network/NativeSkillRegistryV9.kt', 'core/network/NativeExternalSkills.kt']) {
    assert.ok(!fs.existsSync(path.join(root, app + gone)), `${gone} must be removed`);
  }
  assert.ok(!fs.existsSync(path.join(root, 'gateway/netlify/functions/aksara-native-skills-v9.js')));
  const screen = read(app + 'feature/chat/AksaraScreen.kt');
  for (const symbol of ['activePlugins', 'choosePlugin', 'OfficialPluginsDialog', '"mcp-plugins"']) {
    assert.ok(!screen.includes(symbol), `AksaraScreen still references ${symbol}`);
  }
  const vm = read(chat + 'ChatViewModel.kt');
  for (const symbol of ['pluginContext', 'selectedSkillIds', 'explicitMcp', 'runMcp', 'replaySelectedSkills', 'hasPlugin']) {
    assert.ok(!vm.includes(symbol), `ChatViewModel still references ${symbol}`);
  }
  // Connector execution is selected by the provider's typed action, not keyword routing.
  assert.match(read(chat + 'ChatTypedActions.kt'), /targetIds = listOf\(connector\)/);
  const tools = read(chat + 'McpChatTools.kt');
  assert.ok(!/SKILL_GUIDANCE|inferencePolicy|namedRegistration/.test(tools), 'skill/MCP prompt injection must be gone');
  assert.match(tools, /targetIds:\s*List<String>/);
  const build = read('android-native/app/build.gradle.kts');
  assert.ok(!build.includes('bundleOfficialSkills'), 'skill bundle task must be removed');
  // Cortex keeps its own Skills/MCP surface.
  assert.ok(fs.existsSync(path.join(root, chat + 'McpAdaptiveContent.kt')), 'Cortex MCP management stays');
});

const cortex = 'android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';

test('Chat continuity: executed tool results survive a failed continuation; a streamed answer is kept', () => {
  const t = read(app + 'feature/chat/ChatInferenceTransport.kt');
  assert.match(t, /if\(failure is CancellationException&&failure !is TimeoutCancellationException\)throw failure/);
  assert.ok(!t.includes('if(spoke||!gateway||e is CancellationException'), 'BYOK continuation failure must not discard executed actions');
  assert.match(t, /continuation\.append\(event\.text\)/);
  assert.match(t, /r==null->current\.copy\(reply=continuation\.toString\(\)/);
});

test('Cortex routing: kernel ownership, stale busy recovery and no fall-through to Bash', () => {
  const route = read(cortex + 'CortexComposerRoute.kt');
  assert.match(route, /fun shellOwnsTerminal\(/);
  assert.match(route, /fun effectiveState\(/);
  assert.match(route, /onPath\(word\)&&complete\(trimmed\)/);
  assert.ok(!/Regex\("[^"]*(?:fix|tolong|buat|please)/i.test(route), 'no keyword intent classifier');
  // Intent is never inferred from how text reads: no sentence shape, word counts or closing punctuation.
  const text = read(cortex + 'CortexShellText.kt');
  for (const source of [route, text]) {
    assert.ok(!/sentence|consecutive/i.test(source.replace(/\/\*[\s\S]*?\*\/|\/\/.*/g, '')), 'no sentence detection');
    assert.ok(!/arguments\.size\s*(?:>|<|==)/.test(source), 'no argument-count threshold');
  }
  const screen = require("./lib/ui-source.cjs").cortexWorkspace();
  assert.match(screen, /it never falls through to Bash/);
  assert.match(screen, /ComposerHold\.AGENT_NOT_READY/);
  const hook = read('android-native/app/src/cortex/assets/cortex-foundation/aksara-signature-terminal');
  assert.match(hook, /printf 'idle\\npid:%s\\n' "\$\$"/);
  assert.match(hook, /printf "busy\\npid:%s\\n" "\$\$"/);
});

test('Cortex runtime awareness is collected at task start, not assumed', () => {
  const facts = read(cortex + 'CortexRuntimeFacts.kt');
  assert.match(facts, /etc\/os-release/);
  assert.match(facts, /SUPPORTED_ABIS/);
  assert.match(facts, /CortexComposerRoute\.onGuestPath\(root,it\)/);
  assert.ok(!/26\.04/.test(facts), 'the Ubuntu release is read, never hardcoded');
  const engine = read(cortex + 'CortexNativeAgentEngine.kt');
  assert.match(engine, /localizedObjective\(prompt,runCatching\{CortexRuntimeFacts\.collect\(context,folder\)\}/);
});

test('One Cortex identity and lifecycle for engineering work', () => {
  const nav = read(app + 'feature/chat/AksaraWorkspaceNavigation.kt');
  assert.match(nav, /"Cortex" to listOf\("opencode"\)/);
  const controller = read(cortex + 'CortexNativeAgentController.kt');
  assert.ok(!/activityLabel=if\(slot==CortexSlot\.OPENCODE\)"OpenCode"/.test(controller));
  assert.match(controller, /CORTEX_ACTIVITY="Cortex"/);
  const panel = read(cortex + 'CortexNativeAgentPanel.kt');
  assert.ok(!panel.includes('"OpenCode Agent"'));
  assert.match(panel, /if\(health!="Online"&&!busy&&!queueRunning\)/);
  for (const file of ['feature/chat/LiveExecution.kt', 'feature/chat/AutonomousMediaService.kt']) {
    assert.ok(!/"OpenCode(?: Agent)? · /.test(read(app + file)), `${file} still labels work with an engine name`);
  }
});

test('Markdown tables render as a measured, horizontally scrolling grid', () => {
  const md = read(app + 'core/design/FluidityMarkdown.kt');
  assert.match(md, /MarkdownTable\.split\(text\)/);
  const table = read(app + 'core/design/MarkdownTable.kt');
  assert.match(table, /horizontalScroll\(rememberScrollState\(\)\)/);
  assert.match(table, /maxIntrinsicHeight/);
});

test('Mic transcript: complete text scrolls in a four-line viewport and drafts are never cut silently', () => {
  const ui = read(app + 'feature/chat/VoiceUiFoundation.kt');
  assert.match(ui, /LiveTranscript\(transcript\)/);
  assert.ok(!/AksaraText\(transcript,size=12f,maxLines=4\)/.test(ui), 'clipped transcript rendering returned');
  assert.match(ui, /verticalScroll\(scroll\)/);
  const screen = read(app + 'feature/chat/AksaraScreen.kt');
  assert.ok(!/take\(20000\)/.test(screen), 'speech or shared text is truncated silently again');
  assert.match(screen, /!ComposerDraft\.overLimit\(draft\)/);
  const draft = read(app + 'feature/chat/ComposerDraft.kt');
  const limit = Number(/MAX_CHARS=(\d+)_(\d+)/.exec(draft).slice(1).join(''));
  assert.equal(validate(request('a'.repeat(limit))).q.length, limit, 'the gateway accepts the longest composer draft');
  assert.throws(() => validate(request('a'.repeat(limit + 1))), {status: 400});
});

test('Voice Chat: typed language selector, binary PCM and final transcript pipeline', () => {
  const live = read(voice + 'LiveVoiceClient.kt');
  const transport = read(voice + 'IlmuVoiceTransport.kt');
  const content = read(app + 'feature/voice/VoiceContent.kt');
  const session = read(app + 'feature/voice/VoiceConversation.kt');
  assert.match(content, /client.setSpokenLanguage\(ilmuVoiceLanguage\(spokenLanguage\)\)/);
  assert.match(session, /client.setSpokenLanguage\(ilmuVoiceLanguage\(restoreVoiceSpokenLanguage\(saved\.getString\("spoken_language",null\)\)\)\)/);
  assert.match(transport, /addQueryParameter\("language",language/);
  assert.match(transport, /input_audio_transcription.completed/);
  assert.match(transport, /ws.send\(bytes.toByteString\(offset,count\)\)/);
  assert.match(live, /asrTurns.transcript\(event.itemId,event.text\)/);
  assert.match(live, /submitTurn\(epoch.get\(\),question\)/);
  // One microphone, one recogniser connection, one place that ends a turn and one that changes the phase.
  assert.equal(live.match(/AudioRecord\.Builder\(\)/g).length, 1);
  assert.equal(live.match(/transport\.openAsr\(/g).length, 1);
  // Android: "do not enable the noise suppression" for recognition. And a second of room, read by its own thread.
  assert.match(live, /NoiseSuppressor\.create\(input\.audioSessionId\)\?\.apply \{ enabled = false \}/);
  assert.match(live, /AutomaticGainControl\.create\(input\.audioSessionId\)\?\.apply \{ enabled = false \}/);
  assert.match(live, /CAPTURE_BUFFER_BYTES/);
  assert.match(live, /microphoneJob = scope\.launch\(captureThread\)/);
  assert.match(live, /openAsr\(spokenLanguage,manual=true/);
  assert.equal(live.match(/SpeechGate\(/g).length, 1);
  assert.equal(live.match(/phase ?= ?to\.wire/g).length, 1);
  assert.doesNotMatch(live, /phase ?= ?"/);
  assert.doesNotMatch(live, /Gemini|BidiGenerateContent|generativelanguage.googleapis.com|live-token/);
  assert.doesNotMatch(transport, /generativelanguage.googleapis.com|live-token/);
});

test('Provider continuation: a mid-answer cut keeps executed results; repeated calls end the loop', () => {
  const t = read(app + 'feature/chat/ChatInferenceTransport.kt');
  assert.match(t, /next=turnRun\.interrupted\(preface,continuation\.toString\(\),current\)/);
  assert.ok(!/if\(spoke\|\|e is CancellationException/.test(t), 'a spoken continuation failure discards executed results again');
  assert.match(t, /repeatedOnly->null/);
  assert.match(t, /!exploreSharing\|\|step\.any\{it\.call\.directive\?\.action=="explore\.read"&&!AdaptiveReadback\.approvedExplore\(it\)\}->null/);
  const api = read(app + 'core/network/ChatApi.kt');
  // The message for an answer that never started or was cut is covered by InferenceRecoveryTest.
  assert.match(api, /StreamEnd\.message\(/);
});
