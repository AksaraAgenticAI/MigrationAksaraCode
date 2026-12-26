'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const chat = 'android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const names = ['GravityWorld', 'GravityShake', 'ChatGravity', 'LiquidModel', 'LiquidShaders', 'LiquidRenderer', 'LiquidTouch'];
const code = Object.fromEntries(names.map(n => [n, read(`${chat}${n}.kt`)]));
const screen = read(chat + 'AksaraScreen.kt');

test('both features live in Main Chat only and have no entry point, sound, haptic or service', () => {
  const dir = path.join(root, 'android-native/app/src/main/java');
  const users = fs.readdirSync(dir, { recursive: true }).map(String).filter(p => p.endsWith('.kt'))
    .filter(p => /rememberChatGravity\(|LiquidTouchLayer\(|liquidTouchSource\(/.test(fs.readFileSync(path.join(dir, p), 'utf8')))
    .map(p => path.basename(p)).sort();
  assert.deepEqual(users, ['AksaraScreen.kt', 'ChatGravity.kt', 'LiquidTouch.kt']);
  for (const [name, text] of Object.entries(code)) {
    assert.doesNotMatch(text, /Vibrator|VibrationEffect|HapticFeedback|performHaptic|SoundPool|MediaPlayer|AudioTrack|SharedPreferences|HttpURLConnection|okhttp/i, name);
    assert.doesNotMatch(text, /AksaraText\(|stringResource|Toast|\bText\(/, `${name} shows no text`);
  }
});

test('the simulations do not know each other', () => {
  for (const n of ['GravityWorld', 'GravityShake', 'ChatGravity']) assert.doesNotMatch(code[n], /Liquid[A-Z]\w+/, n);
  for (const n of ['LiquidModel', 'LiquidShaders', 'LiquidRenderer', 'LiquidTouch']) assert.doesNotMatch(code[n], /Gravity/, n);
});

test('gravity moves presentation only and can never reach message data', () => {
  assert.doesNotMatch(code.ChatGravity, /import my\.aksara\.nativeapp\.(?!core\.design\.aksaraEffectsAllowed)/);
  assert.doesNotMatch(code.ChatGravity, /scrollToItem|animateScroll|scrollBy|\bMessage\b/);
  assert.match(code.ChatGravity, /if \(controller\.engaged\) bubble\.placeWithLayer\(0, 0, layerBlock = layer\) else bubble\.place\(0, 0\)/);
  // The modifier sits on the bubble inside the unchanged list item.
  assert.match(screen, /Modifier\.width\(bubbleWidth\)\.then\(bubbleModifier\)\.testTagCompat\("bubble"\)/);
});

test('gravity stays out of the way of generation, keyboard, overlays, screen readers and reduced motion', () => {
  const call = screen.match(/rememberChatGravity\([\s\S]*?scrolling=/)[0];
  for (const need of ['LocalChatExposed.current', 'screenActive', 'state.loaded', '!state.busy', '!imeOpen', '!composerFocused', '!focusVisible'])
    assert.ok(call.includes(need), need);
  assert.match(code.ChatGravity, /on && available && aksaraEffectsAllowed\(\) && !screenReaderActive\(context\)/);
  assert.match(code.ChatGravity, /repeatOnLifecycle\(Lifecycle\.State\.RESUMED\)[\s\S]*?finally \{ sensor\.stop\(\) \}/);
  assert.match(code.ChatGravity, /ON_PAUSE\) controller\.snapHome\(\)/);
  assert.match(code.ChatGravity, /while \(controller\.running\) withFrameNanos\(frame\)/);
});

test('left alone, the bubbles are drawn back by themselves without a polling loop', () => {
  assert.match(code.GravityShake, /const val IDLE_NANOS = 2_000_000_000L/);
  assert.match(code.ChatGravity, /snapshotFlow \{ controller\.falling \}\.collectLatest[\s\S]*?controller\.restore\(\); break/);
  assert.match(code.ChatGravity, /if \(tap\) controller\.restore\(\)/);
  // What the chat itself needs back at once does not wait for the drawn-back return.
  assert.match(code.ChatGravity, /if \(!allowed\) controller\.recall\(\)/);
  assert.match(code.ChatGravity, /shown\[0\] = content; controller\.recall\(\)/);
});

test('bubbles shrink through the layer alone and collide at the size that is shown', () => {
  assert.match(code.GravityWorld, /const val AFLOAT_SCALE = \.8f/);
  assert.match(code.GravityWorld, /halfWidth\[i\] = homeHalfWidth\[i\] \* scale\[i\]/);
  assert.match(code.ChatGravity, /scope\.scaleX = scale; scope\.scaleY = scale/);
  assert.match(code.GravityWorld, /const val MAX_SECONDS = 2f/);
});

test('the physics is a real solver: contacts, friction, restitution, fixed steps and sleeping', () => {
  for (const part of ['private fun collide(', 'private fun solveVelocity(', 'private fun solveOverlap(', 'private fun limitTilt(', 'private fun rest('])
    assert.ok(code.GravityWorld.includes(part), part);
  assert.match(code.GravityWorld, /const val STEP = 1f \/ 120f/);
  assert.doesNotMatch(code.GravityWorld, /import android|animate|tween\(/);
});

test('liquid is a fluid solver above the one wallpaper and inside its Haze source', () => {
  for (const pass of ['CURL', 'VORTICITY', 'DIVERGENCE', 'PRESSURE', 'PROJECT', 'ADVECT']) assert.ok(code.LiquidShaders.includes(`const val ${pass} = HEAD`), pass);
  assert.match(screen, /ChatWallpaper\(Modifier\.fillMaxSize\(\)\.hazeSource\(workspaceBackdrop\),tilts=!sceneCovered,moving=!sceneCovered\)\s+LiquidTouchLayer\(liquidTouch,on=visualEffects\?\.liquidTouch!=false,active=chatExposed,backdrop=workspaceBackdrop/);
  assert.match(code.LiquidTouch, /hazeSource\(backdrop, zIndex = \.5f\)/);
  assert.doesNotMatch(code.LiquidTouch + code.LiquidRenderer, /hazeEffect|RenderEffect|\.blur\(|ExoPlayer|ChatWallpaper\(/);
});

test('liquid observes and never consumes a gesture', () => {
  const source = code.LiquidTouch.slice(code.LiquidTouch.indexOf('fun Modifier.liquidTouchSource'), code.LiquidTouch.indexOf('fun LiquidTouchLayer'));
  assert.match(source, /PointerEventPass\.Initial/);
  assert.doesNotMatch(source, /\.consume\(\)/);
});

test('liquid stops, releases and degrades on its own', () => {
  assert.match(code.LiquidRenderer, /if \(!life\.visible\) \{ finish\(\); return \}/);
  assert.match(code.LiquidRenderer, /thread\.quitSafely\(\)/);
  assert.match(code.LiquidRenderer, /eglDestroyContext/);
  assert.match(code.LiquidRenderer, /unsupported = true; return false/);
  assert.match(code.LiquidTouch, /ON_STOP\) controller\.cool\(\)/);
  assert.match(code.LiquidTouch, /if \(!on\) return\s+val allowed = active && aksaraEffectsAllowed\(\)/);
});

test('each effect has its own setting, and no battery condition can reach either', () => {
  const appearance = read('android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt');
  const customize = read(chat + 'AksaraCustomize.kt');
  for (const [field, key, label] of [['liquidTouch', 'liquid_touch', 'Liquid Touch'], ['gravityChat', 'gravity_chat', 'Gravity Chat']]) {
    assert.ok(appearance.includes(`val ${field}:Boolean=true`), field);
    assert.ok(appearance.includes(`${field}=prefs.getBoolean("${key}",true)`), key);
    assert.ok(customize.includes(`AksaraCompactSelector("${label}",listOf("On","Off")`), label);
  }
  assert.ok(customize.includes('uiLabel("Visual Effects"'));
  const governor = read(chat + 'NativeResourceGovernor.kt');
  const headroom = governor.slice(governor.indexOf('private fun hasHeadroom('), governor.indexOf('fun allowEmbeddingWork('));
  assert.match(governor, /fun allowEffects\(context:Context\):Boolean=hasHeadroom\(context,/);
  assert.match(headroom, /currentThermalStatus[\s\S]*THERMAL_STATUS_SEVERE/);
  assert.match(headroom, /lowMemory/);
  assert.doesNotMatch(headroom, /battery|isPowerSaveMode/i);
  const motion = read('android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt');
  const gate = motion.slice(motion.indexOf('fun aksaraEffectsAllowed('), motion.indexOf('/** Native UI feedback'));
  assert.match(gate, /LocalAksaraEffectBudget\.current/);
  assert.doesNotMatch(gate, /LocalAksaraMotionBudget|areAnimatorsEnabled|aksaraAnimationsEnabled/);
});

test('adapted shaders carry their license in the repository and in the app', () => {
  const license = read('android-native/app/src/main/assets/licenses/WebGL-Fluid-Simulation-MIT.txt');
  assert.match(license, /Copyright \(c\) 2017 Pavel Dobryakov/);
  assert.match(license, /Permission is hereby granted/);
  assert.match(read('THIRD_PARTY_NOTICES.md'), /WebGL-Fluid-Simulation-MIT\.txt/);
  assert.match(read('android-native/app/src/main/assets/THIRD_PARTY_NOTICES.md'), /WebGL-Fluid-Simulation-MIT\.txt/);
});
