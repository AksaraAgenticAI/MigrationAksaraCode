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
  // Regular app cards still use the original launch; category selection switches the grid directly.
  assert.match(deck,/val activate:\(\)->Unit=if\(selected==null\)launch\.open else \{\s*\{ if\(selected==false\)\{AksaraFeedback\.play\(context,AksaraSound\.SWITCH\);onClick\(\)\} \}/);
  assert.match(deck,/touch\?\.observer[\s\S]*\.aksaraMotionClick\(hapticFeedback=selected!=null,selected=selected,onClick=activate\)[\s\S]*touch\?\.tilt[\s\S]*touch\.spotlight/);
  const controls=read(main+'feature/chat/ReactiveControls.kt');
  assert.match(controls,/rememberTouchMotion\(enabled\)[\s\S]*AksaraSendGlyph\(enabled,sendTouch\?\.magnet/);
  assert.match(controls,/micTouch\?\.observer[\s\S]*VoiceHoldGesture[\s\S]*micTouch\?\.magnet/);
});

test('Fluidity 3 depth, text, usage and media stay bounded',()=>{
  const live=read(main+'feature/chat/LiveWallpaper.kt');
  assert.doesNotMatch(read(main+"feature/chat/ChatWallpaper.kt"),/Canvas|withFrameNanos|AksaraTilt/);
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
  // Light uses the original neutral pose; gesture pressure still feeds the kernel.
  assert.match(d, /liquidGlassBackdrop\(haze,lens,radiusPx,focusedScene=haze !== rawBackdrop,bevelLimitDp=bevelLimitDp\) \{[\s\S]*?lightX=0f[\s\S]*?press=touchPress\?\.value\?:0f,[\s\S]*?dispersion=interactive/);
  const adapter = read(main + 'core/design/LiquidGlassBackdrop.kt');
  assert.match(adapter, /graphicsLayer \{[\s\S]*?val input = motion\(\)[\s\S]*?renderEffect = lens.effect/);
});

test('decorative tilt is removed and neutral optical light remains',()=>{
  assert.equal(fs.existsSync(main+'core/design/AksaraTilt.kt'),false);
  const w=read(main+'feature/chat/ChatWallpaper.kt'), d=read(main+'core/design/AksaraDesign.kt');
  assert.doesNotMatch(w,/AksaraTilt|parallax|graphicsLayer|translationX/);
  assert.match(d,/lightX=0f,\s*lightY=1f/);
});

test('in-app wallpaper is a static source; live shader draw is system-only',()=>{
  const w=read(main+'feature/chat/ChatWallpaper.kt'), l=read(main+'feature/chat/LiveWallpaper.kt');
  assert.match(w,/StillWallpaper\(/);assert.match(w,/Image\(photo/);
  assert.doesNotMatch(w,/LiveShaderWallpaper|VideoWallpaper|Canvas|withFrameNanos/);
  assert.match(l,/drawRect\(brush,/);
  assert.match(read(main+'feature/chat/PhoneWallpaper.kt'),/LivePainter.load/);
});

test('retired video and its poster cannot be selected as wallpaper',()=>{
  const l=read(main+'feature/chat/LiveWallpaper.kt');
  assert.doesNotMatch(l,/MediaPlayer|TextureView|VideoWallpaperPlayer/);
  assert.equal(fs.existsSync(main+'core/design/VideoWallpaperImport.kt'),false);
  const a=read(main+'core/design/AksaraAppearance.kt');
  assert.match(a,/val file=controller.photo/);
  assert.doesNotMatch(a,/videoPoster/);
  assert.match(a,/base=="video"/);
  assert.doesNotMatch(read(main+"feature/chat/AksaraCustomize.kt"),/Saved Video Still|Import Video|videoPoster/);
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
  const order = ['uiLabel("Microphone Mode"', 'VoiceAudioDeviceSettings()', 'uiLabel("Revoke system speech fallback"', 'uiLabel("Captions"',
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
  const sensory = ['core/design/AksaraFeedback.kt', 'feature/chat/LiveWallpaper.kt']
    .map((p) => read(main + p)).join('\n');
  assert.doesNotMatch(sensory, /DynamicIsland|Dreaming|EpisodicMemory|UnifiedMemory|WordsOfWisdom|E5Small/);
});

test('protected glass (physics=false) never reads tilt, so tilting does not rebuild the Dynamic Island lens', () => {
  const d = read(main + 'core/design/AksaraDesign.kt');
  assert.match(d, /lightX=0f,\s*lightY=1f/);
});

test('static imported artwork uses a shared async decode, not an Activity-owned video player',()=>{
  const a=read(main+'core/design/AksaraAppearance.kt');
  assert.match(a,/produceState\(AksaraWallpaperPhoto\(\),controller,revision,wallpaper\)/);
  assert.match(a,/withContext\(Dispatchers.IO\)[\s\S]*BitmapFactory.decodeFile\(file.absolutePath,options\)/);
  assert.match(read(main+'feature/backup/BackupContent.kt'),/wallpaper-video.mp4[\s\S]*wallpaper-video.jpg/);
});

test('Android system wallpaper still has bounded frame pacing and decoded cache',()=>{
  const l=read(main+'feature/chat/LiveWallpaper.kt');
  assert.match(l,/LIVE_FRAME_NANOS = 30_000_000L/);
  assert.match(l,/LIVE_SWIFT_NANOS = 15_000_000L/);
  assert.match(l,/get\(\) = if \(scene.swift\) LIVE_SWIFT_NANOS else LIVE_FRAME_NANOS/);
  assert.match(l,/android.util.LruCache<Int, Bitmap>\(40 shl 20\)/);
  const c=read(main+'feature/chat/AksaraCustomize.kt');
  assert.match(c,/PhoneWallpaper.canOffer[\s\S]*PhoneWallpaper.offer/);
});

test('three static artworks remain; only actual system services keep live shader assets',()=>{
  const scenes=read(main+'feature/chat/LiveScenes.kt'),a=read(main+'core/design/AksaraAppearance.kt'),c=read(main+'feature/chat/AksaraCustomize.kt');
  const res='android-native/app/src/main/res/drawable-nodpi/';
  for(const id of ['when_the_rain_remembers','a_parliament_of_kittens','rose_in_the_mist']){
    assert.ok(c.includes('"'+id+'"'));assert.ok(fs.existsSync(res+id+'.webp'));
  }
  for(const id of ['a_parliament_of_kittens','rose_in_the_mist']) assert.ok(scenes.includes('"live:'+id+'" -> listOf(COMMON + '));
  for(const id of ['live_kittens_asleep','live_kittens_depth','live_kittens_rig','live_mist_leaves','live_mist_depth','live_grain'])assert.ok(fs.existsSync(res+id+'.webp'));
  for(const id of ['live_rain_city','live_rain_fog'])assert.equal(fs.existsSync(res+id+'.webp'),false);
  assert.doesNotMatch(scenes,/RainScene|uniform float time/);
  assert.match(a,/wallpaper=migratedWallpaperId\(prefs.getString\("wallpaper"/);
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

test('Main Chat uses one static wallpaper source while Liquid Glass still sees the same Haze source',()=>{
  const s=read(main+'feature/chat/AksaraScreen.kt');
  assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(workspaceBackdrop\)\)/);
  assert.doesNotMatch(s,/tilts=|moving=|LiquidTouchLayer|gravitySurface/);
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

test('Fluidity 3 navigation and static wallpaper source remain independent',()=>{
  const origin=read(main+'feature/chat/WorkspacePointerOrigin.kt');
  assert.match(origin,/PointerEventPass.Initial/);assert.doesNotMatch(origin,/consume\(/);
  const picker=read(main+'feature/chat/AksaraCustomize.kt');
  assert.match(picker,/val layoutDirection=LocalLayoutDirection.current[\s\S]*graphicsLayer \{[\s\S]*layoutDirection==LayoutDirection.Rtl/);
  assert.match(read('forge/visual-ci.sh'),/suites=\([\s\S]*InteractiveMotionTest feature\.chat\.ChatEdgeUiTest/);
});

test('integrated glass shares the current imported-photo ink decision and rebuilds only on palette change',()=>{
  const a=read(main+'core/design/AksaraAppearance.kt');
  const integrated=read(main+'core/design/IntegratedAppearance.kt');
  const look=read('android-native/integrations/look/src/main/java/my/aksara/look/AksaraLook.kt');
  assert.match(a,/wallpaperInkKey[\s\S]*photo.lastModified\(\)[\s\S]*photo.length\(\)/);
  assert.match(a,/wallpaper_luminance_key[\s\S]*wallpaperInkKey/);
  assert.match(a,/withContext\(Dispatchers.IO\)\{controller.sampleWallpaperLuminance\(wallpaper\)\}/);
  assert.match(a,/putString\("wallpaper_luminance_key",key\).putFloat\("wallpaper_luminance",sampled\)/);
  const snapshot=read(main+"core/design/AppearanceSnapshotProvider.kt");
  assert.match(snapshot,/val values=prefs.all/);
  assert.match(snapshot,/val luminance=cachedWallpaperLuminance\(values,wallpaper,photo\)/);
  assert.match(integrated,/darkGlassInk=snapshot.getBoolean\("darkGlassInk"\)/);
  assert.match(integrated,/wallpaperKey=wallpaperInkKey\(wallpaper,photo\)/);
  assert.match(look,/val changed = next.theme != current.theme \|\| next.darkGlassInk != current.darkGlassInk/);
  assert.match(look,/if\(changed \|\| next.wallpaperKey!=current.wallpaperKey \|\| next.wallpaperLuminanceKnown!=current.wallpaperLuminanceKnown\) current=next\s+return changed/);
});

test('native modules read actual host icon/text independently through a non-exported owner-only appearance snapshot',()=>{
 const manifest=read('android-native/app/src/main/AndroidManifest.xml');
 const snapshot=read(main+'core/design/AppearanceSnapshotProvider.kt');
 const a=read(main+'core/design/AksaraAppearance.kt');
 const integrated=read(main+'core/design/IntegratedAppearance.kt');
 const look=read('android-native/integrations/look/src/main/java/my/aksara/look/AksaraLook.kt');
 assert.match(manifest,/AppearanceSnapshotProvider[^>]*android:exported="false"/);
 assert.match(snapshot,/Binder.getCallingUid\(\)==Process.myUid\(\)/);
 assert.match(snapshot,/val values=prefs.all/);
 assert.match(snapshot,/storedAppearanceInk\(values,"accent","custom_font_ink"\)/);
 assert.match(snapshot,/storedAppearanceInk\(values,"icon","custom_icon_ink"\)/);
 assert.match(snapshot,/putInt\("textArgb",appearanceForegroundForTheme/);
 assert.match(snapshot,/putInt\("iconArgb",appearanceForegroundForTheme/);
 assert.doesNotMatch(snapshot,/\.edit\(|ChatStore|authToken|ApiKey/i);
 assert.match(integrated,/contentResolver.call[\s\S]*appearance[\s\S]*"snapshot"/);
 assert.match(integrated,/font=R.font.inter_variable,\s*headingFont=R.font.inter_variable/);
 assert.match(look,/next.textArgb != current.textArgb[\s\S]*next.iconArgb != current.iconArgb/);
 assert.match(look,/next.font != current.font[\s\S]*next.headingFont != current.headingFont/);
 assert.match(look,/staticWallpaperLuminance\(it\)/);
 assert.match(look,/if\(look.customTextInk\)look.textArgb else automatic[\s\S]*if\(look.customIconInk\)look.iconArgb else automatic/);
 assert.match(a,/my.aksara.look.staticWallpaperLuminance\(image\)/);
});

test('Mochy and Concat exposed ordinary labels and chrome resolve the actual shared roles; contextual art remains readable',()=>{
 const mochy=read('android-native/integrations/mochy/patches/0008-host-appearance.patch');
 const concat=read('android-native/integrations/concat/patches/0005-host-appearance.patch');
 for(const value of ['SectionLabelColor get() = LookTheme.ordinaryText','tint = com.mochyy.mochymusic.ui.theme.LookTheme.ordinaryIcon(Color.White)','onSurface=sheetText','onBackground=pageText','AksaraLook.textInkFor(base.surface)','AksaraLook.iconInkFor(base.surface)','MiniSkipWidth','hostResolved()'])assert.ok(mochy.includes(value),value);
 assert.match(mochy,/if\(my\.aksara\.look\.AksaraLook\.current\.font!=0\)return hostResolved\(\)/);
 assert.doesNotMatch(mochy,/^\+[^\n]*!my\.aksara\.look\.AksaraLook\.fixed[^\n]*return hostResolved/m);
 assert.match(mochy,/^\+\s*color = Color.White.copy\(alpha = 0.72f\)/m); // video scrim, not ordinary wallpaper
 assert.match(mochy,/^\+\s*color = Color.White.copy\(alpha = 0.75f\)/m); // community artwork
 for(const value of ['ConcatColors.pageText','ConcatColors.pageIcon','AksaraLook.textInkFor(page)','AksaraLook.iconInkFor(page)','settingsTextInk','settingsIconInk'])assert.ok(concat.includes(value),value);
 assert.doesNotMatch(concat,/^\+[ \t]*val fg = Color/m); // dark media timeline token remains independent
});

test('ordinary dashboard action icons use the icon role independently of the global font role',()=>{
 const mochy=read('android-native/integrations/mochy/patches/0009-search-icon-role.patch');
 const warden=read('android-native/integrations/warden/patches/0005-dashboard-icon-role.patch');
 const stream=read('android-native/integrations/newpipe/patches/0006-dashboard-icon-role.patch');
 const ink=read('android-native/integrations/newpipe/overlay/app/src/main/java/org/schabi/newpipe/aksara/AksaraNativeInk.kt');
 assert.match(mochy,/^\+\s*tint = LookTheme\.ordinaryIcon\(SearchColors\.Primary\)/m);
 assert.equal((mochy.match(/^\+\s*tint = LookTheme\.ordinaryIcon\(SearchColors\.Secondary\)/gm)||[]).length,4);
 assert.match(warden,/^\+\s*DashboardButton\(tint = Warden\.iconInk\)/m);
 assert.match(stream,/setIconTintList\(AksaraNativeInk\.dashboardIconTint\(toolbarLayoutBinding\.toolbar\.getContext\(\)\)\)/);
 assert.match(ink,/fun dashboardIconTint\(context: Context\): ColorStateList = ColorStateList\.valueOf\(iconInk\(context\)\)/);
});

test('NewPipe Ivory themes use resource-backed foreground ink for Material NavigationView',()=>{
 const xml=read('android-native/integrations/newpipe/overlay/app/src/main/res/values/aksara.xml');
 assert.match(xml,/<color name="aksara_ivory_ink">#000000<\/color>/);
 for(const name of ['GlassThemeIvory','GlassSettingsThemeIvory','GlassDialogThemeIvory','GlassDialogMinWidthThemeIvory','AksaraAlert.GlassIvory']){
   const start=xml.indexOf('<style name="'+name+'"');
   assert.ok(start>=0,name);
   const style=xml.slice(start,xml.indexOf('</style>',start));
   for(const attr of ['android:textColorPrimary','android:textColorSecondary','colorAccent'])
     assert.ok(style.includes('<item name="'+attr+'">@color/aksara_ivory_ink</item>'),name+' '+attr);
   assert.doesNotMatch(style,/<item name="android:textColorSecondary">#/);
 }
});
