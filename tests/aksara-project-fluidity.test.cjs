"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"..");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
const cortex="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Ocean is the original packaged image",()=>{
  const a=fs.readFileSync(path.join(root,"android-native/aksara_ocean.jpg"));
  const b=fs.readFileSync(path.join(root,"android-native/app/src/main/res/drawable-nodpi/aksara_ocean.jpg"));
  assert.deepEqual(a,b);
  assert.match(read(main+"feature/chat/ChatWallpaper.kt"),/if\(ocean\)/);
});
test("optical shader preserves one material across IME states",()=>{
  const d=read(main+"core/design/AksaraDesign.kt"),f=read(main+"core/design/AksaraFluidity.kt");
  assert.match(f,/createRuntimeShaderEffect/);
  assert.match(f,/backdrop.eval\(samplePoint\)/);
  assert.match(d,/val useShader = optical && AksaraThemeState\.isDefault && LocalWorkspaceOpticsReady\.current && android\.os\.Build\.VERSION\.SDK_INT >= 33/);
  assert.match(d,/val opticalShape=shape[\s\S]*?this\.shape=opticalShape;clip=true/);
  assert.doesNotMatch(f,/color\.rgb \*= half\(1\.0\)-shade/);
  assert.match(d,/ime -> 2.dp/);
  assert.match(d,/optical && AksaraThemeState\.isDefault -> AksaraGlassTokens\.wallpaperOpticalBlur[\s\S]*?ime -> 2\.dp[\s\S]*?optical -> 6\.dp/);
  assert.match(d,/val wallpaperOpticalBlur = 1\.dp/);
  assert.match(d,/val wallpaperOpticalTint get\(\) = Color\(0x140A1722\)/);
  assert.doesNotMatch(d,/!useShader && optical|if\(useShader\).*Tint/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/LocalAksaraMotionLocked provides false/);
  assert.match(read(main+"feature/chat/AksaraOverlay.kt"),/Sebarang akses pengubahsuaian oleh Agentic A.I. adalah DISEKAT SEPENUHNYA/);
});
test("shared Markdown and code controls remain selectable",()=>{
  const m=read(main+"core/design/FluidityMarkdown.kt");
  for(const token of ["Dispatchers.Default","conflate()","setParsedMarkdown","horizontalScroll","CortexClipboardHistory.copy","SelectionContainer","FluidityTypography.mono"])assert.ok(m.includes(token));
  assert.match(read(cortex+"CortexNativeAgentPanel.kt"),/FluidityMarkdown\(value,size=15f/);
});
test("agent header minimal and logs in settings, evidence remains independent",()=>{
  const a=read(cortex+"CortexNativeAgentPanel.kt");
  assert.match(a,/Text\(cortexEngineName\(slot\)/);assert.match(a,/AgentLine\(uiLabel\("Route","Laluan"\)/);assert.match(a,/Adaptive Router/);
  assert.doesNotMatch(a,/Agentic Coding Agent|Autonomous Intelligence Agent/);
  assert.ok(a.indexOf("if(!showSettings)return@content")<a.indexOf('"Hide Logs"'));
  assert.ok(a.indexOf("s.toolEvidence.forEach")<a.indexOf("if(!showSettings)return@content"));
  assert.match(a,/Jump to latest/);
});
test("terminal coalesces redraw only, retains session checks",()=>{
  const t=read(cortex+"CortexPreviewScreen.kt");
  assert.match(t,/view.postOnAnimation/);
  assert.match(t,/terminal === view && view.currentSession === session/);
  assert.match(t,/imePadding\(\)/);
  assert.doesNotMatch(t,/CortexTriNode\(slot,health/);
});

test("predictive back commits only on completed flow and honours motion policy",()=>{
 const f=read(main+"core/design/FluidityInteraction.kt");
 assert.match(f,/PredictiveBackHandler/);
 assert.match(f,/events\.collect[\s\S]*latestBack\(\)[\s\S]*finally/);
 assert.match(f,/BackHandler\(enabled=enabled\)/);
 assert.match(read(main+"feature/chat/AksaraScreen.kt"),/animated=fluidity&&aksaraMotionAllowed\(\)/);
 assert.match(read(main+"feature/chat/AksaraGlassModal.kt"),/fluidityBackTransform\(\)/);
});
test("refresh hint defers to Android and is scoped to active foreground work",()=>{
 const f=read(main+"core/design/FluidityInteraction.kt");
 assert.match(f,/Build.VERSION.SDK_INT>=35/);
 assert.match(f,/REQUESTED_FRAME_RATE_CATEGORY_HIGH/);
 assert.match(f,/onDispose[\s\S]*REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE/);
 assert.match(read(main+"feature/chat/AksaraScreen.kt"),/FluidityRefreshHint\(active=!overlayVisible/);
});
test("optical lens follows rounded geometry and Markdown segmentation runs off main",()=>{
 assert.match(read(main+"core/design/AksaraFluidity.kt"),/uniform float corner/);
 assert.match(read(main+"core/design/AksaraFluidity.kt"),/length\(outside\)/);
 assert.match(read(main+"core/design/FluidityMarkdown.kt"),/withContext\(Dispatchers.Default\)\{markdownSegments\(source\)\}/);
});
test("Hermes diagnostics report evidence and do not invent per-stage timings",()=>{
 const a=read(cortex+"CortexNativeAgentPanel.kt");
 assert.match(a,/Python · reported/);
 assert.match(a,/stage timings are not reported separately/);
 assert.match(a,/reportedPython \?: uiLabel\("Not reported","Tidak dilaporkan"\)/);
});

test("physical lens: real scene sampling, rim-only dispersion, white tilt specular and bounded adaptive luminance",()=>{
 // Owner-approved 2026-12-21 (UX Evolution): specular, touch, dispersion and adaptive luminance replace the
 // earlier pass-through lens. The scene is still sampled, never replaced by a decorative gradient.
 const lens=read(main+"core/design/AksaraFluidity.kt");
 const shader=lens.split('const val SOURCE = """')[1].split('"""')[0];
 assert.match(shader,/half4 scene = backdrop\.eval\(samplePoint\);/);
 assert.match(shader,/return scene;/);
 // Spectral separation only inside the rim bevel, and only for red/blue sample offsets of a few percent.
 assert.match(shader,/if \(physics > 0\.5 && bevel > 0\.002\) \{[\s\S]*?bend\*1\.035[\s\S]*?bend\*0\.965[\s\S]*?\}/);
 // Specular is neutral white light (no tinted glow) and premultiplied-safe.
 assert.match(shader,/scene\.rgb = min\(scene\.rgb \+ half3\(sheen\)\*scene\.a, half3\(scene\.a\)\)/);
 assert.match(shader,/dot\(normal, -normalize\(light/);
 // Adaptive luminance compresses only bright regions, by at most 20%.
 assert.match(shader,/half\(0\.05\*physics\)\*smoothstep\(half\(0\.6\),half\(1\.0\),luminance\)/);
 assert.doesNotMatch(shader,/\bglare\b|neon|gold|purple/i);
 assert.match(read(main+"feature/chat/AksaraScreen.kt"),/role=LiquidGlassRole.Content/);
});

test("V3 shares scene without recursively recording tinted glass and differentiates content from controls",()=>{
 const d=read(main+"core/design/AksaraDesign.kt"),s=read(main+"feature/chat/AksaraScreen.kt"),m=read(main+"feature/chat/AksaraGlassModal.kt"),l=read(main+"feature/library/LibraryContent.kt");
 assert.match(d,/enum class LiquidGlassRole/);
 assert.match(d,/if\(depth == 0\) LiquidGlassRole.Floating else LiquidGlassRole.Row/);
 assert.doesNotMatch(d,/hazeSource\(surfaceBackdrop\)/);
 assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(workspaceBackdrop\),ocean=true\)/);
 assert.ok(s.indexOf('ChatWallpaper(Modifier.fillMaxSize().hazeSource(workspaceBackdrop)')<s.indexOf('workspaceState.SaveableStateProvider(page)'));
 assert.match(s,/if\(rootBackdrop==null\) ChatWallpaper/);
 assert.match(m,/LocalBackdrop provides haze/);
 assert.match(m,/role = LiquidGlassRole.Modal/);
 assert.match(d,/optical && accent == null/);
 assert.match(l,/role=LiquidGlassRole.Row,border=Color.Transparent/);
});

test("Modal focus is separate from the foreground source and survives dismissal",()=>{
 const d=read(main+"core/design/AksaraDesign.kt"),m=read(main+"core/design/AksaraMotion.kt"),s=read(main+"feature/chat/AksaraScreen.kt");
 assert.match(d,/fun AksaraModalFocusLayer\(/);
 assert.match(m,/fun aksaraModalFocusProgress\(active:Boolean\)/);
 assert.match(s,/val focusVisible=overlay!=null \|\| modalFocus>\.001f/);
 assert.match(s,/AksaraModalFocusLayer\(scene,modalFocus,Modifier.fillMaxSize\(\)\)/);
 const focus=s.indexOf('AksaraModalFocusLayer(scene,modalFocus');
 const modal=s.indexOf('if(overlay!=null) CompositionLocalProvider(LocalBackdrop provides scene',focus);
 assert.ok(focus>=0 && modal>focus);
 // Attachment and Voice & Audio now share the same wallpaper-focus modal owner.
 const attachment=s.indexOf('if(overlay=="attachments") AttachmentsPopover',modal);
 const voice=s.indexOf('else if(overlay=="voice-menu") VoicePopover',modal);
 assert.ok(attachment>modal && voice>attachment);
 assert.equal((s.match(/AttachmentsPopover\(onDismiss=/g)||[]).length,1);
 assert.equal((s.match(/VoicePopover\(onDismiss=/g)||[]).length,1);
 assert.doesNotMatch(s,/if\(overlay!=null && overlay !in setOf\("attachments","voice-menu"\)\)/);
 const island=s.indexOf('AksaraModalFocusLayer(islandScene,islandFocus');
 assert.ok(island>=0 && s.indexOf('if(islandOpen) CompositionLocalProvider')>island);
});

test("glass optics are independent of optional motion resource pressure",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt");
  const g=read(main+"feature/chat/NativeResourceGovernor.kt");
  const c=read(cortex+"CortexPreviewScreen.kt");
  assert.match(s,/val renderBudget=!keyboardOpen/);
  assert.doesNotMatch(s,/val renderBudget=motionBudget|delay\(2500\)/);
  assert.match(s,/permitted=currentPage==chatPage \|\| \(motionBudget && renderBudget\)/);
  assert.match(s,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.doesNotMatch(s,/LocalWorkspaceOpticsReady provides[^\n]*renderBudget/);
  assert.match(s,/observeExtraWork\(context\)\.collect/);
  assert.match(c,/observeExtraWork\(context\)\.collect/);
  assert.doesNotMatch(c,/delay\(2500\)/);
  for(const token of ["ACTION_BATTERY_CHANGED","ACTION_POWER_SAVE_MODE_CHANGED","addThermalStatusListener","registerComponentCallbacks","awaitClose","unregisterReceiver","removeThermalStatusListener","unregisterComponentCallbacks","distinctUntilChanged()"])assert.ok(g.includes(token),token);
  assert.match(g,/heavyWorkBatteryWarning\(context\)/);
});

test("resource observers share one lifecycle and preserve fresh admission",()=>{
 const g=read(main+"feature/chat/NativeResourceGovernor.kt");
 assert.match(g,/sharedExtraWork\?\.let \{ return it \}/);
 assert.match(g,/SharingStarted\.WhileSubscribed\(stopTimeoutMillis=0,replayExpirationMillis=0\)/);
 assert.match(g,/replay=1\)\.also \{ sharedExtraWork=it \}/);
 assert.equal((g.match(/callbackFlow<Unit>/g)||[]).length,1);
});


test("chat IME uses one tail-follow owner and reader-scoped optical state",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),d=read(main+"core/design/AksaraDesign.kt"),f=read(main+"core/design/AksaraFluidity.kt");
  assert.match(f,/LocalFluidityIme = compositionLocalOf/);
  assert.match(d,/val ime = material == LiquidGlassRole.Floating && LocalFluidityIme.current/);
  assert.match(d,/material == LiquidGlassRole.Bubble -> AksaraGlassTokens.bubbleBlur/);
  assert.match(d,/val samplingClip=if\(material==LiquidGlassRole.Bubble\)Modifier else Modifier.clip\(shape\)/);
  // No elevation shadow under translucent glass (post-build #754 edge audit).
  assert.match(d,/Box\(modifier\.clip\(shape\)\.then\(edge\)\.then\(touchInput\)\)/);
  assert.doesNotMatch(d,/Modifier\.shadow\(/);
  assert.match(s,/val chatImeTargetInsets=WindowInsets.imeAnimationTarget/);
  assert.equal((s.match(/LaunchedEffect\(list, chatImeInsets/g)||[]).length,1);
  assert.match(s,/settledImeBottom\(chatImeInsets.getBottom\(imeDensity\),chatImeTargetInsets.getBottom\(imeDensity\)\)/);
  assert.match(s,/if\(!following\|\|settled==null\)return@collectLatest/);
  assert.match(s,/if\(overflow>0\)list.scrollBy\(overflow.toFloat\(\)\)/);
  assert.doesNotMatch(s,/thinkingAnchorBottom|thinkingRootTop/);
});

test("welcome footer spacing preserves typography and Message preview uses owner-approved type",()=>{
 const s=read(main+"feature/chat/AksaraScreen.kt"),h=read(main+"feature/chat/AksaraSearchHub.kt");
 const footer=s.slice(s.indexOf('testTagCompat("thinking-suggestion-row")'),s.indexOf("val quoteContinuation="));
 assert.match(footer,/val fit=\(available\/total.coerceAtLeast\(1\)\).coerceIn\(\.35f,1f\)/);
 assert.match(footer,/\.coerceIn\(0.dp,16.dp\)/);
 assert.match(footer,/Arrangement.spacedBy\(itemGap,Alignment.CenterHorizontally\)/);
 assert.match(footer,/Arrangement.spacedBy\(4.dp\)/);
 assert.match(footer,/AksaraText\(title,size=11.5f\*fit,line=16.1f\*fit,weight=500/);
 assert.match(footer,/Triple\("Beyond the Code"[\s\S]*Triple\("Words of Wisdom"[\s\S]*Triple\("Puisi Gaya Bebas"/);
 assert.match(h,/plainMessagePreview\(session.title\), size = 12f, weight = 650/);
 assert.match(h,/plainMessagePreview\(session.messages.lastOrNull\(\)\?\.text.orEmpty\(\)\).take\(65\),\s*size = 12f, line = 16.8f, weight = 550,\s*color = AksaraColors.muted/);
});

test("appearance preview reuses the idle composer and current navigation labels",()=>{
 const c=read(main+"feature/chat/AksaraCustomize.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),q=read(main+"feature/chat/AksaraSearchHub.kt"),h=read(main+"feature/chat/AksaraHub.kt"),o=read(main+"feature/chat/AksaraOverlay.kt"),x=read(cortex+"CortexPreviewScreen.kt");
 const preview=c.slice(c.indexOf("fun AppearancePreview()"),c.indexOf("fun ColorEditor("));
 assert.match(preview,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(previewBackdrop\)/);
 assert.match(preview,/AdaptiveComposerLayout\(draft=""/);
 assert.match(preview,/AksaraIcon\("attachment-plus"[\s\S]*AksaraComposerPlaceholder\(uiLabel\("Ask Aksara Anything\.\.\."[\s\S]*AksaraIcon\("mic"/);
 assert.doesNotMatch(preview,/Adaptive AI|BasicTextField|ComposerVoiceButton/);
 assert.match(s,/AksaraSettingsRow\(uiLabel\("About","Tentang"\),"info"/);
 assert.match(q,/Triple\("About","info","settings:Tentang Aksara"\)/);
 assert.match(x,/AksaraSettingsRow\(uiLabel\("About","Tentang"\),"info"/);
 assert.match(x,/else if\(title=="About Cortex"\)uiLabel\("About","Tentang"\)/);
 assert.match(h,/HubDestination\("Literature"[^\n]*"literary-notice"\)/);
 assert.match(o,/"library"->"Library"/);
});
