const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const main = 'android-native/app/src/main/java/my/aksara/nativeapp/';
const read = (p) => fs.readFileSync(p, 'utf8');

test('Fluidity 3 observers leave input and accessibility activation to the original controls',()=>{
  const motion=read(main+'core/design/InteractiveMotion.kt');
  assert.match(motion,/!aksaraMotionAllowed\(\) \|\| !enabled/);
  assert.match(motion,/PointerEventPass.Initial[\s\S]*PointerEventPass.Final/);
  assert.match(motion,/change.isConsumed[\s\S]*finally \{ press\(false,releaseSpeed\) \}/);
  assert.doesNotMatch(motion,/\.consume\(|\.clickable\(|detectTapGestures|rememberInfiniteTransition/);
  const deck=read(main+'feature/dashboard/DashboardPanel.kt');
  assert.match(deck,/touch\?\.observer[\s\S]*onClick=launch.open[\s\S]*touch\?\.tilt[\s\S]*touch.spotlight/);
  const controls=read(main+'feature/chat/ReactiveControls.kt');
  assert.match(controls,/rememberTouchMotion\(enabled\)[\s\S]*AksaraSendGlyph\(enabled,sendTouch\?\.magnet/);
  assert.match(controls,/micTouch\?\.observer[\s\S]*VoiceHoldGesture[\s\S]*micTouch\?\.magnet/);
});

test('Fluidity 3 depth, text, usage and media stay bounded',()=>{
  const live=read(main+'feature/chat/LiveWallpaper.kt');
  assert.match(live,/depth=moving && aksaraMotionAllowed\(\)/);
  assert.match(live,/scene.paint[\s\S]*between\(\)[\s\S]*translate\(leanX[\s\S]*details\(images\)/);
  assert.match(read(main+'feature/chat/AksaraScreen.kt'),/!animateMessage -> Modifier\s+message.model=="local-philosophy-quote" && !message.incomplete -> Modifier.reflectionReveal/);
  const usage=read(main+'feature/chat/IlmuUsageContent.kt');
  assert.match(usage,/left==0\) left else count.value.roundToInt\(\).coerceIn\(1,100\)/);
  assert.match(usage,/contentDescription=IlmuUsage.leftLabel\(left\)/);
  assert.match(read(main+'feature/chat/WorkspaceIslandMedia.kt'),/aksaraMotionAllowed\(\) && media.playing[\s\S]*basicMarquee\(iterations=2/);
});

test('Fluidity 3 wallpaper browsing keeps preview separate from selection',()=>{
  const source=read(main+'feature/chat/AksaraCustomize.kt');
  assert.match(source,/if\(options.size>1 && aksaraMotionAllowed\(\)\)[\s\S]*options.chunked\(2\)/);
  const stack=source.slice(source.indexOf('private fun WallpaperStack'),source.indexOf('private fun WallpaperCard'));
  assert.match(stack,/HorizontalPager[\s\S]*currentPageOffsetFraction[\s\S]*LayoutDirection.Rtl[\s\S]*onChoose\(id\)/);
  assert.doesNotMatch(stack,/controller.wallpaper\(|LiveShaderWallpaper|LaunchedEffect|VideoWallpaper\(/);
});

test('touch-responsive glass observes on the Initial pass and never consumes gestures', () => {
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /awaitFirstDown\(requireUnconsumed = false, pass = PointerEventPass\.Initial\)/);
  assert.match(d, /waitForUpOrCancellation\(PointerEventPass\.Initial\)/);
  const block = d.slice(d.indexOf('val touchInput'), d.indexOf('} else Modifier', d.indexOf('val touchInput')));
  assert.doesNotMatch(block, /consume\(/);
  // Tilt and press are read in the layer block only, not in composition.
  assert.match(d, /liquidGlassBackdrop\(haze,lens,radiusPx,focusedScene=haze !== rawBackdrop,bevelLimitDp=bevelLimitDp\) \{[\s\S]*?lightX=if\(interactive\) AksaraTilt\.x\*\.9f[\s\S]*?press=touchPress\?\.value\?:0f,[\s\S]*?dispersion=interactive/);
  const adapter = read(main + 'core/design/LiquidGlassBackdrop.kt');
  assert.match(adapter, /graphicsLayer \{[\s\S]*?val input = motion\(\)[\s\S]*?renderEffect = lens.effect/);
});

test('tilt uses sensor fusion with lifecycle-bounded registration and a still fallback', () => {
  const t = read(main + 'core/design/AksaraTilt.kt');
  assert.match(t, /TYPE_GAME_ROTATION_VECTOR\) \?: sensors\.getDefaultSensor\(Sensor\.TYPE_ACCELEROMETER\) \?: return/);
  assert.match(t, /isAtLeast\(Lifecycle\.State\.RESUMED\) && aksaraAnimationsWanted\(context\)/);
  assert.match(t, /unregisterListener\(listener\)/);
  const w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(w, /val parallax=AksaraThemeState\.isDefault&&aksaraMotionAllowed\(\)/);
});

test('live wallpapers render in Compose (sampled by the Haze source) and pause with the lifecycle', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  assert.match(l, /repeatOnLifecycle\(Lifecycle\.State\.RESUMED\)/);
  assert.match(l, /drawRect\(brush, /);
  assert.doesNotMatch(l, /purple|gold|neon/i);
  const w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(w, /ChatWallpaperContent\(Modifier\.fillMaxSize\(\)\.then\(depth\),moving\)/);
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

test('the Dynamic Island shares the glass but stays still: no tilt, touch or dispersion on its surface', () => {
  const n = read(main + 'feature/chat/AksaraWorkspaceNavigation.kt');
  assert.match(n, /testTag="dynamic-island-surface"\}[^\n]*role=LiquidGlassRole\.Floating,border=Color\.Transparent,\s*\/\/[^\n]*\n\s*physics=false\)/);
  const f = read('android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt');
  assert.match(f, /if \(dispersion > 0\.5 && bevel > 0\.03\)/);
  assert.match(f, /float pressure = touch.z \* exp/);
  assert.match(f, /setFloatUniform\("touch", motion\.touchX, motion\.touchY, motion\.press\.coerceIn\(0f, 1f\)\)/);
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /val interactive = optical && physics/);
  assert.match(d, /val touchPress = if\(useShader && interactive\)/);
  assert.match(d, /press=touchPress\?\.value\?:0f,[\s\S]*?dispersion=interactive/);
});

test('protected domains are untouched by the sensory work', () => {
  const sensory = ['core/design/AksaraFeedback.kt', 'core/design/AksaraTilt.kt', 'feature/chat/LiveWallpaper.kt', 'core/design/VideoWallpaperImport.kt']
    .map((p) => read(main + p)).join('\n');
  assert.doesNotMatch(sensory, /DynamicIsland|Dreaming|EpisodicMemory|UnifiedMemory|WordsOfWisdom|E5Small/);
});

test('protected glass (physics=false) never reads tilt, so tilting does not rebuild the Dynamic Island lens', () => {
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /lightX=if\(interactive\) AksaraTilt\.x\*\.9f else 0f,\s*lightY=if\(interactive\) 1f-AksaraTilt\.y\*\.5f else 1f/);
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

test('live wallpapers: list thumbnails are still frames, frames capped at 30 fps and at 60 for swift movements, artwork decoded once and shared', () => {
  const l = read(main + 'feature/chat/LiveWallpaper.kt');
  // A live wallpaper is offered as a still picture of its own, decoded at the size of its card.
  assert.match(read(main + 'feature/chat/AksaraCustomize.kt'), /LIVING->liveWallpaperOptions[\s\S]*WallpaperCard\(id,title[\s\S]*WallpaperPicture\(id,controller\)/);
  assert.match(l, /!animate\) \{ StillWallpaper\(id, modifier\); return \}/);
  assert.match(l, /LIVE_FRAME_NANOS = 30_000_000L/);
  assert.match(l, /LIVE_SWIFT_NANOS = 15_000_000L/);
  assert.match(l, /get\(\) = if \(scene\.swift\) LIVE_SWIFT_NANOS else LIVE_FRAME_NANOS/);
  assert.match(l, /android\.util\.LruCache<Int, Bitmap>\(40 shl 20\)/);
});

test('all three packaged wallpapers have still and living versions', () => {
  const read2 = f => read(main + f);
  const scenes = read2('feature/chat/LiveScenes.kt'), a = read2('core/design/AksaraAppearance.kt'), c = read2('feature/chat/AksaraCustomize.kt');
  const res = 'android-native/app/src/main/res/drawable-nodpi/';
  for (const [id, title, maps] of [
    ['when_the_rain_remembers', 'When the Rain Remembers', ['live_rain_city', 'live_rain_fog']],
    ['a_parliament_of_kittens', 'A Parliament of Kittens', ['live_kittens_asleep', 'live_kittens_depth', 'live_kittens_rig']],
    ['rose_in_the_mist', 'Rose in the Mist', ['live_mist_leaves', 'live_mist_depth']]]) {
    assert.ok(c.includes(`"${id}" to "${title}"`) && c.includes(`"live:${id}" to "${title}"`), id);
    assert.ok(scenes.includes(`"live:${id}" -> listOf(COMMON + `), id);
    for (const file of [id, 'live_grain', ...maps]) assert.ok(fs.existsSync(res + file + '.webp'), file);
  }
  for (const gone of ['aksara_ocean', 'the_art_of_returning', 'veil_of_clouds', 'behind_the_rose_wall', 'moonlight_farewell', 'nostalgic_horizon', 'the_apothecarys_rose', 'the_creation_of_cat']) {
    assert.ok(!fs.existsSync(res + gone + '.jpg'), gone);
    assert.ok(!(c + read2('feature/chat/ChatWallpaper.kt')).includes(gone), gone);
  }
  // Saved preferences are migrated, not silently reset.
  assert.match(a, /wallpaper=migratedWallpaperId\(prefs\.getString\("wallpaper"/);
  // Time never enters the shader: cycles are wrapped in double precision before it, so motion does not jump or coarsen.
  assert.doesNotMatch(scenes, /uniform float time/);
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

test('only Main Chat tilts, and the living wallpaper rests behind whole pages', () => {
  const s = read(main + 'feature/chat/AksaraScreen.kt'), w = read(main + 'feature/chat/ChatWallpaper.kt');
  assert.match(s, /ChatWallpaper\([^\n]+tilts=!sceneCovered,moving=!sceneCovered\)/);
  assert.match(w, /tilts:Boolean=false,moving:Boolean=true/);
  assert.match(read(main + 'feature/chat/LiveWallpaper.kt'), /if \(!moving\) return@LaunchedEffect/);
});

test('Rose uses diffuse mist and both kitten passes share the baked rig', () => {
  const src = read(main + 'feature/chat/LiveScenes.kt');
  const mist = src.slice(src.indexOf('private const val MIST ='), src.indexOf('fun source(id: String)'));
  assert.doesNotMatch(mist, /uniform float4 rays|float2 lamp|atan\(lamp|smoothstep\(1700\.0, 200\.0/);
  assert.match(mist, /scattered = max\(c,/);
  assert.match(src, /BODY \+ HEAD, COMMON \+ LIGHT \+ BODY \+ EYES/);
  assert.match(src, /rig\.eval\(uv\)/);
  assert.match(read(main + 'feature/chat/LiveWallpaper.kt'), /LiveMap\("rig", R.drawable.live_kittens_rig, data = true\)/);
});

test('Fluidity 3 live scenes use one frame source and rain stays aligned to the finger',()=>{
  const wall=read(main+'feature/chat/ChatWallpaper.kt');
  const live=read(main+'feature/chat/LiveWallpaper.kt');
  const rain=read(main+'feature/chat/RainScene.kt');
  assert.match(wall,/parallax && requested !in liveWallpaperIds/);
  assert.match(live,/Snapshot\.withoutReadObservation \{ Offset\(AksaraTilt\.x,AksaraTilt\.y\) \}/);
  assert.match(rain,/current.renderedAt != seconds[\s\S]*field\.advance\(seconds, contact, leanX\.coerceIn[\s\S]*current.renderedAt = seconds/);
  assert.match(rain,/float2 q = .*\*1\.035\)\+art\*\.5\s*- cityLean\*art\*\.009/);
  assert.match(rain,/float2 pixel = p\/size\*fieldSize/);
  assert.doesNotMatch(rain,/float2 pixel =[^;]*cityLean/);
  const picker=read(main+'feature/chat/AksaraCustomize.kt');
  assert.match(picker,/val layoutDirection=LocalLayoutDirection\.current[\s\S]*graphicsLayer \{[\s\S]*layoutDirection==LayoutDirection\.Rtl/);
  const forge=read('forge/visual-ci.sh');
  assert.match(forge,/suites=\([\s\S]*InteractiveMotionTest feature\.chat\.ChatEdgeUiTest/);
});
