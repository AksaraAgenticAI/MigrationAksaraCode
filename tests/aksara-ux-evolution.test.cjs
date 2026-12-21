const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const main = 'android-native/app/src/main/java/my/aksara/nativeapp/';
const read = (p) => fs.readFileSync(p, 'utf8');

test('touch-responsive glass observes on the Initial pass and never consumes gestures', () => {
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /awaitFirstDown\(requireUnconsumed = false, pass = PointerEventPass\.Initial\)/);
  assert.match(d, /waitForUpOrCancellation\(PointerEventPass\.Initial\)/);
  const block = d.slice(d.indexOf('val touchInput'), d.indexOf('} else Modifier', d.indexOf('val touchInput')));
  assert.doesNotMatch(block, /consume\(/);
  // Tilt and press are read in the layer block only, not in composition.
  assert.match(d, /renderEffect=lens\?\.value\?\.effect\([\s\S]*?lightX=AksaraTilt\.x\*\.9f[\s\S]*?touchAmount=touchPress\?\.value\?:0f,physics=physics\)/);
});

test('tilt uses sensor fusion with lifecycle-bounded registration and a still fallback', () => {
  const t = read(main + 'core/design/AksaraTilt.kt');
  assert.match(t, /TYPE_GAME_ROTATION_VECTOR\) \?: sensors\.getDefaultSensor\(Sensor\.TYPE_ACCELEROMETER\) \?: return/);
  assert.match(t, /isAtLeast\(Lifecycle\.State\.RESUMED\) && aksaraAnimationsEnabled\(\)/);
  assert.match(t, /unregisterListener\(listener\)/);
  const w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(w, /val parallax=ocean&&AksaraThemeState\.isDefault&&aksaraMotionAllowed\(\)/);
});

test('live wallpapers render in Compose (sampled by the Haze source) and pause with the lifecycle', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  assert.match(l, /repeatOnLifecycle\(Lifecycle\.State\.RESUMED\)/);
  assert.match(l, /drawRect\(ShaderBrush\(shader\)\)/);
  for (const id of ['live:the_quiet_between_tides', 'live:veil_of_clouds', 'live:behind_the_rose_wall', 'live:midnight_rain', 'live:deep_into_space'])
    assert.ok(l.includes(`"${id}" ->`), id);
  assert.doesNotMatch(l, /purple|gold|neon/i);
  const w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(w, /ChatWallpaperContent\(Modifier\.fillMaxSize\(\)\.then\(depth\),ocean\)/);
});

test('video wallpaper: one shared silent player, poster underneath, video-only import with size limit', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  assert.equal((l.match(/MediaPlayer\(\)/g) || []).length, 1);
  assert.match(l, /internal object VideoWallpaperPlayer/);
  assert.match(l, /setVolume\(0f, 0f\)/);
  assert.match(l, /isLooping = true/);
  assert.match(l, /posterImage\?\.let \{ Image/);
  const i = read(main + 'core/design/VideoWallpaperImport.kt');
  assert.match(i, /startsWith\("video\/"\)/);
  assert.doesNotMatch(i, /startsWith\("audio\/"\)/);
  assert.match(i, /MAX_LONG_SIDE = 1920/);
  assert.match(i, /MAX_SHORT_SIDE = 1080/);
});

test('interaction sounds: original assets, sonification usage, no audio focus, suppressed during capture', () => {
  const f = read(main + 'core/design/AksaraFeedback.kt');
  assert.match(f, /USAGE_ASSISTANCE_SONIFICATION/);
  assert.doesNotMatch(f, /requestAudioFocus|AudioFocusRequest/);
  assert.match(f, /activeRecordingConfigurations\.isNotEmpty\(\)/);
  assert.match(f, /VoiceCaptureOwner\.lease\.active/);
  assert.match(f, /RINGER_MODE_NORMAL/);
  for (const sound of ['send', 'complete', 'dashboard', 'dialog_open', 'dialog_close', 'switch', 'copy', 'toggle', 'error'])
    assert.ok(fs.existsSync(path.join('android-native/app/src/main/res/raw', `aksara_sfx_${sound}.ogg`)), sound);
  assert.ok(fs.existsSync('android-native/scripts/generate-interaction-sounds.py'));
  // Haptics honour the in-app preference before Android's own setting.
  assert.match(read(main + 'core/design/AksaraMotion.kt'), /if\(!AksaraFeedback\.hapticEnabled \|\| !view\.isHapticFeedbackEnabled/);
});

test('Customize keeps the owner-approved order and adds exactly two ON/OFF rows below Wallpaper', () => {
  const u = read(main + 'feature/chat/AksaraCustomize.kt');
  const root = u.slice(u.indexOf('AksaraSettingsRow(AksaraCustomizeTitle("themes")'), u.indexOf('if(resetConfirm)'));
  const order = ['AksaraCustomizeTitle("themes")', 'AksaraCustomizeTitle("language")', 'AksaraCustomizeTitle("colors")',
    'AksaraCustomizeTitle("wallpaper")', 'uiLabel("Sound Effect"', 'uiLabel("Haptic Feedback"'].map((x) => root.indexOf(x));
  assert.ok(order.every((x, n) => x >= 0 && (n === 0 || x > order[n - 1])), JSON.stringify(order));
  assert.equal((root.match(/AksaraSettingsToggleRow\(/g) || []).length, 2);
  assert.match(u, /AksaraGlobalSelector\(listOf\("ON","OFF"\)/);
  const a = read(main + 'core/design/AksaraAppearance.kt');
  assert.match(a, /val soundEffects:Boolean=true/);
  assert.match(a, /val hapticFeedback:Boolean=true/);
  assert.match(a, /fun reset\(\)\{apply\(AksaraAppearance\(revision=state\.revision\+1\)\)\}/);
});

test('the Dynamic Island keeps its existing lens output: physics is off for its surface', () => {
  const n = read(main + 'feature/chat/AksaraWorkspaceNavigation.kt');
  assert.match(n, /testTag="dynamic-island-surface"\}[^\n]*role=LiquidGlassRole\.Floating,border=Color\.Transparent,\s*\/\/[^\n]*\n\s*physics=false\)/);
  const f = read(main + 'core/design/AksaraFluidity.kt');
  // With physics = 0: no dispersion branch, no luminance change, no sheen, no touch => backdrop sample unchanged.
  assert.match(f, /if \(physics > 0\.5 && bevel > 0\.002\)/);
  assert.match(f, /half\(0\.2\*physics\)/);
  assert.match(f, /\*physics\);/);
  assert.match(f, /setFloatUniform\("touch",next\[6\],next\[7\],if\(physics\)press else 0f\)/);
  assert.match(read(main + 'core/design/AksaraDesign.kt'), /val touchPress = if\(useShader && physics\)/);
});

test('protected domains are untouched by the sensory work', () => {
  const sensory = ['core/design/AksaraFeedback.kt', 'core/design/AksaraTilt.kt', 'feature/chat/LiveWallpaper.kt', 'core/design/VideoWallpaperImport.kt']
    .map((p) => read(main + p)).join('\n');
  assert.doesNotMatch(sensory, /DynamicIsland|Dreaming|EpisodicMemory|UnifiedMemory|WordsOfWisdom|E5Small/);
});
