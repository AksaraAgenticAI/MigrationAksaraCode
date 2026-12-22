const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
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
  assert.match(d, /renderEffect=lens\?\.value\?\.effect\([\s\S]*?lightX=if\(physics\) AksaraTilt\.x\*\.9f[\s\S]*?touchAmount=touchPress\?\.value\?:0f,physics=physics\)/);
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
  assert.ok(l.includes('"live:the_art_of_returning" -> RETURNING'));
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

test('Sound Effect and Haptic Feedback live in Voice & Audio > Speech, in the owner-approved order', () => {
  const customize = read(main + 'feature/chat/AksaraCustomize.kt');
  assert.doesNotMatch(customize, /Sound Effect|Haptic Feedback|AksaraSettingsToggleRow/);
  const settings = read(main + 'feature/chat/AksaraSettings.kt');
  const page = settings.slice(settings.indexOf('"Voice & Audio" -> {'), settings.indexOf('"Tentang Aksara" -> {'));
  const speech = page.slice(page.indexOf('VoiceModelsContent(state.busy){'), page.indexOf('uiLabel("Diagnostics"'));
  const order = ['uiLabel("Microphone Mode"', 'uiLabel("Captions"', 'VoiceAudioDeviceSettings()',
    'uiLabel("Sound Effect"', 'uiLabel("Haptic Feedback"'].map((x) => speech.indexOf(x));
  assert.ok(order.every((x, n) => x >= 0 && (n === 0 || x > order[n - 1])), JSON.stringify(order));
  const models = read(main + 'feature/chat/VoiceModelsContent.kt');
  const engines = ['"Sherpa ONNX Engine"', '"Android Speech Engine"', 'speechSettings()'].map((x) => models.indexOf(x));
  assert.ok(engines.every((x, n) => x >= 0 && (n === 0 || x > engines[n - 1])));
  // The same single-value selector as its neighbours, never a segmented ON | OFF.
  for (const x of ['Sound Effect', 'Haptic Feedback'])
    assert.match(speech, new RegExp(`AksaraCompactSelector\\(uiLabel\\("${x}"[^\n]*listOf\\("On","Off"\\)`));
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
  assert.match(f, /half\(0\.05\*physics\)/);
  assert.match(f, /\*physics\);/);
  assert.match(f, /setFloatUniform\("touch",next\[6\],next\[7\],if\(physics\)press else 0f\)/);
  assert.match(read(main + 'core/design/AksaraDesign.kt'), /val touchPress = if\(useShader && physics\)/);
});

test('protected domains are untouched by the sensory work', () => {
  const sensory = ['core/design/AksaraFeedback.kt', 'core/design/AksaraTilt.kt', 'feature/chat/LiveWallpaper.kt', 'core/design/VideoWallpaperImport.kt']
    .map((p) => read(main + p)).join('\n');
  assert.doesNotMatch(sensory, /DynamicIsland|Dreaming|EpisodicMemory|UnifiedMemory|WordsOfWisdom|E5Small/);
});

test('protected glass (physics=false) never reads tilt, so tilting does not rebuild the Dynamic Island lens', () => {
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /lightX=if\(physics\) AksaraTilt\.x\*\.9f else 0f,lightY=if\(physics\) 1f-AksaraTilt\.y\*\.5f else 1f/);
});

