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
