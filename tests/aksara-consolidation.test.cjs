'use strict';
// Regression contracts for the post-#259 consolidation (voice, Cortex, chat, media).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const read = (p) => fs.readFileSync(path.join(root, p), 'utf8');
const app = 'android-native/app/src/main/java/my/aksara/nativeapp/';
const voice = 'android-native/engine/voice/src/main/java/my/aksara/engine/voice/';

test('Main Chat mic: capture opens and reports ready before the bundled model loads', () => {
  const s = read(app + 'feature/voice/BundledSpeech.kt');
  const listen = s.slice(s.indexOf('suspend fun listen('), s.indexOf('private suspend fun transcribe('));
  const start = listen.indexOf('capture.start(');
  const ready = listen.indexOf('ready()');
  const decode = listen.indexOf('BundledSpeech.decode(');
  assert.ok(start > 0 && ready > start && decode > ready, 'mic must be live and ready before model preparation');
  assert.match(s, /var cursor = capture\.ring\.oldest\(\)/, 'speech captured during preparation is decoded');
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
  const content = read(app + 'feature/voice/VoiceContent.kt');
  assert.match(content, /tekaan ASR/, 'provider instruction must treat transcription as a hypothesis');
  assert.match(content, /anggap ia salah dengar/, 'provider decides mis-hearing recovery in Malay');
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
  assert.match(vm, /targetIds=listOf\(connector\)/);
  const tools = read(chat + 'McpChatTools.kt');
  assert.ok(!/SKILL_GUIDANCE|inferencePolicy|namedRegistration/.test(tools), 'skill/MCP prompt injection must be gone');
  assert.match(tools, /targetIds:\s*List<String>/);
  const build = read('android-native/app/build.gradle.kts');
  assert.ok(!build.includes('bundleOfficialSkills'), 'skill bundle task must be removed');
  const gw = read('gateway/netlify/functions/aksara-native-chat.js');
  assert.ok(!/CoreSkills|SELECTED_SKILLS/.test(gw), 'gateway must not inject selected skills');
  assert.match(gw, /Skill Plugins telah dihentikan dalam Chat/);
  // Cortex keeps its own Skills/MCP surface.
  assert.ok(fs.existsSync(path.join(root, chat + 'McpAdaptiveContent.kt')), 'Cortex MCP management stays');
});

const cortex = 'android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';

test('Chat continuity: executed tool results survive a failed continuation; a streamed answer is kept', () => {
  const t = read(app + 'feature/chat/ChatInferenceTransport.kt');
  assert.match(t, /if\(spoke\|\|e is CancellationException&&e !is TimeoutCancellationException\)throw e/);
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
  const screen = read(cortex + 'CortexPreviewScreen.kt');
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
  assert.match(nav, /"Cortex" to listOf\("opencode","hermes"\)/);
  const controller = read(cortex + 'CortexNativeAgentController.kt');
  assert.ok(!/activityLabel=if\(slot==CortexSlot\.OPENCODE\)"OpenCode"/.test(controller));
  assert.match(controller, /CORTEX_ACTIVITY="Cortex"/);
  const panel = read(cortex + 'CortexNativeAgentPanel.kt');
  assert.ok(!panel.includes('"OpenCode Agent"') && !panel.includes('CortexSlot.HERMES->"Hermes Agent"'));
  assert.match(panel, /if\(health!="Online"&&!busy&&!queueRunning\)/);
  for (const file of ['feature/chat/LiveExecution.kt', 'feature/chat/AutonomousMediaService.kt']) {
    assert.ok(!/"(?:OpenCode|Hermes)(?: Agent)? · /.test(read(app + file)), `${file} still labels work with an engine name`);
  }
});

test('Markdown tables render as a measured, horizontally scrolling grid', () => {
  const md = read(app + 'core/design/FluidityMarkdown.kt');
  assert.match(md, /MarkdownTable\.split\(part\.text\)/);
  const table = read(app + 'core/design/MarkdownTable.kt');
  assert.match(table, /horizontalScroll\(rememberScrollState\(\)\)/);
  assert.match(table, /maxIntrinsicHeight/);
});
