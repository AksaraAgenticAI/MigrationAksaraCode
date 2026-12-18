"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {violations,auditTracked}=require("../scripts/global-ui-audit.cjs");
const root=path.resolve(__dirname,"..");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const ui=main+"feature/chat/NewFeature.kt";
test("Global UI rejects new gold, hard white rims, symbol/emoji icons, remote icons and unshared dialogs",()=>{
  for(const [line,rule] of [
    ['AksaraText("Title",color=AksaraColors.gold)',"gold-accent"],
    ['val accent=Color(0xFF6366F1)',"blue-indigo-accent"],
    ['AksaraIcon("settings",tint=Color(0xFF3B82F6))',"blue-indigo-accent"],
    ['AksaraGlassSurface(border=Color.White)',"white-outline"],
    ['Text("⚙")',"symbol-icon"],
    ['AksaraButton("✓ Settings",onClick)',"symbol-icon"],
    ['Text("🚀")',"emoji-icon"],
    ['val iconUrl="https://example.org/icon.png"',"remote-icon"],
    ['Dialog(onDismissRequest=onClose) {',"raw-dialog"],
    ['AlertDialog(onDismissRequest=onClose)',"raw-dialog"]
  ])assert.ok(violations(ui,line).includes(rule),line);
  assert.deepEqual(violations(ui,'AksaraIcon("settings",color=AksaraUnifiedGlass.primary)'),[]);
  assert.deepEqual(violations(ui,'AksaraNativeGlassDialog(onDismissRequest=onClose)'),[]);
  assert.deepEqual(violations(ui,'Text("Open https://example.org")'),[]);
  assert.ok(violations(ui,'AlertDialog(title={AksaraNativeWindowFocus();Text("Approval")})').includes("raw-dialog"));
  assert.deepEqual(violations(main+"core/design/AksaraNativeGlassDialog.kt",'Dialog(onDismissRequest=onDismissRequest)'),[]);
});
test("Attachment and modal surfaces share optical material and borderless policy",()=>{
  const d=read(main+"core/design/AksaraDesign.kt");
  assert.match(d,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating ->/);
  assert.match(d,/else if\(optical && accent == null\) null/);
  assert.match(read(main+"feature/chat/AttachmentsPopover.kt"),/AksaraGlassModal\([^\n]*border=Color\.Transparent,bottomAligned=true/);
  const modal=read(main+"feature/chat/AksaraGlassModal.kt");
  assert.match(modal,/role = LiquidGlassRole\.Modal/);
  assert.match(modal,/val border get\(\)=Color\.Transparent/);
  const observatory=read(main+"feature/chat/AksaraObservatory.kt");
  assert.doesNotMatch(observatory,/border=AksaraModalStyle\.border/);
  assert.match(observatory,/border=(?:androidx\.compose\.ui\.graphics\.)?Color\.Transparent/);
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  assert.match(settings,/compactDetail->androidx\.compose\.ui\.unit\.Dp\.Unspecified/);
});
test("Focus and spring motion remain global across Chat, Dashboard, Voice, Cortex and native windows",()=>{
  const motion=read(main+"core/design/AksaraMotion.kt");
  assert.match(motion,/fun aksaraModalFocusProgress/);
  assert.match(motion,/fun Modifier\.aksaraAttachmentEntrance/);
  assert.match(motion,/ValueAnimator\.areAnimatorsEnabled/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/AksaraModalFocusLayer\(todayBackdrop,dashboardFocus/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/AksaraModalFocusLayer\(scene,modalFocus/);
  assert.match(read(main+"feature/today/TodayScreen.kt"),/AksaraModalFocusLayer\(scene,detailFocus/);
  assert.match(read(main+"feature/voice/VoiceScreen.kt"),/AksaraModalFocusLayer\(voiceScene,voiceFocus/);
  assert.match(read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt"),/AksaraModalFocusLayer\(scene,modalFocus/);
  const focus=read(main+"core/design/AksaraNativeGlassDialog.kt");
  assert.match(focus,/clearFlags\(WindowManager.LayoutParams.FLAG_BLUR_BEHIND\)/);
  assert.doesNotMatch(focus,/addFlags\(WindowManager.LayoutParams.FLAG_BLUR_BEHIND\)/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/AksaraRegisteredModalHost\(modalRegistry,workspaceBackdrop,registeredFocus\)/);
  assert.match(read(main+"feature/chat/AksaraGlassModal.kt"),/LocalModalDismiss/);
});
test("Official provider icons use one shared optical size and local assets",()=>{
  const icon=read(main+"feature/chat/ProviderBrandIcon.kt");
  assert.match(icon,/ProviderListIconSize = 23\.dp/);
  assert.doesNotMatch(icon,/HttpURLConnection|https?:\/\//);
  for(const file of ["ProviderHealthContent.kt","PersonalProviderContent.kt","OfficialPluginsDialog.kt","McpAdaptiveContent.kt"]){
    assert.match(read(main+"feature/chat/"+file),/Modifier\.size\(ProviderListIconSize\)/);
  }
});
test("Global UI audit runs inside existing source-check and is documented",()=>{
  const wf=read(".github/workflows/android-source-check.yml");
  assert.match(wf,/node scripts\/global-ui-audit\.cjs/);
  assert.match(wf,/node --test tests\/global-ui-audit\.test\.cjs/);
  assert.match(read(".github/PULL_REQUEST_TEMPLATE.md"),/Global UI Compliance Audit/);
  assert.match(read("AGENTS.md"),/Global UI Compliance Audit/);
});

test("In-app modal optics preserve wallpaper-only focus and restore flat theme scenes",()=>{
  const chat=read(main+"feature/chat/AksaraScreen.kt");
  const dashboard=read(main+"feature/today/TodayScreen.kt");
  const cortex=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
  const voice=read(main+"feature/voice/VoiceScreen.kt");
  assert.match(chat,/val todayBackdrop=if\(flatTheme\) flatTodayBackdrop else workspaceBackdrop/);
  assert.match(chat,/val scene = if\(flatTheme\) rootScene \?: localScene else backdrop/);
  assert.match(chat,/aksaraModalForeground\(dashboardFocusVisible && !flatTheme\)/);
  assert.match(chat,/aksaraModalForeground\(\(focusVisible\|\|thinkingFocusVisible\) && !flatTheme\)/);
  assert.match(chat,/AksaraModalFocusLayer\(scene,thinkingFocus/);
  assert.match(dashboard,/val scene=if\(flatTheme\) flatScene else wallpaperBackdrop/);
  assert.match(cortex,/val scene = if\(flatTheme\) rootScene \?: localScene else backdrop/);
  assert.match(voice,/val voiceScene=if\(flatTheme\) flatVoiceScene else voiceBackdrop/);
  for(const code of [chat,dashboard,cortex,voice]){
    assert.match(code,/aksaraModalForeground\(/);
    assert.match(code,/flatTheme && [^\n]*hazeSource\((?:scene|workspaceScene|todayBackdrop|voiceScene)\b/);
  }
});
test("Camera mode rail preserves capabilities and centers the selected page",()=>{
  const camera=read(main+"feature/chat/CameraVisionDialog.kt");
  assert.match(camera,/HorizontalPager\(state=pager/);
  assert.match(camera,/contentPadding=PaddingValues\(horizontal=\(maxWidth-pageWidth\)\/2\)/);
  assert.match(camera,/pager\.settledPage/);
  assert.match(camera,/CameraMoreGrid\(extras,mode/);
  assert.match(camera,/item\.extension in extensionAvailable/);
  assert.match(camera,/lastSavedMedia=saveCameraMedia/);
});

test("Dashboard detail sections and tiles use borderless non-optical rows",()=>{
  const screen=read(main+"feature/today/TodayScreen.kt");
  const detail=read(main+"feature/today/TodayDetailWindows.kt");
  assert.match(screen,/radius=19\.dp,role=LiquidGlassRole\.Row,border=Color\.Transparent/);
  assert.match(detail,/radius=16\.dp,role=LiquidGlassRole\.Row,\s*border=Color\.Transparent/);
  assert.doesNotMatch(detail,/AksaraModalStyle\.border|border=if\(date==selected\)/);
  assert.match(screen,/AksaraText\(commit\.dashboardMessage,Modifier\.fillMaxWidth\(\),\s*size=10\.8f,line=14f,weight=600,maxLines=1,softWrap=false,\s*overflow=androidx\.compose\.ui\.text\.style\.TextOverflow\.Ellipsis/);
});

test("Camera live optical source is isolated from capture, bounded and uses shared glass",()=>{
  const camera=read(main+"feature/chat/CameraVisionDialog.kt");
  const glass=read(main+"feature/chat/CameraLiveGlass.kt");
  assert.match(camera,/CameraLiveGlassSource\(cameraGlassFrame,cameraBackdrop,Modifier\.matchParentSize\(\)\)/);
  assert.match(camera,/LocalBackdrop provides cameraBackdrop/);
  assert.match(camera,/LocalWorkspaceOpticsReady provides \(glassEnabled && glassReady && recording==null\)/);
  assert.match(camera,/!mode\.isHighSpeed && !liveVideoEnabled && \(!busy \|\| recording!=null\)/);
  assert.match(glass,/source\.bitmap/);
  assert.match(glass,/repeatOnLifecycle\(Lifecycle\.State\.RESUMED\)/);
  assert.match(glass,/NativeResourceGovernor\.allowExtraWork\(context\)/);
  assert.match(glass,/MAX_COPY_EDGE=480/);
  assert.match(glass,/Image\(sample\.image,contentDescription=null,modifier=modifier\.hazeSource\(backdrop\)/);
  assert.match(glass,/Box\(modifier\.clip\(shape\)\)/);
  assert.match(glass,/hazeEffect\(haze,style\)/);
  assert.match(glass,/fun tint\(\):Color=Color\.Black\.copy\(alpha=\.24f\)/);
  const chrome=glass.slice(glass.indexOf("internal fun CameraGlassChrome"));
  assert.doesNotMatch(chrome,/AksaraGlassSurface\(|Modifier\.shadow|refractionScale/);
  assert.match(camera,/Modifier\.align\(Alignment\.CenterStart\).*CameraControl\("close"/);
  assert.match(camera,/CameraGlassChrome\(Modifier\.size\(40\.dp\)/);
  assert.doesNotMatch(glass,/lightBand|role=if\(ready\)/);
  assert.doesNotMatch(glass,/PixelCopy|ImageAnalysis\.Builder|ImageCapture\.Builder|VideoCapture\.withOutput|RuntimeShader/);
});

test("Post-release refinement keeps fixed directories, direct setup and shared provider icons",()=>{
  const mcp=read(main+"feature/chat/McpAdaptiveContent.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const glyph=read(main+"feature/chat/AdaptiveProviderGlyph.kt");
  const hub=read(main+"feature/chat/AksaraHub.kt");
  const camera=read(main+"feature/chat/CameraVisionDialog.kt");
  const skills=read(main+"feature/chat/OfficialPluginsDialog.kt");
  assert.ok(mcp.includes('if (customOpen) uiLabel("Custom MCP","MCP tersuai") else "MCP"'));
  assert.match(mcp,/preferredHeight = if\(customOpen\) 520\.dp else androidx\.compose\.ui\.unit\.Dp\.Unspecified/);
  assert.match(mcp,/if \(customOpen\) Modifier\.fillMaxHeight\(\)\.verticalScroll\(rememberScrollState\(\)\) else Modifier/);
  assert.match(mcp,/\.padding\(AksaraSpacing\.dialogPadding\)/);
  assert.match(mcp,/if\(customOpen\) Modifier\.weight\(1f\) else Modifier/);
  assert.ok(mcp.includes('filterNot { it.id == "public-huggingface" }'));
  assert.match(mcp,/if\s*\(customOpen\s*&&\s*status\.isNotBlank\(\)\s*&&\s*status\s*!=\s*"Connected"\)\s*AksaraText\(uiStatusLabel\(status\)/);
  assert.match(mcp,/if\s*\(!customOpen\s*&&\s*status\.isNotBlank\(\)\)/);
  assert.match(mcp,/status\s*==\s*"Connected"\s*->\s*WorkspaceNoticeKind\.MCP_CONNECTED/);
  assert.match(mcp,/WorkspaceNoticeKind\.MCP_AUTH_REQUIRED/);
  assert.match(mcp,/else\s*->\s*WorkspaceNoticeKind\.MCP_CONNECTION_FAILED/);
  assert.match(mcp,/NativeRuntimeBus\.publishNotice\(kind\)/);
  assert.doesNotMatch(mcp,/Toast\.makeText/);
  assert.match(settings,/MemoryNavigationRow\(uiLabel\("Memory Summary","Ringkasan Memori"\)/);
  assert.match(settings,/MemoryNavigationRow\(uiLabel\("Memory Settings","Tetapan Memori"\)/);
  assert.match(settings,/MemoryNavigationRow\(uiLabel\("Clear Memory","Kosongkan Memori"\),\{confirmClearMemory=true\},enabled=canEdit,destructive=true\)/);
  assert.match(settings,/if\(confirmClearMemory\)\{[\s\S]*?onClearMemory\(\);confirmClearMemory=false/);
  const screen=read(main+"feature/chat/AksaraScreen.kt");
  const overlay=read(main+"feature/chat/AksaraOverlay.kt");
  const memoryOwner=read(main+"feature/chat/ChatViewModel.kt");
  assert.match(screen,/onClearMemory=vm::clearMemory/);
  assert.match(overlay,/onClearMemory=onClearMemory/);
  assert.match(memoryOwner,/fun clearMemory\(\) = setMemoryInternal\(false,"",true\)/);
  assert.match(memoryOwner,/personalGoals=if\(clearGoals\)emptyList\(\) else savedContext\.personalGoals/);
  assert.match(settings,/AksaraGlobalSelector\(listOf\(on,off\),if\(state\.memoryEnabled\)on else off,enabled=canEdit\)/);
  assert.ok(glyph.includes('Modifier.align(Alignment.Center).size(ProviderListIconSize)'));
  assert.ok(hub.includes('Arrangement.spacedBy(6.dp),enabled=false'));
  assert.ok(skills.includes('OfficialSkillLibrary.organizations.forEach'));
  assert.ok(camera.includes('if(effects.isEmpty()) effects.add(CameraLiveFilter.ORIGINAL.videoEffect())'));
  assert.ok(camera.includes('ownedEffect?.setEffects(listOf(liveVideoFilter.videoEffect()))'));
  assert.ok(camera.includes('if (liveRequested && recording == null) liveVideoEnabled = false'));
});

test("Fixed Hub and Plugins directories fit their content; search detail retains a bounded list",()=>{
  const hub=read(main+"feature/chat/AksaraHub.kt");
  const skills=read(main+"feature/chat/OfficialPluginsDialog.kt");
  assert.match(hub,/preferredHeight=androidx\.compose\.ui\.unit\.Dp\.Unspecified/);
  assert.match(hub,/Box\(Modifier\.fillMaxWidth\(\)\.padding\(AksaraSpacing\.dialogPadding\)\)/);
  assert.match(hub,/AksaraModalPages\(Modifier\.fillMaxWidth\(\),[^\n]*enabled=false/);
  assert.match(skills,/val directory=org==null&&query\.isBlank\(\)/);
  assert.match(skills,/preferredHeight=if\(contentFit\) androidx\.compose\.ui\.unit\.Dp\.Unspecified else 520\.dp/);
  assert.match(skills,/else if\(directory\)\{\s*BoxWithConstraints\(Modifier\.fillMaxWidth\(\)\)/);
  assert.match(skills,/LazyColumn\(Modifier\.weight\(1f\)/);
  assert.match(skills,/padding\(AksaraSpacing\.dialogPadding\)/);
});

test("App-owned native modals register with the workspace and never enable cross-window blur",()=>{
  const focus=read(main+"core/design/AksaraNativeGlassDialog.kt");
  const screen=read(main+"feature/chat/AksaraScreen.kt");
  const activity=read(main+"MainActivity.kt");
  assert.match(focus,/registry.entries.add\(entry\)/);
  assert.match(focus,/onDispose\{registry.entries.remove\(entry\)\}/);
  assert.match(focus,/val front=entry===top/);
  assert.match(focus,/BackHandler\(enabled=front\)/);
  assert.match(focus,/focusRequester\(focusRequester\).focusable\(enabled=front\)/);
  assert.match(focus,/AksaraModalFocusLayer\(backdrop,progress/);
  assert.match(screen,/LocalAksaraModalRegistry provides modalRegistry/);
  assert.match(screen,/aksaraModalForeground\(registeredFocusVisible\|\|\(!flatTheme&&saraHomeFocus>\.001f\)\)/);
  assert.match(screen,/AksaraRegisteredModalHost\(modalRegistry,workspaceBackdrop,registeredFocus\)/);
  assert.match(activity,/if\(showStorage\) AksaraNativeGlassDialog/);
  assert.doesNotMatch(activity,/storageBackdrop/);
  assert.doesNotMatch(focus,/addFlags\(WindowManager.LayoutParams.FLAG_BLUR_BEHIND\)/);
  for(const file of [main+"feature/chat/AutonomousVideoCard.kt",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexArtifacts.kt",
    "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt"]){
    const source=read(file);
    assert.match(source,/AksaraGlassAlertDialog\(/);
    assert.doesNotMatch(source,/\bAksaraNativeWindowFocus\(\)|\bAlertDialog\(/);
  }
});


test("Migrated semantic surfaces keep raw status identity separate from localized display",()=>{
  const design=read(main+"core/design/AksaraDesign.kt");
  const appearance=read(main+"core/design/AksaraAppearance.kt");
  const providers=read(main+"feature/chat/ProviderStatusPalette.kt");
  const adaptive=read(main+"feature/chat/AdaptiveMenuContent.kt");
  const voice=read(main+"feature/chat/VoiceModelsContent.kt");
  const cortex=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt");
  assert.match(appearance,/fun uiStatusLabel\(raw:String\)/);
  assert.match(appearance,/return localizedUiStatus\(raw,uiLabel\("en","ms"\)=="ms"\)/);
  assert.match(appearance,/if\(!malay\)return raw/);
  const status=design.slice(design.indexOf("fun status(label:String)"),design.indexOf("val disabled get()"));
  assert.match(status,/else->secondary/);
  assert.match(status,/"failed","error","offline"/);
  assert.match(status,/"resource restricted","rate limited","cooldown","timeout"/);
  assert.match(providers,/privateStatus get\(\) = AksaraSemanticColour.status\("Private"\)/);
  assert.match(adaptive,/AksaraText\(uiStatusLabel\(providerStatus\)/);
  assert.match(voice,/AksaraText\(uiStatusLabel\(label\),size=11f,color=AksaraSemanticColour.status\(label\)/);
  assert.match(cortex,/Text\(uiStatusLabel\(s.status\),color=aksaraMotionColor\(AksaraSemanticColour.status\(s.status\)\)/);
});


test("Global visual policy reaches real workspace backing, native text and metric roles",()=>{
  const policy=read(main+"core/design/AksaraVisualPolicy.kt");
  const design=read(main+"core/design/AksaraDesign.kt");
  const wallpaper=read(main+"feature/chat/ChatWallpaper.kt");
  const markdown=read(main+"core/design/FluidityMarkdown.kt");
  const notification=read(main+"feature/chat/AksaraNotificationSettings.kt");
  const browser=read(main+"feature/browser/AksaraBrowserActivity.kt");
  for(const color of ["FFF5F1EB","FFFFFCF8","FFE9E2D9","FFD1C6B8","FF211E1B","FF514A43","FF554E47"])assert.ok(policy.includes("0x"+color),color);
  assert.match(wallpaper,/if\(selectedTheme=="light"\)AksaraVisualPolicy\.lightBackground else Color\.Black/);
  assert.match(design,/LocalAksaraSurfaceColor provides textSurface/);
  assert.match(design,/tabularNums:Boolean=role==AksaraTypeRole\.METRIC/);
  assert.match(design,/optical=!locked&&selectedFamily!=FluidityTypography\.mono/);
  assert.match(markdown,/fontVariationSettings=AksaraVisualPolicy\.nativeBodyAxes/);
  assert.match(notification,/weight=weight\.weight,color=uiTextColor\(color\)/);
  assert.match(browser,/setBackgroundColor\(webBackdrop\)/);
});

test("Thinking Mode follows the owner-approved neutral status palette",()=>{
  const design=read(main+"core/design/AksaraDesign.kt");
  const status=design.slice(design.indexOf("fun status(label:String)"),design.indexOf("val disabled get()"));
  const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
  assert.match(status,/else->secondary/);
  assert.doesNotMatch(status,/"quick thinking"|"autonomous"|"deep reasoning"|0xFFF4C5D1|0xFF80CFC0|0xFFD6B2DB/);
  assert.match(status,/"failed","error","offline"/);
  assert.match(status,/"resource restricted","rate limited","cooldown","timeout"/);
  assert.match(thinking,/aksaraMotionColor\(AksaraSemanticColour.status\(thinkingModeLabel\(id\)\)\)/);
  assert.match(thinking,/semantics\{selected=active==index\}/);
  assert.match(thinking,/if\(active==index\) AksaraText\(uiLabel\("Selected","Dipilih"\)/);
});

test("retired neural overview stays removed while mounted provider glyph and vector controls remain",()=>{
 const glyph=read(main+"feature/chat/AdaptiveProviderGlyph.kt");
 const provider=read(main+"feature/chat/ProviderHealthContent.kt");
 const screen=read(main+"feature/chat/AksaraScreen.kt");
 const linux=read(main+"core/linux/AksaraLinuxScreen.kt");
 assert.equal(fs.existsSync(path.join(root,main+"feature/chat/AdaptiveNeuralMotion.kt")),false);
 assert.doesNotMatch(glyph,/AdaptiveOrbitMotion|AdaptiveNeuralOverview|excursionGroup/);
 assert.match(glyph,/selectedProviderGlyph\(id,lastProvider,busy\)/);
 assert.match(provider,/AdaptiveProviderGlyph\(id,normalized,state\.providerRefreshing,state\.lastProvider,state\.busy,/);
 assert.match(screen,/AksaraIcon\("attach",Modifier\.size\(14\.dp\)/);
 assert.match(screen,/icon="arrow-right",size=11f,height=37\.dp/);
 assert.match(linux,/testTag\("linux-close-session-\$index"\)[\s\S]{0,400}AksaraIcon\("close"/);
});

test("retired text icon and thinking icon helpers cannot re-enter the active controls",()=>{
 const design=read(main+"core/design/AksaraDesign.kt");
 const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
 const screen=read(main+"feature/chat/AksaraScreen.kt");
 assert.doesNotMatch(design,/leadingText/);
 assert.doesNotMatch(screen,/leadingText\s*=/);
 assert.doesNotMatch(thinking,/fun thinkingModeIcon|AksaraIcon\(thinkingModeIcon/);
 assert.match(thinking,/AksaraText\(thinkingModeLabel\(id\),size=15f,line=19f,weight=650,color=AksaraUnifiedGlass\.primary\)/);
 assert.match(thinking,/AksaraText\(thinkingModeDescription\(id\),size=12f,line=16f,color=AksaraUnifiedGlass\.secondary\)/);
 assert.match(thinking,/semantics\{selected=active==index\}/);
});


test("Full tracked Android UI passes every existing pattern gate, including unchanged sources",()=>{
  const report=auditTracked();assert.ok(report.checked>0);
  assert.deepEqual(report.failures,[]);
});
test("Neutral ink accessors retain the previous values and do not restore gold aliases",()=>{
 const design=read(main+"core/design/AksaraDesign.kt");
 assert.match(design,/val foregroundInk get\(\)=AksaraThemeState\.foreground/);
 assert.match(design,/val highlightInk get\(\)=AksaraThemeState\.saraPalette\?\.let\{Color\(it\.foreground\)\} \?: if\(AksaraThemeState\.isDefault\)Color\.White else AksaraThemeState\.foreground/);
 assert.doesNotMatch(design,/\bval gold get\(|\bval accent get\(/);
 assert.match(design,/color==AksaraColors\.foregroundInk \|\| color==AksaraUnifiedGlass\.highlightInk/);
});

test("All connector catalogue entries use bundled marks at the shared provider size",()=>{
  const catalog=read(main+"core/mcp/McpConnectorCatalog.kt");
  const artwork=read(main+"core/design/HumanisticArtwork.kt");
  const dialog=read(main+"feature/chat/AksaraConnectorsDialog.kt");
  const ids=[...catalog.matchAll(/Entry\("connector-([a-z]+)"/g)].map(m=>m[1]);
  assert.equal(new Set(ids).size,13);
  const targets=[];
  for(const id of [...ids,"workspace"]){
    const match=artwork.match(new RegExp('"connector-'+id+'" to "([^"]+)"'));
    assert.ok(match,id);
    const asset=match[1];
    targets.push(asset);
    assert.ok(artwork.includes('"'+asset+'" to R.drawable.humanistic_'+asset.replace(/-/g,"_")),id);
  }
  assert.equal(new Set(targets).size,targets.length);
  assert.ok(dialog.includes("AksaraIcon(item.id, Modifier.size(ProviderListIconSize),navigationInk=true)"));
  for(const id of ["skills","mcp-plugins"]) assert.ok(dialog.includes(`icon="${id}",iconSize=ProviderListIconSize,height=50.dp,size=12f,enabled=!busy,navigationInk=true`));
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.match(design,/iconSize:Dp\?=null, navigationInk:Boolean=false/);
  assert.ok(design.includes("contentColor,navigationInk=navigationInk)"));
  const buttons = [...dialog.matchAll(/AksaraButton\((item\.name|"Google Workspace"),[^\n]+\n([^\n]+)/g)];
  assert.deepEqual(buttons.map(m=>m[1]),["item.name",'"Google Workspace"']);
  for(const [,label,params] of buttons){
    assert.equal((params.match(/\bicon\s*=/g)||[]).length,1);
    assert.equal((params.match(/\biconSize\s*=/g)||[]).length,1);
    const icon=label==="item.name"?"item.id":'"connector-workspace"';
    assert.ok(params.includes("icon = "+icon+", iconSize = ProviderListIconSize"));
    assert.ok(params.includes("navigationInk = true"));
  }
});


test("post-176 refinement reuses the global selector and retains privacy controls",()=>{
  const selector=read(main+"feature/chat/AksaraModeSegments.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const privacy=read(main+"feature/chat/AksaraPrivacyDataControl.kt");
  const voice=read(main+"feature/voice/VoiceAudioPreferences.kt");
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.ok(selector.includes("Modifier.width(156.dp).height(AksaraGlassTokens.controlHeight)"));
  assert.ok(selector.includes("if(expanded&&enabled)AksaraGlobalSelector(labels,selected,enabled=enabled,vertical=true)"));
  for(const label of ["Microphone Mode","Captions"])assert.ok(settings.includes('AksaraCompactSelector(uiLabel("'+label+'"'));
  for(const label of ["Access Lock","Data Sharing","Voice Data"])assert.ok(privacy.includes('AksaraCompactSelector(uiLabel("'+label+'"'));
  assert.ok(voice.includes('AksaraCompactSelector(uiLabel("Audio Devices"'));
  assert.ok(privacy.includes("ConnectorSharingPolicy.set(context,mode)"));
  assert.ok(privacy.includes("SpeechFallbackConsent.set(context,choice==on)"));
  assert.ok(privacy.includes("activity.setVaultEnabled(choice==on)"));
  assert.ok(privacy.includes("activity::lockVault"));
  assert.ok(design.includes("val wallpaperOpticalTint get() = AksaraThemeState.saraPalette?.let{Color(it.optical)} ?: Color(0x350A1722)"));
  assert.ok(design.includes("val wallpaperOpticalBlur = 1.dp"));
  assert.ok(!design.includes("Color(0x550A1722)"));
  assert.ok(design.includes("const val modalFlatOpacity = .97f"));
  assert.ok(read(main+"feature/chat/PersonalProviderContent.kt").includes('AdaptiveQualifier(uiLabel("Routing","Laluan"))'));
  assert.ok(!read(main+"feature/chat/AksaraHub.kt").includes('HubDestination("Connectors"'));
});


test("visual hotfix keeps shared wallpaper optics and six privacy sections",()=>{
  const browser=read(main+"feature/browser/AksaraBrowserActivity.kt");
  const voice=read(main+"feature/voice/VoiceScreen.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const privacy=read(main+"feature/chat/AksaraPrivacyDataControl.kt");
  assert.ok(browser.includes("ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze),ocean=true)"));
  assert.ok(browser.includes("LocalAksaraWallpaperPhoto provides wallpaperPhoto"));
  assert.ok(voice.includes("ChatWallpaper(Modifier.fillMaxSize().hazeSource(voiceBackdrop),ocean=true)"));
  assert.ok(!voice.includes("voiceGlassStyle"));
  const menu=settings.slice(settings.indexOf('uiLabel("Report a Problem"'),settings.indexOf('uiLabel("About Aksara"',settings.indexOf('uiLabel("Report a Problem"')));
  assert.ok(menu.includes('uiLabel("Privacy"'));
  const body=privacy.slice(privacy.indexOf('    Column(Modifier.fillMaxWidth()'),privacy.indexOf('@Composable private fun PrivacySection'));
  const order=["AI Provider Privacy","Access Lock","Voice Data","Data Sharing","Data Privacy","Delete Local Chat Data"].map(x=>body.indexOf('uiLabel("'+x+'"'));
  assert.ok(order.every((x,i)=>x>=0&&(i===0||x>order[i-1])));
  assert.doesNotMatch(body,/Connector Permissions|App Permissions/);
  assert.ok(body.indexOf('uiLabel("Voice Data"')<body.indexOf("System speech recognition may use"));
});

test("literal audio and navigation icons cannot silently fall back to help",()=>{
  const {iconRegistry,literalIconViolations}=require("../scripts/global-ui-audit.cjs");
  const ids=iconRegistry(read(main+"core/design/AksaraVectorIcons.kt"),read(main+"core/design/HumanisticArtwork.kt"));
  const file=main+"feature/chat/VoiceNotesContent.kt";
  for(const id of ["history","audio-play","volume","nararouter","stop"])assert.ok(ids.has(id),id);
  assert.deepEqual(literalIconViolations(file,'AudioControl("history", label, action)',ids),[]);
  assert.deepEqual(literalIconViolations(file,'AksaraIcon("missing-test-icon", Modifier)',ids),["unregistered-icon:missing-test-icon"]);
});