test('video wallpaper: asynchronous preparation, replacement shows at once, idle decoder released, failures not retried', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  const player = l.slice(l.indexOf('internal object VideoWallpaperPlayer'), l.indexOf('@Composable internal fun VideoWallpaper('));
  assert.match(player, /prepareAsync\(\)/);
  assert.doesNotMatch(player, /\bprepare\(\)/, 'synchronous prepare blocks the main thread');
  assert.match(player, /setOnPreparedListener \{ ready ->\n\s*if \(player !== ready\) return@setOnPreparedListener/);
  assert.match(player, /if \(failedRevision == revision\) return/);
  assert.match(player, /HIDDEN_GRACE_MS = 10_000L/);
  assert.match(player, /resumeAt = runCatching \{ it\.currentPosition \}/);
  // A surface is detached from the decoder before it is released.
  assert.match(player, /if \(current === host\.surface\) \{ runCatching \{ player\?\.setSurface\(null\) \}; current = null \}\n\s*host\.surface\.release\(\)/);
  // A new import (revision, file or size) builds a new TextureView with its own host key.
  assert.match(l, /key\(file\.path, revision, videoSize\) \{\n\s*val host = remember \{ Any\(\) \}/);
});

test('live wallpapers: list thumbnails are still frames, frames capped at 30 fps, artwork decoded once and shared', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  // The Live list uses the same small still decode as every other wallpaper row.
  assert.match(read(main + 'feature/chat/AksaraCustomize.kt'), /liveWallpaperOptions\.forEach \{ \(id,title\) ->[\s\S]{0,220}WallpaperThumbnail\(id,controller\)/);
  assert.match(l, /!animate\) \{\s+Image\(/);
  assert.match(l, /LIVE_FRAME_NANOS = 30_000_000L/);
  assert.match(l, /if \(now - last >= LIVE_FRAME_NANOS\)/);
  assert.match(l, /android\.util\.LruCache<String, android\.graphics\.Bitmap>\(40 shl 20\)/);
});

test('The Art of Returning is the untouched original; its live water keeps the artwork sharp and seamless', () => {
  const asset = fs.readFileSync('android-native/app/src/main/res/drawable-nodpi/the_art_of_returning.jpg');
  // Git blob id of the owner's upload.
  assert.equal(crypto.createHash('sha1').update(`blob ${asset.length}\0`).update(asset).digest('hex'), 'b527132892a7bd749e1534879118f0d974c4f273');
  assert.ok(!fs.existsSync('android-native/app/src/main/res/drawable-nodpi/the_quiet_between_tides.jpg'));
  const a = read(main + 'core/design/AksaraAppearance.kt');
  assert.match(a, /"the_quiet_between_tides" to "the_art_of_returning"/);
  assert.match(a, /"live:the_quiet_between_tides" to "live:the_art_of_returning"/);
  for (const f of ['feature/chat/AksaraCustomize.kt', 'feature/chat/ChatWallpaper.kt', 'feature/chat/LiveWallpaper.kt'])
    assert.doesNotMatch(read(main + f), /quiet.between.tides/i, f);
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  const shader = l.match(/RETURNING = """([\s\S]*?)"""/)[1];
  // One sample of the sand and one of the water per pixel: blended copies would blur the foam.
  assert.equal((shader.match(/\bart\(/g) || []).length, 3);
  // Every rate is whole cycles per hour, where the clock wraps.
  const rates = [...shader.matchAll(/([\d.]+)\*HOUR/g)].map(m => Number(m[1]));
  assert.ok(rates.length >= 6 && rates.every(Number.isInteger));
  assert.match(l, /% 3_600_000_000_000L/);
});

test('post-build #754: only The Art of Returning stays live; retired live wallpapers migrate to their static artwork', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  const a = read(main + 'core/design/AksaraAppearance.kt');
  const c = read(main + 'feature/chat/AksaraCustomize.kt');
  const w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(a, /internal val liveWallpaperIds=listOf\("live:the_art_of_returning"\)\n/);
  assert.match(c, /private val liveWallpaperOptions=listOf\(\n    "live:the_art_of_returning" to "The Art of Returning"\n\)/);
  // Retired shaders, procedural scenes and their exclusive plumbing are gone, not hidden.
  for (const gone of ['CLOUDS', 'PETALS', 'RAIN', 'SPACE', 'SUNSET', 'TRAIN']) assert.doesNotMatch(l, new RegExp(`private const val ${gone} =`), gone);
  assert.doesNotMatch(l + w + a, /procedural|emptyArtwork|fbm\(/);
  for (const name of ['Midnight Rain', 'Deep Into Space', 'After the Sunset', 'The Last Train Home']) assert.ok(!(l + c).includes(name), name);
  // Static artwork (including the static versions of retired live wallpapers) stays offered.
  for (const id of ['the_art_of_returning', 'veil_of_clouds', 'behind_the_rose_wall', 'moonlight_farewell'])
    assert.ok(c.includes(`"${id}" to `), id);
  // Saved preferences are migrated, not silently reset.
  assert.match(a, /"live:midnight_rain" to "moonlight_farewell"/);
  assert.match(a, /wallpaper=migratedWallpaperId\(prefs\.getString\("wallpaper"/);
  assert.doesNotMatch(l + a + c, /kyoto/i);
});

test('interaction sounds are silent in every non-normal audio mode (ringing, calls, VoIP, screening)', () => {
  const f = read(main + 'core/design/AksaraFeedback.kt');
  assert.match(f, /val inCall = manager\.mode != AudioManager\.MODE_NORMAL/);
});

test('liquid selection: two edge springs stretch the one selection glass between slots, read in layout only', () => {
  const s = read(main + 'feature/chat/AksaraModeSegments.kt');
  assert.match(s, /launch\{span\.lead\.animateTo\(index,spring\(dampingRatio=\.78f,stiffness=if\(forward\) 360f else 900f\)\)\}/);
  assert.match(s, /launch\{span\.tail\.animateTo\(index\+1f,spring\(dampingRatio=\.78f,stiffness=if\(forward\) 900f else 360f\)\)\}/);
  assert.match(s, /if\(!animated\)\{span\.lead\.snapTo\(index\);span\.tail\.snapTo\(index\+1f\)/);
  assert.match(s, /internal fun Modifier\.liquidSpan\(span:LiquidSpan,vertical:Boolean,slots:Int\):Modifier=layout\{/);
  assert.doesNotMatch(s, /animateDpAsState/);
});
