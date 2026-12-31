"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"..");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
const cortex="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("optical shader preserves one material across IME states",()=>{
  const d=read(main+"core/design/AksaraDesign.kt"),f=read(main+"core/design/AksaraFluidity.kt");
  const k=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt"),a=read(main+"core/design/LiquidGlassBackdrop.kt");
  assert.match(k,/createRuntimeShaderEffect/);
  assert.match(k,/backdrop.eval\(bounded\(p \+ d\)\)/);
  assert.match(d,/val wantsShader = samplesBackdrop && !windowGlass && AksaraThemeState\.isDefault && LocalWorkspaceOpticsReady\.current && android\.os\.Build\.VERSION\.SDK_INT >= 33/);
  assert.match(d,/Box\(modifier\.clip\(shape\)\.then\(edge\)\.then\(touchInput\)\)/);
  assert.match(d,/if\(lens != null\)[\s\S]*?liquidGlassBackdrop\(haze,lens,radiusPx,focusedScene=haze !== rawBackdrop,bevelLimitDp=bevelLimitDp\)[\s\S]*?else \{[\s\S]*?hazeBlur/);
  assert.match(a,/child\.place\(-pad\.left, -pad\.top\)/);
  for(const axis of ["minIntrinsicWidth","maxIntrinsicWidth","minIntrinsicHeight","maxIntrinsicHeight"])
    assert.match(a,new RegExp("override fun IntrinsicMeasureScope\\."+axis+"[^\\n]*= 0"));
  assert.doesNotMatch(a,/constraints\.maxWidth|constraints\.maxHeight/);
  assert.match(a,/val w = constraints.minWidth[\s\S]*?val h = constraints.minHeight/);
  assert.match(a,/Geometry\(w,h,radiusPx,density,[\s\S]*?size\.width,size\.height,pad\.left\.toFloat\(\),pad\.top\.toFloat\(\),bevelLimitDp\)/);
  assert.match(a,/HazeSampling\.FullResolution/);
  assert.match(a,/drawInput\(\)/);
  assert.doesNotMatch(a,/hazeBlur/);
  assert.doesNotMatch(k,/color\.rgb \*= half\(1\.0\)-shade/);
  assert.match(d,/ime -> 2.dp/);
  assert.match(d,/optical && AksaraThemeState\.isDefault -> AksaraGlassTokens\.wallpaperOpticalBlur[\s\S]*?ime -> 2\.dp[\s\S]*?optical -> 6\.dp/);
  assert.match(d,/val wallpaperOpticalBlur = 3\.dp/);
  // Liquid Glass 2.0: no tint under the lens; where Android has no lens, light instead of shade (owner, 2026-12-26: nothing is darkened).
  assert.match(d,/val wallpaperOpticalTint get\(\) = opticalTint\(android\.os\.Build\.VERSION\.SDK_INT >= 33\)/);
  assert.match(d,/fun opticalTint\(lens:Boolean\) = if\(lens\) Color\.Transparent else Color\(0x14FFFFFF\)/);
  assert.doesNotMatch(d,/!useShader && optical|if\(useShader\).*Tint/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/LocalAksaraMotionLocked provides false/);
});
test("shared Markdown and code controls remain selectable",()=>{
  const m=read(main+"core/design/FluidityMarkdown.kt");
  for(const token of ["Dispatchers.Default","conflate()","setParsedMarkdown","horizontalScroll","CortexClipboardHistory.copy","SelectionContainer","FluidityTypography.mono"])assert.ok(m.includes(token));
  assert.match(read(cortex+"CortexNativeAgentPanel.kt"),/FluidityMarkdown\(value,size=15f/);
});
test("agent header minimal and logs in settings, evidence remains independent",()=>{
  const a=read(cortex+"CortexNativeAgentPanel.kt");
  assert.match(a,/Text\(cortexEngineName\(slot\)/);assert.match(a,/AgentLine\(uiLabel\("Route","Laluan"\)/);
  assert.doesNotMatch(a,/Agentic Coding Agent|Autonomous Intelligence Agent/);
  assert.ok(a.indexOf("if(!showSettings)return@content")<a.indexOf('"Hide Logs"'));
  assert.ok(a.indexOf("s.toolEvidence.forEach")<a.indexOf("if(!showSettings)return@content"));
  assert.match(a,/JumpToLatest\(Modifier\.align\(Alignment\.BottomCenter\)/);
});
test("terminal coalesces redraw only, retains session checks",()=>{
  const t=require("./lib/ui-source.cjs").cortexWorkspace();
  assert.match(t,/view.postOnAnimation/);
  assert.match(t,/terminal === view && view.currentSession === session/);
  assert.match(t,/imePadding\(\)/);
  assert.doesNotMatch(t,/CortexTriNode\(slot,health/);
});

test("predictive back commits only on completed flow and honours motion policy",()=>{
 const f=read(main+"core/design/FluidityInteraction.kt");
 assert.match(f,/PredictiveBackHandler/);
 assert.match(f,/events\.collect[\s\S]*latestBack\(\)[\s\S]*finally/);
 assert.match(f,/val acceptsBack=enabled && LocalFluidPage.current\?\.live!=false/);
 assert.match(f,/BackHandler\(enabled=acceptsBack\)/);
 assert.match(f,/PredictiveBackHandler\(enabled=acceptsBack\)/);
 assert.match(f,/if\(!latestAcceptsBack\)return@PredictiveBackHandler/);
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
 assert.match(read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt"),/uniform float corner/);
 assert.match(read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt"),/length\(outside\)/);
 const markdown=read(main+"core/design/FluidityMarkdown.kt");
 assert.match(markdown,/val segments=remember \{ MarkdownSegmentsCursor\(\) \}/);
 assert.match(markdown,/withContext\(Dispatchers.Default\)\{segments.markdownSegments\(source\)\}/);
 assert.match(markdown,/withContext\(Dispatchers.Default\)\{cursor.split\(source\)/);
});
test("physical lens: real scene sampling, rim-only dispersion and scene-toned shoulder",()=>{
 // Owner-approved 2026-12-21 (UX Evolution): specular, touch and dispersion replace the
 // earlier pass-through lens. The scene is still sampled, never replaced by a decorative gradient.
 const lens=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt");
 const shader=lens.split('const val SOURCE = """')[1].split('"""')[0];
 assert.match(shader,/half4 scene = backdrop\.eval\(bounded\(p \+ d\)\);/);
 assert.match(shader,/return scene;/);
 // Spectral separation only inside the rim bevel, and only for red/blue sample offsets of a few percent.
 assert.match(shader,/if \(dispersion > 0\.5 && bevel > 0\.03\) \{[\s\S]*?scene\.r = backdrop\.eval\(bounded\(p \+ d\*1\.025\)\)\.r[\s\S]*?scene\.b = backdrop\.eval\(bounded\(p \+ d\*0\.975\)\)\.b[\s\S]*?\}/);
 // The shoulder uses scene colour and stays premultiplied-safe; no opaque white fill.
 assert.match(shader,/scene\.rgb = clamp\(scene\.rgb \* \(1\.0 \+ reflected\), half3\(0\.0\),half3\(scene\.a\)\)/);
 assert.doesNotMatch(shader,/half3\(scene\.a\)-scene\.rgb/);
 assert.match(shader,/lightDir = normalize\(float3\(light, 0\.8\)\)/); assert.match(shader,/dot\(n,halfDir\)/);
 // The bevel may have a signed shadow/light shoulder, confined to one profile without an outline.
 assert.doesNotMatch(shader,/luminance|half\(1\.0\)\s*-/);
 assert.match(shader,/float arc = smoothstep\(0\.0, 0\.72, 2\.0 \* abs\(normal\.x \* normal\.y\)\)/);
 assert.doesNotMatch(shader,/if \(arc <= 0\.0\) return scene;/);
 assert.match(shader,/float endLight = smoothstep\(0\.58,0\.98,along\)/);
 assert.match(shader,/float localReflection = mix\(0\.30 \+ 0\.18\*facing,1\.0,max\(arc,endLight\*0\.36\)\)/);
 assert.match(shader,/half reflected = half\(reflectionProfile \* strength \* reflectionScale/);
 assert.match(shader,/float spec = pow\(max\(dot\(n,halfDir\),0\.0\), 8\.0\)/);
 assert.match(shader,/float coverage = smoothstep\(0\.0,min\(band\*0\.3,travelBudget\*0\.1875\),dist\)/);
 assert.match(shader,/scene \*= half\(coverage\)/);
 assert.match(shader,/float reflectionProfile = pow\(max\(0\.0,sin\(3\.14159265\*t\)\),1\.35\)/);
 assert.match(shader,/if \(nested > 0\.5\) coverage = 1\.0/);
 assert.match(read(main+"core/design/AksaraDesign.kt"),/LocalFocusedGlassBackdrop\.current\?\.takeIf \{ it.original === rawBackdrop \}\?\.visible \?: rawBackdrop/);
 assert.doesNotMatch(shader,/\bglare\b|neon|gold|purple/i);
 assert.match(read(main+"feature/chat/AksaraScreen.kt"),/role=LiquidGlassRole.Content/);
});

test("V3 shares scene without recursively recording tinted glass and differentiates content from controls",()=>{
 const d=read(main+"core/design/AksaraDesign.kt"),s=read(main+"feature/chat/AksaraScreen.kt"),m=read(main+"feature/chat/AksaraGlassModal.kt"),l=read(main+"feature/library/LibraryContent.kt");
 assert.match(d,/enum class LiquidGlassRole/);
 assert.match(d,/if\(depth == 0\) LiquidGlassRole.Floating else LiquidGlassRole.Row/);
 assert.doesNotMatch(d,/hazeSource\(surfaceBackdrop\)/);
 assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(workspaceBackdrop\)\)/);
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
 assert.match(s,/val focusVisible=overlay!=null \|\| pageFocusVisible/);
 assert.match(s,/AksaraModalFocusLayer\(scene,\{pages\.focus\.value\},Modifier\.fillMaxSize\(\),takesTouch=overlay!=null\)/);
 const focus=s.indexOf('AksaraModalFocusLayer(scene,{pages.focus.value}');
 const modal=s.indexOf('fun Content()=CompositionLocalProvider(LocalBackdrop provides scene',focus);
 assert.ok(focus>=0 && modal>focus);
 // Attachment and Voice & Audio now share the same wallpaper-focus modal owner.
 const attachment=s.indexOf('if(overlay=="attachments") AttachmentsPopover',modal);
 const voice=s.indexOf('else if(overlay=="voice-menu") VoicePopover',modal);
 assert.ok(attachment>modal && voice>attachment);
 assert.equal((s.match(/AttachmentsPopover\(onDismiss=/g)||[]).length,1);
 assert.equal((s.match(/VoicePopover\(onDismiss=/g)||[]).length,1);
 assert.doesNotMatch(s,/if\(overlay!=null && overlay !in setOf\("attachments","voice-menu"\)\)/);
 const island=s.indexOf('AksaraModalFocusLayer(islandScene,islandFocus');
 assert.ok(island>=0 && s.indexOf('if(islandOpen)Box(')>island && s.indexOf('expandedByHost=islandOpen')>island);
});

test("glass optics are independent of optional motion resource pressure",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt");
  const g=read(main+"feature/chat/NativeResourceGovernor.kt");
  const c=require("./lib/ui-source.cjs").cortexWorkspace();
  assert.match(s,/val renderBudget=!keyboardOpen/);
  assert.doesNotMatch(s,/val renderBudget=motionBudget|delay\(2500\)/);
  assert.match(s,/permitted=currentPage==chatPage \|\| \(motionBudget && renderBudget\)/);
  assert.match(s,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.doesNotMatch(s,/LocalWorkspaceOpticsReady provides[^\n]*renderBudget/);
  assert.match(s,/observeExtraWork\(context\)\.collect/);
  assert.doesNotMatch(c,/delay\(2500\)/);
  for(const token of ["ACTION_BATTERY_CHANGED","ACTION_POWER_SAVE_MODE_CHANGED","addThermalStatusListener","registerComponentCallbacks","awaitClose","unregisterReceiver","removeThermalStatusListener","unregisterComponentCallbacks","distinctUntilChanged()"])assert.ok(g.includes(token),token);
  assert.match(g,/heavyWorkBatteryWarning\(context\)/);
});

test("resource observers share one lifecycle and preserve fresh admission",()=>{
 const g=read(main+"feature/chat/NativeResourceGovernor.kt");
 assert.match(g,/shared\?\.let \{ return it \}/);
 assert.match(g,/SharingStarted\.WhileSubscribed\(stopTimeoutMillis=0,replayExpirationMillis=0\)/);
 assert.match(g,/replay=1\)\.also \{ shared=it \}/);
 assert.equal((g.match(/callbackFlow<Unit>/g)||[]).length,1);
});


test("chat IME uses one tail-follow owner and reader-scoped optical state",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),d=read(main+"core/design/AksaraDesign.kt"),f=read(main+"core/design/AksaraFluidity.kt");
  assert.match(f,/LocalFluidityIme = compositionLocalOf/);
  assert.match(d,/val ime = material == LiquidGlassRole.Floating && LocalFluidityIme.current/);
  assert.match(d,/material == LiquidGlassRole.Bubble -> AksaraGlassTokens.bubbleBlur/);
  assert.match(d,/val samplesBackdrop = optical \|\| material == LiquidGlassRole.Bubble/);
  assert.match(d,/val interactive = optical && physics/);
  assert.match(d,/LocalOpticalBackdrop provides \(if\(samplesBackdrop\) haze/);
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

test("appearance preview reuses the idle composer and current navigation labels",()=>{
 const c=read(main+"feature/chat/AksaraCustomize.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),o=read(main+"feature/chat/AksaraOverlay.kt"),x=require("./lib/ui-source.cjs").cortexWorkspace();
 const preview=c.slice(c.indexOf("fun AppearancePreview()"),c.indexOf("fun ColorEditor("));
 assert.match(preview,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(previewBackdrop\)/);
 assert.match(preview,/AdaptiveComposerLayout\(draft=""/);
 assert.match(preview,/AksaraIcon\("attachment-plus"[\s\S]*AksaraComposerPlaceholder\(uiLabel\("Ask Aksara Anything\.\.\."[\s\S]*AksaraIcon\("mic"/);
 assert.doesNotMatch(preview,/Adaptive AI|BasicTextField|ComposerVoiceButton/);
 assert.match(s,/AksaraSettingsRow\(uiLabel\("About","Tentang"\),"info"/);
 assert.match(x,/AksaraSettingsRow\(uiLabel\("About","Tentang"\),"info"/);
 assert.match(x,/else if\(title=="About Cortex"\)uiLabel\("About","Tentang"\)/);
 assert.match(read(main+"feature/dashboard/DashboardModules.kt"),/LITERATURE_ROUTE="library-shortcut"/);
 assert.match(read(main+"feature/chat/AksaraScreen.kt"),/overlay=="library"\) my\.aksara\.nativeapp\.feature\.library\.PoetryLibrary\(/);
 assert.doesNotMatch(o,/"library" ->/);
});

test("global motion policy reaches in-flight page springs and switch draws",()=>{
 const p=read(main+"core/design/FluidPages.kt"),s=read(main+"feature/chat/AksaraScreen.kt"),c=read(main+"feature/crypto/CryptoExperience.kt"),m=read(main+"feature/chat/AksaraModeSegments.kt");
 assert.match(s,/LaunchedEffect\(overlay,thinkingMotionAllowed\)\{pages.move\(thinkingMotionAllowed\)\}/);
 assert.match(c,/LaunchedEffect\(shown,motion\)\{pages.move\(motion&&moves\[0\]\)/);
 assert.match(p,/if \(!motion\) releaseJob\?\.cancel\(\)/);
 assert.match(p,/suspend fun drag[\s\S]*?releaseJob\?\.cancel\(\)[\s\S]*?page.shown.snapTo\(to\)/);
 assert.match(p,/page === carriedPage && carried != 0f/);
 assert.match(m,/drawBehind\{drawRect\(thumbInk.copy\(alpha=.45f\+\.55f\*at.coerceIn\(0f,1f\)\)\)\}/);
 assert.match(s,/DashboardPanel\(state,dashboardScroll,active=screenActive&&page.live/);
});

test("native integrated glass uses the same optical kernel and aligned displayed source",()=>{
  const root="android-native/integrations/look/src/main/java/my/aksara/look/";
  const w=read(root+"WindowPicture.kt"),look=read(root+"AksaraLook.kt"),glass=read(root+"Glass.kt"),sheets=read(root+"Sheets.kt");
  assert.match(w,/LiquidGlassMaterial\.Renderer\.create\(\)/);
  assert.match(w,/hardwareOptics = glass && Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated/);
  assert.match(w,/scene\(AksaraWallpaper.clear, if \(rim\) pad else 0\)/);
  assert.match(w,/width\+2\*pad,height\+2\*pad,pad.toFloat\(\),pad.toFloat\(\)/);
  assert.match(w,/scene\(AksaraWallpaper.settled\)/);
  assert.doesNotMatch(w,/uniform shader|RuntimeShader\(/);
  assert.match(look,/windowFor\(owner: View\)/);
  assert.match(look,/context is Activity\) return context.window.decorView/);
  assert.match(glass,/GlassSurface\(with\(density\)/);
  assert.match(sheets,/InsetDrawable\(GlassSurface/);
  // Integrated media uses the same actual static artwork, never a second
  // wallpaper animation, decoder or a captured foreign screen.
  const integrated=read(main+"core/design/IntegratedAppearance.kt");
  assert.match(integrated,/Only static artwork is used/);
  assert.match(integrated,/wallpaperResource\(wallpaper\)/);
  assert.doesNotMatch(integrated,/aksara_wallpaper_video|VideoWallpaper/);
});

test("production keeps one optical kernel and the original baseline only for paired tests",()=>{
  const look="android-native/integrations/look/src/main/java/my/aksara/look/";
  const old=read(main+"core/design/AksaraFluidity.kt");
  const baseline=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/core/design/FluidityLens.kt");
  assert.doesNotMatch(old,/class FluidityLens|RuntimeShader|uniform shader/);
  assert.doesNotMatch(read("android-native/app/src/main/baseline-prof.txt"),/core\/design\/FluidityLens/);
  // Exact baseline class from pre-adoption main; moving it cannot make the
  // old path artificially slower or faster in the paired fixture.
  assert.equal(require("node:crypto").createHash("sha256").update(baseline.slice(baseline.indexOf("internal class FluidityLens"))).digest("hex"),
    "0c320b1f0f40bd4605ffdd6fae2662051189025fa2ccacc805195c9db57f18f6");
  const kernel=read(look+"LiquidGlassMaterial.kt"),win=read(look+"WindowPicture.kt");
  assert.doesNotMatch(kernel,/listOf\(|Pair<Geometry|motion\.copy\(/);
  assert.match(kernel,/previousGeometry == geometry && previousMotion == motion/);
  assert.match(kernel,/shader\.setInputShader\("backdrop", input\)/);
  assert.match(win,/changedPicture \|\| placed != lastPlaced/);
  assert.match(win,/paint\.shader = visibleScene/);
});


// The mathematical mapping is independently checked across the entire clear
// bevel, not just a few saved screenshots. Android pixel evidence remains
// mandatory; this host calculation does not execute AGSL.
test("3.2 boundary displacement is replaced by a continuous non-folding Snell shoulder",()=>{
  const k=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt");
  const old=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/core/design/HistoricalGlass32.kt");
  const src=old.split('const val SOURCE = """')[1].split('"""')[0];
  assert.equal(require("node:crypto").createHash("sha256").update(src).digest("hex"),"a643e6ce03b3114dbb0989797cf883473ba3febea04502f062c6e8359218fc7e");
  assert.match(k,/float bevel = max\(0\.0,sin\(3\.14159265 \* t\)\)/);
  assert.match(k,/float bend = \(sinI\*cosT - cosI\*sinT\) \* band \* 0\.58 \* strength/);
  const bend=t=>{
    const si=.92*Math.sin(Math.PI*t),ci=Math.sqrt(1-si*si),st=si/1.45,ct=Math.sqrt(1-st*st);
    return (si*ct-ci*st)*.58;
  };
  assert.ok(Math.abs(bend(0))<1e-8 && Math.abs(bend(1))<1e-8);
  assert.ok(bend(.5)>.25);
  for(let i=1;i<=10000;i++){
    // Both inward and outward derivatives must keep source coordinates ordered.
    assert.ok(Math.abs(bend(i/10000)-bend((i-1)/10000))*10000<.67);
  }
  assert.match(k,/d \*= min\(1\.0,min\(ratio\.x,ratio\.y\)\)/);
  const win=read("android-native/integrations/look/src/main/java/my/aksara/look/WindowPicture.kt");
  assert.match(win,/\(selected \|\| selectionLens\) && glass && lens == null && visibleScene != null/);
  assert.match(win,/SELECTED_MOTION else STILL_MOTION/);
});

// Keep the actual source uncut on each axis and ensure the two independently
// sampled Dashboard surfaces do not own overlapping edge refraction.
test("offscreen full-height glass retains right-side sampling support and one optical shoulder",()=>{
  const adapter=read(main+"core/design/LiquidGlassBackdrop.kt");
  assert.match(adapter,/OpticalInsets\(room\(origin.x\),room\(origin.y\),\s*room\(root.width - coordinates.size.width - origin.x\),\s*room\(root.height - coordinates.size.height - origin.y\)\)/);
  assert.match(adapter,/w \+ pad.left \+ pad.right,h \+ pad.top \+ pad.bottom/);
  assert.match(adapter,/translate\(-modifierBounds.left,-modifierBounds.top\) \{ this@draw\.drawInput\(\) \}/);
  const dashboard=read(main+"feature/dashboard/DashboardPanel.kt");
  assert.match(dashboard,/bevelLimitDp=DashboardLayout.PADDING-2f/);
  const profile=t=>Math.pow(Math.max(0,Math.sin(Math.PI*t)),1.35);
  assert.ok(profile(0)<1e-9&&profile(1)<1e-9);
  for(let i=1;i<=500;i++){assert.ok(profile(i/1000)>=profile((i-1)/1000));assert.ok(profile(.5+i/1000)<=profile(.5+(i-1)/1000));}
  const gate=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/LiquidGlassOpticalGateTest.kt");
  assert.match(gate,/fullHeightOffscreenShellKeepsFocusContinuousAcrossItsVisibleEdgeAndCards/);
  assert.match(gate,/No optical body along the straight side/);
});


// A sharper focused source exposed the finite-pixel discontinuity in a nested
// card: unlike a standalone lens, it replaces the parent's pixels at full
// coverage. Keep that ownership, but independently join its optical vector
// and reflection to the source. This is a mathematical/source guard, not a
// substitute for the unchanged Android high-contrast pixel gate.
test("nested clear glass joins the source without flattening its interior or folding the lens",()=>{
  const k=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt");
  assert.match(k,/float boundaryJoin = mix\(1\.0,coverage,nested\)/);
  assert.match(k,/d \*= boundaryJoin;[\s\S]*?half4 scene = backdrop\.eval\(bounded\(p \+ d\)\)/);
  assert.match(k,/float fresnelContribution = fresnel\*0\.62;/);
  assert.match(k,/float specularContribution = spec\*0\.20;/);
  assert.match(k,/\(0\.35 \+ fresnelContribution \+ specularContribution\) \* boundaryJoin/);
  assert.match(k,/if \(nested > 0\.5\) coverage = 1\.0/);
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.match(design,/val clearWallpaperFocusBlur = 1\.5\.dp/);
  const original=(dist,band,density)=>{
    const si=.92*Math.sin(Math.PI*dist/band),ci=Math.sqrt(1-si*si),st=si/1.45,ct=Math.sqrt(1-st*st);
    return Math.min((si*ct-ci*st)*band*.58,8*density*.97);
  };
  const join=(dist,band,density)=>{
    const t=Math.max(0,Math.min(1,dist/Math.min(band*.3,1.5*density)));
    return t*t*(3-2*t);
  };
  for(const density of [1,1.5,2,3,4]) {
    for(const width of [2,3,5,10,18]) {
      const band=width*density;
      const bend=dist=>original(dist,band,density)*join(dist,band,density);
      assert.equal(bend(0),0);
      assert.ok(Math.abs(bend(band))<1e-8);
      // No folded or reversed source coordinate at the sharper boundary.
      const step=band/10000;
      for(let i=1;i<=10000;i++) assert.ok(Math.abs(bend(i*step)-bend((i-1)*step))/step<1);
      // The edge transition cannot reduce the lens body / peak refraction.
      assert.equal(bend(band/2),original(band/2,band,density));
    }
    const band=18*density;
    assert.ok(original(.5,band,density)*join(.5,band,density)<.07);
  }
  const gate=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/LiquidGlassOpticalGateTest.kt");
  assert.match(gate,/assertTrue\("Nested card cuts its enclosing shell: \$child",child\.max\(\)<=24\)/);
});

test("Performance V3 glass only changes native uniform groups with changed exact inputs",()=>{
  const k=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt");
  const update=k.slice(k.indexOf("private fun update("),k.indexOf("/** Android's RenderNode"));
  // Full initialization and retry after failed setters; trigger only affected
  // uniform groups while keeping the existing RenderEffect invalidation.
  assert.match(update,/val oldGeometry = previousGeometry\s+val oldMotion = previousMotion/);
  assert.match(update,/previousGeometry = null\s+previousMotion = null\s+effect = null\s+if \(oldGeometry != geometry\) \{/);
  const staticGroup=update.split("if (oldGeometry != geometry) {")[1].split("}")[0];
  const nativeNames=s=>[...s.matchAll(/shader\.setFloatUniform\("([^"]+)"/g)].map(x=>x[1]);
  assert.deepEqual(nativeNames(staticGroup),["extent","sourceExtent","origin","corner","band","travelBudget"]);
  for (const [uniform,fields] of Object.entries({
    light:["lightX","lightY"],touch:["touchX","touchY","press"],strength:["strength"],
    dispersion:["dispersion"],reflectionScale:["reflectionScale"],nested:["nested"]
  })) {
    const marker='shader.setFloatUniform("'+uniform+'"';
    const condition=update.slice(update.lastIndexOf("if (oldMotion == null",update.indexOf(marker)),update.indexOf(marker));
    for(const field of fields) assert.ok(condition.includes("oldMotion."+field) && condition.includes("motion."+field),uniform+" must track "+field);
  }
  assert.equal(nativeNames(update).length,12,"all twelve initial native uniforms retained");
  assert.match(update,/previousGeometry = geometry\s+previousMotion = motion\s+return true/);
  // A separate Android test exercises the native renderer with a fresh-lens
  // pixel comparison; the evidence below is source cost, not measured GPU time.
  const gate=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/LiquidGlassOpticalGateTest.kt");
  assert.match(gate,/reusedLensMatchesFreshLensAfterLightChanges[\s\S]*?actual\.contentEquals\(expected\)/);
});

test("Performance V3 wallpaper binds only common frame constants once per shader, preserves every kitten band",()=>{
  const live=read(main+"feature/chat/LiveWallpaper.kt"),scenes=read(main+"feature/chat/LiveScenes.kt");
  assert.match(live,/private val frameBound = BooleanArray\(programs\.size\)/);
  assert.match(live,/frameBound\.fill\(false\)[\s\S]*?scene\.paint\([\s\S]*?if \(!frameBound\[program\]\) \{\s*shader\.setFloatUniform\("size", size\.width, size\.height\)\s*shader\.setFloatUniform\("seed", seed\)\s*frameBound\[program\] = true\s*\}\s*uniforms\(shader\)\s*drawRect\(brush,/);
  assert.match(scenes,/for \(i in 0 until COUNT\) \{[\s\S]*?piece\.draw\(BODY,[\s\S]*?piece\.draw\(EYES,/);
  assert.match(scenes,/private val kittenBalls = Array\(COUNT\) \{ balls\.copyOfRange\(it \* 8, it \* 8 \+ 8\) \}/);
  assert.match(scenes,/setFloatUniform\("shut", closed\[i \* 2\] - i \* 320, closed\[i \* 2 \+ 1\]\)/);
  for(const name of ["eyes","look"]) assert.ok(scenes.includes(`setFloatUniform("${name}", ${name}[i * 4], ${name}[i * 4 + 1], ${name}[i * 4 + 2], ${name}[i * 4 + 3])`));
  assert.match(scenes,/setFloatUniform\("ball", kittenBalls\[i\]\)/);
  assert.doesNotMatch(scenes,/setFloatUniform\("(?:shut|eyes|look)", FloatArray|setFloatUniform\("ball", balls\.copyOfRange/);
});


test("integrated drawable registry tolerates weak keys disappearing without changing optics",()=> {
 const w=read("android-native/integrations/look/src/main/java/my/aksara/look/WindowPicture.kt");
 assert.match(w,/Collections\.newSetFromMap\(WeakHashMap\(\)\)/);
 assert.match(w,/synchronized\(live\) \{ live\.add\(this\) \}/);
 assert.match(w,/snapshotLive\(\): List<WindowPicture> = synchronized\(live\)/);
 assert.match(w,/val iterator = live\.iterator\(\)\s+while \(iterator\.hasNext\(\)\) snapshot\.add\(iterator\.next\(\)\)/);
 assert.doesNotMatch(w,/live\.toList\(/);
 assert.match(w,/fun redrawAll\(\) = snapshotLive\(\)\.forEach \{ it\.invalidateSelf\(\) \}/);
 assert.match(w,/followMovement[\s\S]*?snapshotLive\(\)\.forEach \{ it\.follow\(\) \}/);
});
