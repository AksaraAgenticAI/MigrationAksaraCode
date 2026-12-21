'use strict';
// Post-build #754 source contracts: one-shot terminal modifiers (the literal "C" during Ctrl+C), terminal input kept
// separate from the composer, the simplified four-category Doctor and its umask-independent package fixture.
// Behaviour is covered by TerminalModifierLatchTest, CortexDoctorHealthTest and cortex-runtime-reliability.
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');

const main='android-native/app/src/main/java/my/aksara/nativeapp/';
const cortex='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const foundation='android-native/app/src/cortex/assets/cortex-foundation/';
const read=p=>fs.readFileSync(p,'utf8');
const latch=read(main+'core/linux/TerminalModifierLatch.kt');
const screen=read(cortex+'CortexPreviewScreen.kt');
const legacy=read(main+'core/linux/AksaraLinuxViewModel.kt');

test('extra-key Ctrl/Alt are one-shot latches consumed where input is delivered, in both terminals',()=>{
  assert.match(latch,/fun onCodePoint\(\) = release\(\)/);
  assert.match(latch,/val meta = event\.metaState or takeMeta\(\)/);
  for(const source of [screen,legacy]) {
    assert.match(source,/TerminalModifierLatch\(\)/);
    assert.match(source,/override fun readControlKey\(\) ?= ?modifiers\.ctrl/);
    assert.match(source,/override fun onCodePoint\([^)]*\): Boolean \{ ?modifiers\.onCodePoint\(\); ?return false ?\}/);
    assert.match(source,/val modified ?= ?modifiers\.keyDown\(e\) \?: return false/);
    assert.match(source,/TerminalExtraKeys\.dispatch\(view, ?code, ?modifiers\.takeMeta\(\)\)/);
  }
  // The old per-screen flags and fixed escape-string key map are gone.
  assert.ok(!fs.existsSync(main+'core/linux/LinuxTerminalKeyMap.kt'));
  assert.doesNotMatch(screen+legacy,/var (extraCtrl|extraAlt|ctrlDown|altDown)\b/);
  // No typed-text inspection: nothing filters or rewrites characters to work around the bug.
  assert.doesNotMatch(latch,/Regex|replace\(|codePoint ?== ?'?[cC]/);
});

test('terminal modifiers never leak into the composer, and a new session starts with none',()=>{
  assert.match(screen,/onFocused=vm::resetExtraModifiers/);
  assert.equal((screen.match(/onFocused\(\)/g)||[]).length,2,'both composer variants report focus');
  assert.match(screen,/fun resetExtraModifiers\(\)=modifiers\.release\(\)/);
});

test('Doctor: four categories, one Run action, separate consented utilities, no mode selector',()=>{
  const health=read(cortex+'CortexDoctorHealth.kt');
  const probe=read(cortex+'CortexPanelProbe.kt');
  const panel=screen.slice(screen.indexOf('private fun CortexDoctorPanel('),screen.indexOf('private fun CortexDoctorControl('));
  assert.match(health,/val CATEGORIES = listOf\("Runtime","Development","Package Management","Network"\)/);
  assert.match(health,/PASSED\("Passed"\), FAILED\("Failed"\), LIMITED\("Limited"\), NOT_TESTED\("Not Tested"\)/);
  assert.doesNotMatch(health+probe+panel,/Mode\.QUICK|Mode\.FULL|enum class Mode|NOT_INSTALLED/);
  assert.match(probe,/run\(context,CortexDoctorHealth\.COMMAND,CortexDoctorHealth\.TIME_LIMIT_MS,onLines\)/);
  assert.equal((panel.match(/CortexDoctorControl\("/g)||[]).length,5);
  for(const control of ['Run Diagnostics','Dependency Inventory','Runtime Event Journal','Repair APT','Repair Workstation'])assert.ok(panel.includes(`CortexDoctorControl("${control}"`),control);
  assert.doesNotMatch(panel,/AksaraGlobalSelector|Diagnostic Mode|Recover Agent Readiness/);
  assert.match(panel,/"Running"/);
  assert.match(panel,/parse\(seen,-1,cancelled=true\)/);
});

test('Doctor package fixtures set real package modes instead of inheriting the Android umask',()=>{
  const functional=read(foundation+'aksara-doctor-functional');
  const doctor=read(foundation+'aksara-doctor');
  assert.match(functional,/chmod 0755 "\$d\/pkg" "\$d\/pkg\/DEBIAN"/);
  assert.match(doctor,/chmod 0755 "\$work\/deb" "\$work\/deb\/DEBIAN"/);
  // dpkg-deb's own validation is kept.
  assert.doesNotMatch(functional+doctor,/dpkg-deb[^\n]*--nocheck/);
});
