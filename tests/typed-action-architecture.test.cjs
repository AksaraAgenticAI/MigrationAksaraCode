'use strict';
// Source contracts for the provider-reasons / native-executes boundary (PR #258).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const read = p => fs.readFileSync(p, 'utf8');
const chat = 'android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
const net = 'android-native/app/src/main/java/my/aksara/nativeapp/core/network/';

test('no local phrase planner decides native tools, media or agents before inference', () => {
  const planner = read(chat + 'NativeRuntimeOrchestrator.kt');
  const plan = planner.slice(planner.indexOf('fun plan('), planner.indexOf('\n    fun ', planner.indexOf('fun plan(') + 1));
  assert.doesNotMatch(plan, /Regex\(/);
  const router = read(chat + 'AksaraNativeSystemBridge.kt');
  const explicit = router.slice(router.indexOf('fun explicit('), router.indexOf('fun resolve('));
  assert.equal((explicit.match(/Regex\(/g) || []).length, 1, 'only the language-neutral /native grammar');
  assert.match(explicit, /\^\/native/);
  assert.doesNotMatch(read(chat + 'LiveExecution.kt'), /object LiveExecutionIntent/);
  const media = read(net + 'PersonalMediaWire.kt');
  assert.doesNotMatch(media, /recognizeMedia|fun naturalCommand|fun mayRequestMedia/);
  assert.match(media, /fun requestFor\(profile:PersonalProviderVault\.Profile,proposal:PersonalMediaProposal\)/);
  assert.doesNotMatch(read(net + 'PersonalProviderVault.kt'), /naturalCommand|mayRequestMedia/);
});

test('personal routes carry typed proposals inside the reply, with no extra classification call', () => {
  const session = read(net + 'PersonalInferenceSession.kt');
  assert.doesNotMatch(session, /selectNativeAction/);
  assert.match(read(net + 'NativePromptAssembler.kt'), /frame\?\.let\s*\{\s*append\("\\n"\)\.append\(it\.instruction\(\)\)\s*\}/);
  for (const route of ['PersonalInferenceSession.kt', 'PublicInferenceEngine.kt']) assert.match(read(net + route), /NativePromptAssembler\.system\(/);
  const frame = read(net + 'NativeActionFrame.kt');
  assert.match(frame, /UUID\.randomUUID\(\)/);
  assert.match(frame, /Result\.Invalid/);
  const transport = read(chat + 'ChatInferenceTransport.kt');
  assert.match(transport, /actionHandler: \(suspend \(NativeActionDirective\)->ChatEvent\.Done\?\)\? = null/);
});

test('gateway has no wording veto and validates typed task, media and device actions', () => {
  const intent = read('gateway/netlify/functions/aksara-native-intent.js');
  assert.doesNotMatch(intent, /webDenied/);
  assert.match(intent, /"task\.run","media\.generate"/);
  assert.match(intent, /DEVICE_LOCATION_ACTIONS/);
  const {validate, systemFor} = require('../gateway/netlify/functions/aksara-native-chat.js');
  const ask = question => validate({nativeProtocol: 1, question, nativePlan: {purpose: 'chat', task: 'general', effort: 'medium', providers: ['gemini']}});
  // Wording neither starts nor vetoes web access; the clock reaches the model as data.
  for (const question of ['Jangan cari di web, apa itu Kotlin?', 'Cari di web tentang Kotlin']) assert.equal(ask(question).search, false);
  assert.match(systemFor(ask('Pukul berapa sekarang?')), /Masa semasa di tempat pengguna \(Asia\/Kuala_Lumpur\)/);
});

test('paid media and agent tasks keep their approval owner; location leaves only on an explicit live request', () => {
  const vm = read(chat + 'ChatViewModel.kt');
  const handler = read(chat + 'ChatTypedActions.kt');
  // Media still runs through the approval-owning autonomous runtime; a resolved asset reference rides along as the input.
  assert.match(handler, /autonomous\.run\(turn, api, eligible = true, attachment = input, task = AutonomousCore\.media\(request\)\)/);
  assert.match(handler, /AksaraPermissions\.request\([^\n]*AksaraPermission\.LOCATION/);
  assert.match(read(chat + 'ChatAutonomousTurn.kt'), /if \(turn\.isCurrent\) host\.decide\(proposal\) else ApprovalChoice\.DENY/);
  assert.match(handler, /publicResearchAllowed/);
  assert.doesNotMatch(vm, /coarseLocation/);
});

const {execFileSync} = require("node:child_process");
const intent = require("../gateway/netlify/functions/aksara-native-intent");
const readers = require("../gateway/netlify/functions/lib/explore-readers.json");

test("Android and gateway expose the same complete Explore read vocabulary", () => {
  execFileSync(process.execPath, [require.resolve("../scripts/sync-explore-readers.cjs"), "--check"]);
  const schema = intent.unifiedDeclaration(["explore.read"]).parameters.properties;
  assert.equal(Object.keys(readers).length, 23);
  assert.deepEqual(schema.module.enum, Object.keys(readers));
  assert.match(readers.editor.reads, /metadata only/);
  assert.match(readers.today.reads, /cached/);
  for (const id of Object.keys(readers)) {
    const request = {action:"explore.read", module:id, prompt:""};
    assert.equal(intent.parse(JSON.stringify(request), "list")?.module, id);
  }
});

test("one capability list decides what each Explore app can be opened, read or saved to for", () => {
  const caps = require("../gateway/netlify/functions/lib/explore-capabilities");
  const generated = read("android-native/app/src/main/java/my/aksara/nativeapp/core/network/ExploreReaders.kt");
  assert.deepEqual([...caps.OPENS].sort(), Object.keys(readers).filter(id => !id.startsWith("cortex-")).sort());
  assert.deepEqual([...caps.SAVES].sort(), ["editor", "literature", "studio", "writing"]);
  for (const [id, row] of Object.entries(readers)) {
    assert.ok(["public", "draft", "private"].includes(row.access), id);
    assert.ok(generated.includes(`"${id}"`), id);
  }
  // Nothing may be published by accident: these stay behind the approval card.
  for (const id of ["browser", "firewall", "studio", "editor", "music", "streaming"]) assert.equal(readers[id].access, "private", id);
});

test("a save and every private reading go through the owner's approval", () => {
  const actions = read(chat + "ChatTypedActions.kt"), explore = read(chat + "ExploreActions.kt");
  assert.match(actions, /ExploreActions\.save\([\s\S]{0,260}host\.approve\(proposal\)/);
  assert.match(actions, /!ExploreContent\.asks\(result\.access,action\.provider,offer\.personalRoute!=null\)\|\|host\.approve/);
  const approval = explore.indexOf("val approved=approve("), refusal = explore.indexOf("if(!approved)return"), write = explore.indexOf("WritingDrafts.add(");
  assert.ok(approval > 0 && approval < refusal && refusal < write, "nothing is written before the approval");
  assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/voice/VoiceDeviceActions.kt"), /ExploreActions\.save\([^\n]*awaitMcpApproval/);
});

test("registry discovery cannot authorize reading or invent unintegrated readers", () => {
  const properties = intent.unifiedDeclaration(["system.registry"]).parameters.properties;
  assert.equal(properties.module, undefined);
  for (const module of ["unknown-module", "video", "office", "learning", "world", "office.write", "world.delete", "video.run", "../private", "constructor", "__proto__"]) {
    assert.notEqual(intent.parse(JSON.stringify({action:"explore.read",module,prompt:""}), "list")?.action,"explore.read");
  }
});
