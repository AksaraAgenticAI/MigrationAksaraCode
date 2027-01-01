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
    ['private val appearancePresets=listOf("79B9EF")',"arbitrary-swatch"],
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
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  assert.match(settings,/preferredHeight = androidx\.compose\.ui\.unit\.Dp\.Unspecified,open=true/);
});
test("Focus and spring motion remain global across Chat, Dashboard, Voice, Cortex and native windows",()=>{
  const motion=read(main+"core/design/AksaraMotion.kt");
  assert.match(motion,/fun aksaraModalFocusProgress/);
  assert.match(motion,/fun Modifier\.aksaraAttachmentEntrance/);
  assert.match(motion,/ValueAnimator\.areAnimatorsEnabled/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/AksaraModalFocusLayer\(todayBackdrop,dashboardFocus/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/AksaraModalFocusLayer\(scene,\{pages\.focus\.value\}/);
  assert.match(read(main+"feature/today/TodayScreen.kt"),/AksaraModalFocusLayer\(scene,detailFocus/);
  assert.match(read(main+"feature/voice/VoiceScreen.kt"),/AksaraModalFocusLayer\(voiceScene,voiceFocus/);
  assert.match(require("./lib/ui-source.cjs").cortexWorkspace(),/AksaraModalFocusLayer\(scene,modalFocus/);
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
  for(const file of ["ProviderHealthContent.kt","PersonalProviderContent.kt","McpAdaptiveContent.kt"]){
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
  const cortex=require("./lib/ui-source.cjs").cortexWorkspace();
  const voice=read(main+"feature/voice/VoiceScreen.kt");
  assert.match(chat,/val todayBackdrop=if\(flatTheme\) flatTodayBackdrop else workspaceBackdrop/);
  assert.match(chat,/val scene = if\(flatTheme\) rootScene \?: localScene else backdrop/);
  assert.match(chat,/aksaraModalForeground\(dashboardFocusVisible && !flatTheme\)/);
  assert.match(chat,/aksaraModalForeground\(\(pageFocusCovers\|\|thinkingFocusCovers\) && !flatTheme\)/);
  assert.match(chat,/AksaraModalFocusLayer\(scene,\{thinkingFocus\.value\}/);
  assert.match(dashboard,/val scene=if\(flatTheme\) flatScene else wallpaperBackdrop/);
  assert.match(cortex,/val scene = if\(flatTheme\) rootScene \?: localScene else backdrop/);
  assert.match(voice,/val voiceScene=if\(flatTheme\) flatVoiceScene else voiceBackdrop/);
  for(const code of [chat,dashboard,cortex,voice]){
    assert.match(code,/aksaraModalForeground\(/);
    assert.match(code,/flatTheme && [^\n]*hazeSource\((?:scene|workspaceScene|todayBackdrop|voiceScene)\b/);
  }
});
test("Dashboard detail sections and tiles use borderless non-optical rows",()=>{
  const screen=read(main+"feature/today/TodayScreen.kt");
  const detail=read(main+"feature/today/TodayDetailWindows.kt");
  assert.match(screen,/radius=19\.dp,role=LiquidGlassRole\.Row,border=Color\.Transparent/);
  assert.match(detail,/radius=16\.dp,role=LiquidGlassRole\.Row,\s*border=Color\.Transparent/);
  assert.doesNotMatch(detail,/AksaraModalStyle\.border|border=if\(date==selected\)/);
  // The selectors share one cream track, whether they stand alone or inside a page.
  assert.match(read(main+"feature/chat/AksaraModeSegments.kt"),/surfaceTint=if\(AksaraThemeState\.isDefault\)null else AksaraThemeState\.secondarySurface/);
});

test("Post-release refinement keeps fixed directories, direct setup and shared provider icons",()=>{
  const mcp=read(main+"feature/chat/McpAdaptiveContent.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const glyph=read(main+"feature/chat/AdaptiveProviderGlyph.kt");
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
  assert.match(settings,/initialSection in setOf\("memory-summary","core-memory"\)/);
  assert.match(settings,/AksaraSettingsLine\(uiLabel\("Clear Memory","Kosongkan Memori"\),"trash",null,Modifier\.aksaraBouncyClick\(enabled=canEdit\)\{confirmClearMemory=true\},canEdit,AksaraSemanticColour\.error\)/);
  assert.match(settings,/if\(confirmClearMemory\)AksaraConfirmDialog\("Clear Memory"[\s\S]*?\{confirmClearMemory=false\},onClearMemory,destructive=true\)/);
  const screen=read(main+"feature/chat/AksaraScreen.kt");
  const overlay=read(main+"feature/chat/AksaraOverlay.kt");
  const memoryOwner=read(main+"feature/chat/ChatViewModel.kt");
  assert.match(screen,/onClearMemory=vm::clearMemory/);
  assert.match(overlay,/onClearMemory=onClearMemory/);
  assert.match(memoryOwner,/fun clearMemory\(\) = setMemoryInternal\(false,""\)/);
  assert.match(fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraMemoryContent.kt"),"utf8"),/AksaraSettingsSwitch\(uiLabel\("Memory","Memori"\),state\.memoryEnabled,\{onMemory\(it,state\.memoryNotes\)\},state\.loaded&&!state\.busy/);
  assert.ok(glyph.includes('Modifier.align(Alignment.Center).size(ProviderListIconSize)'));
});

test("Dashboard uses the shared glass, motion and focus and has no card chevrons or decoration",()=>{
  const panel=read(main+"feature/dashboard/DashboardPanel.kt");
  assert.match(panel,/role=LiquidGlassRole\.Modal,border=Color\.Transparent/);
  assert.match(panel,/role=LiquidGlassRole\.Row,border=Color\.Transparent/);
  assert.match(panel,/AksaraModalFocusLayer\(dialogScene,dialogFocus/);
  assert.match(panel,/fluidityBackProgress\(/);
  assert.doesNotMatch(panel,/arrow-right|chevron|Haze(?:Blur)?Style|RuntimeShader|Dialog\(onDismissRequest/);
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
  assert.match(screen,/aksaraModalForeground\(registeredFocusVisible\)/);
  assert.match(screen,/AksaraRegisteredModalHost\(modalRegistry,workspaceBackdrop,registeredFocus\)/);
  assert.doesNotMatch(activity,/Dialog\(/);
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
  assert.match(adaptive,/uiStatusLabel\(status\),aiModelStatusInk\(status\)/);
  assert.match(voice,/AksaraText\(uiStatusLabel\(label\),size=12f,color=AksaraSemanticColour.status\(label\)/);
  assert.match(cortex,/Text\(uiStatusLabel\(s.status\),color=aksaraMotionColor\(AksaraSemanticColour.status\(s.status\)\)/);
});


test("Global visual policy reaches real workspace backing, native text and metric roles",()=>{
  const policy=read(main+"core/design/AksaraVisualPolicy.kt");
  const design=read(main+"core/design/AksaraDesign.kt");
  const wallpaper=read(main+"feature/chat/ChatWallpaper.kt");
  const markdown=read(main+"core/design/FluidityMarkdown.kt");
  const notification=read(main+"feature/chat/AksaraNotificationSettings.kt");
  const palette=read("android-native/integrations/look/src/main/java/my/aksara/look/AksaraLook.kt");
  for(const [role,color] of Object.entries({lightBackground:"FFF5F1EB",lightSurface:"FFFFFCF8",lightSecondarySurface:"FFE9E2D9",lightSelectedSurface:"FFD1C6B8",lightPrimary:"FF211E1B",lightSecondary:"FF514A43",lightMuted:"FF554E47"})){
    assert.match(palette,new RegExp("val "+role+" = Color\\(0x"+color+"\\)"));
    assert.ok(policy.includes("val "+role+"=AksaraPalette."+role),role);
  }
  for(const role of ["pageColor","surfaceColor","secondarySurfaceColor","selectedSurfaceColor"])assert.ok(palette.includes("val "+role+":Color"),role);
  assert.match(wallpaper,/if\(theme=="light"\)AksaraVisualPolicy\.lightBackground else Color\.Black/);
  assert.match(design,/LocalAksaraSurfaceColor provides textSurface/);
  assert.match(design,/tabularNums:Boolean=role==AksaraTypeRole\.METRIC/);
  assert.match(design,/optical=!locked&&selectedFamily!=FluidityTypography\.mono/);
  assert.match(markdown,/typeface=KeptTypefaces\.cut\([^\n]*AksaraVisualPolicy\.nativeBodyAxes\)/);
  assert.match(notification,/AksaraSettingsRow\(/);assert.doesNotMatch(notification,/fontSize|Text\(/);
});

test("Thinking Mode follows the owner-approved neutral status palette",()=>{
  const design=read(main+"core/design/AksaraDesign.kt");
  const status=design.slice(design.indexOf("fun status(label:String)"),design.indexOf("val disabled get()"));
  const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
  assert.match(status,/else->secondary/);
  assert.doesNotMatch(status,/"quick thinking"|"autonomous"|"deep reasoning"|0xFFF4C5D1|0xFF80CFC0|0xFFD6B2DB/);
  assert.match(status,/"failed","error","offline"/);
  assert.match(status,/"resource restricted","rate limited","cooldown","timeout"/);
  assert.match(thinking,/semantics\{selected=active==index\}/);
  assert.match(thinking,/\{AksaraChoiceMark\(active==index\)\}/);
});

test("retired neural overview stays removed while mounted provider glyph and vector controls remain",()=>{
 const glyph=read(main+"feature/chat/AdaptiveProviderGlyph.kt");
 const provider=read(main+"feature/chat/ProviderHealthContent.kt");
 const screen=read(main+"feature/chat/AksaraScreen.kt");
 assert.equal(fs.existsSync(path.join(root,main+"feature/chat/AdaptiveNeuralMotion.kt")),false);
 assert.doesNotMatch(glyph,/AdaptiveOrbitMotion|AdaptiveNeuralOverview|excursionGroup/);
 assert.match(glyph,/selectedProviderGlyph\(id,lastProvider,busy\)/);
 assert.match(provider,/AdaptiveProviderGlyph\(id,normalized,state\.providerRefreshing,state\.lastProvider,state\.busy,/);
 assert.match(screen,/AksaraIcon\("attach",Modifier\.size\(14\.dp\)/);
});

test("retired text icon and thinking icon helpers cannot re-enter the active controls",()=>{
 const design=read(main+"core/design/AksaraDesign.kt");
 const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
 const screen=read(main+"feature/chat/AksaraScreen.kt");
 assert.doesNotMatch(design,/leadingText/);
 assert.doesNotMatch(screen,/leadingText\s*=/);
 assert.doesNotMatch(thinking,/fun thinkingModeIcon|AksaraIcon\(thinkingModeIcon/);
 assert.match(thinking,/AksaraSettingsLine\(thinkingModeLabel\(id\),null,thinkingModeDescription\(id\),/);
 assert.match(thinking,/\{AksaraChoiceMark\(active==index\)\}/);
 assert.match(thinking,/semantics\{selected=active==index\}/);
});


test("Full tracked Android UI passes every existing pattern gate, including unchanged sources",()=>{
  const report=auditTracked();assert.ok(report.checked>0);
  assert.deepEqual(report.failures,[]);
});
test("Neutral ink accessors use theme-aware foreground and do not restore gold aliases",()=>{
 const design=read(main+"core/design/AksaraDesign.kt");
 assert.match(design,/val foregroundInk get\(\)=AksaraThemeState\.foreground/);
 assert.match(design,/val highlightInk get\(\)=AksaraThemeState\.foreground/);
 assert.doesNotMatch(design,/\bval gold get\(|\bval accent get\(/);
 assert.match(design,/color==AksaraColors\.foregroundInk \|\| color==AksaraUnifiedGlass\.highlightInk/);
});

test("All connector catalogue entries use bundled marks at the shared provider size",()=>{
  const catalog=read(main+"core/mcp/McpConnectorCatalog.kt");
  const artwork=read(main+"core/design/HumanisticArtwork.kt");
  const dialog=read(main+"feature/chat/AksaraConnectorsDialog.kt");
  const ids=[...catalog.matchAll(/Entry\("connector-([a-z]+)"/g)].map(m=>m[1]);
  assert.equal(new Set(ids).size,4);
  const targets=[];
  for(const id of ids){
    const match=artwork.match(new RegExp('"connector-'+id+'" to "([^"]+)"'));
    assert.ok(match,id);
    const asset=match[1];
    targets.push(asset);
    assert.ok(artwork.includes('"'+asset+'" to R.drawable.humanistic_'+asset.replace(/-/g,"_")),id);
  }
  assert.equal(new Set(targets).size,targets.length);
  for(const id of ["skills","mcp-plugins"]) assert.ok(!dialog.includes(`icon="${id}"`),id);
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.match(design,/iconSize:Dp\?=null, navigationInk:Boolean=false/);
  assert.ok(design.includes("contentColor,navigationInk=navigationInk)"));
  const buttons = [...dialog.matchAll(/AksaraButton\((item\.name),[^\n]+\n([^\n]+)/g)];
  assert.deepEqual(buttons.map(m=>m[1]),["item.name"]);
  for(const [,,params] of buttons){
    assert.equal((params.match(/\bicon\s*=/g)||[]).length,1);
    assert.equal((params.match(/\biconSize\s*=/g)||[]).length,1);
    assert.ok(params.includes("icon = item.id, iconSize = ProviderListIconSize"));
    assert.ok(params.includes("navigationInk = true"));
  }
});


test("post-176 refinement reuses the global selector and retains privacy controls",()=>{
  const selector=read(main+"feature/chat/AksaraModeSegments.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const privacy=read(main+"feature/chat/AksaraPrivacyDataControl.kt");
  const voice=read(main+"feature/voice/VoiceAudioPreferences.kt");
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.ok(selector.includes("AksaraGlobalSelector(labels,selected,enabled=enabled,onSelect=onSelect)"));
  for(const label of ["Microphone Mode","Captions"])assert.ok(settings.includes('AksaraCompactSelector(uiLabel("'+label+'"'));
  for(const label of ["Access Lock","Data Sharing","Voice Data"])assert.ok(privacy.includes('AksaraCompactSelector(uiLabel("'+label+'"'));
  assert.ok(voice.includes('AksaraCompactSelector(uiLabel("Audio Devices"'));
  assert.ok(privacy.includes("ConnectorSharingPolicy.set(context,mode)"));
  assert.ok(privacy.includes("SpeechFallbackConsent.set(context,choice==on)"));
  assert.ok(privacy.includes("activity.setVaultEnabled(choice==on)"));
  assert.ok(privacy.includes("activity.lockVault()"));
  assert.ok(design.includes("if(lens) Color.Transparent else Color(0x14FFFFFF)"));
  assert.ok(design.includes("val wallpaperOpticalBlur = 3.dp"));
  assert.ok(!design.includes("Color(0x550A1722)"));
  assert.ok(design.includes("const val modalFlatOpacity = .97f"));
  assert.ok(read(main+"feature/chat/AdaptiveMenuContent.kt").includes('THINKING->"Thinking Mode"'));
  assert.ok(!read(main+"feature/dashboard/DashboardModules.kt").includes('"Connectors"'));
});


test("visual hotfix keeps shared wallpaper optics and the privacy order",()=>{
  const voice=read(main+"feature/voice/VoiceScreen.kt");
  const settings=read(main+"feature/chat/AksaraSettings.kt");
  const privacy=read(main+"feature/chat/AksaraPrivacyDataControl.kt");
  assert.ok(voice.includes("ChatWallpaper(Modifier.fillMaxSize().hazeSource(voiceBackdrop))"));
  assert.ok(!voice.includes("voiceGlassStyle"));
  const menu=settings.slice(settings.indexOf('AksaraAccountCard {'),settings.indexOf("when(expanded) {"));
  assert.ok(menu.includes('uiLabel("Privacy"'));
  const body=privacy.slice(privacy.indexOf('    Column(Modifier.fillMaxWidth()'),privacy.indexOf('@Composable private fun PrivacyNote'));
  const order=["Access Lock","Context Sharing","ILMU Voice Data","Voice Data","Data Sharing","Read full policy","Delete Local Chat Data"].map(x=>body.indexOf('uiLabel("'+x+'"'));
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

test("No text in the app is smaller than 10",()=>{
  const small=[];
  const walk=dir=>{for(const entry of fs.readdirSync(dir,{withFileTypes:true})){
    const file=path.join(dir,entry.name);
    if(entry.isDirectory())walk(file);
    else if(file.endsWith(".kt"))fs.readFileSync(file,"utf8").split("\n").forEach((line,index)=>{
      if(/\b(?:size|fontSize)\s*=[^,)]*(?:\)|\belse\s|=\s*)\s*[1-9](?:\.\d+)?(?:f\b|\.sp\b)/.test(line))small.push(file+":"+(index+1)+" "+line.trim().slice(0,120));
    });
  }};
  for(const dir of ["android-native/app/src/main/java","android-native/app/src/cortex/java"])walk(path.join(root,dir));
  assert.deepEqual(small,[]);
});

test("Glass controls share the unfiltered scene and preserve flat-theme fallbacks",()=>{
  const design=read(main+"core/design/AksaraDesign.kt");
  const selectors=read(main+"feature/chat/AksaraModeSegments.kt");
  const workspace=read(main+"feature/chat/AksaraWorkspaceNavigation.kt");
  assert.match(design,/val detail = \(material == LiquidGlassRole.Row \|\| material == LiquidGlassRole.Content\) &&\s*surfaceTint == null/);
  assert.match(design,/val clearDetail = detail && \(useShader \|\| windowGlass\)/);
  assert.match(design,/if\(clearDetail\) Color.Transparent/);
  assert.match(design,/fun AksaraSelectionLens[\s\S]*?background\(flat\)[\s\S]*?AksaraGlassSurface\(modifier/);
  assert.doesNotMatch(design,/background\(Color.White.copy\(alpha=\.26f\*strength/);
  const lens=design.slice(design.indexOf("fun AksaraSelectionLens"),design.indexOf("fun Modifier.aksaraGlassLift"));
  assert.doesNotMatch(lens,/\.aksaraGlassLift\(|\.aksaraGlassRim\(|drawOutline\(/);
  assert.match(lens,/fallbackRimStrength=1\.8f\*strength/);
  assert.match(design,/val rim=AksaraThemeState\.isDefault&&!optical&&!useShader&&!windowGlass&&/);
  assert.match(workspace,/fun WorkspaceBottomNavigation[\s\S]*AksaraGlassSurface\([\s\S]*role=LiquidGlassRole.Floating/);
  for(const orientation of ["true","false"])
    assert.ok(selectors.includes("AksaraSelectionLens(Modifier.liquidSpan(span,vertical="+orientation));
  assert.match(selectors,/if\(glass\) AksaraSelectionLens\(thumb/);
  assert.match(selectors,/AksaraSelectionLens\(Modifier.matchParentSize\(\)/);
});

test("Inventory Android optical routes including native layouts and integration patches",t=>{
  const tracked=require("node:child_process").execFileSync("git",["ls-files","-z","--","android-native"],{cwd:root,encoding:"utf8",maxBuffer:32*1024*1024}).split("\0");
  const domains=new Map();
  const review=[];
  let indicators=0;
  for(const file of tracked){
    const route=file.match(/^android-native\/(?:app\/src\/(main|cortex)|integrations\/([^/]+))\/.+\.(kt|java|xml|patch)$/);
    if(!route)continue;
    const key=route[1]||route[2];
    if(!domains.has(key))domains.set(key,{files:0,shared:0});
    const counts=domains.get(key);
    counts.files++;
    const raw=read(file);
    const source=file.endsWith(".patch")?raw.split("\n").filter(line=>line.startsWith("+")&&!line.startsWith("+++")).join("\n"):raw;
    if(/AksaraGlassSurface|AksaraSelectionLens|aksaraGlass\(|aksaraPane\(|GlassDrawable|GlassSurface\(|AksaraGlobalSelector|AksaraCompactSelector|AksaraSettingsSwitch|aksaraSwitchThumb/.test(source))counts.shared++;
    if(/\.blur\(|createBlurEffect\(|\.hazeBlur\(|tabIndicatorColor=|\.background\(Color\.White\.copy\(alpha/.test(source))review.push(file);
    if(key==="newpipe" && file.endsWith(".xml") && source.includes('app:tabIndicator="@drawable/aksara_tab"')){
      indicators++;
      assert.doesNotMatch(source,/app:tabIndicatorColor="@color\/aksara_tab_color"/,file);
    }
  }
  t.diagnostic(JSON.stringify({domains:Object.fromEntries(domains),review,indicators}));
  assert.ok(indicators>=4);
  const overlay="android-native/integrations/newpipe/overlay/app/src/main/";
  assert.match(read(overlay+"res/drawable/aksara_tab.xml"),/org\.schabi\.newpipe\.aksara\.GlassDrawable/);
  assert.match(read(overlay+"java/org/schabi/newpipe/aksara/GlassDrawable.kt"),/indicator.callback = strip/);
  // The selected tab is the shared cream in Light; white lay unseen on its white strip.
  assert.match(read(overlay+"res/drawable/aksara_tab.xml"),/app:glassColor="\?attr\/aksaraSelection"/);
  assert.match(read(overlay+"res/values/aksara.xml"),/name="aksara_tab_color_light">#D1C6B8</);
  assert.match(read("android-native/integrations/newpipe/patches/0009-light-selection.patch"),/^\+\s*<item name="aksaraSelection">@color\/aksara_tab_color_light</m);
  for(const key of ["main","cortex","look","newpipe","mochy","browser","warden","concat"])
    assert.ok(domains.get(key)?.shared>0,"No shared glass reference in "+key);
});
test("Stage 4: Colors removed, stored swatches cleared idempotently, automatic ink only",()=>{
 const customize=read(main+"feature/chat/AksaraCustomize.kt");
 assert.doesNotMatch(customize,/appearancePresets|ColorEditor|"colors"|Icon Color|Font Color/);
 const appearance=read(main+"core/design/AksaraAppearance.kt");
 assert.match(appearance,/retiredSwatchKeys=listOf\("icon","accent","custom_icon_ink","custom_font_ink"/);
 assert.match(appearance,/if\(prefs\.getBoolean\("automatic_ink_v1",false\)!=true \|\| retiredSwatchKeys\.any\{prefs\.contains\(it\)\}\)/);
 const application=read(main+"AksaraApplication.kt");
 assert.match(application,/if\(processSuffix\(\).isEmpty\(\)\) \{[\s\S]*?RestoreRecovery.start\(this\)[\s\S]*?if\(RestoreRecovery.state.value==RestoreRecovery.State.READY\)\s*migrateRetiredAppearanceSwatches\(this\)/);
 const recovery=read(main+"feature/backup/RestoreRecovery.kt");
 assert.match(recovery,/journal.rollback[\s\S]*?migrateRetiredAppearanceSwatches\(context\)[\s\S]*?mutable.value=State.READY/);
 assert.doesNotMatch(appearance,/fun colors\(|storedAppearanceInk|restoreAppearanceInk/);
 assert.match(appearance,/uiIconAccent\(\):Color = AksaraThemeState\.foreground/);
 const snapshot=read(main+"core/design/AppearanceSnapshotProvider.kt");
 assert.doesNotMatch(snapshot,/values\["(?:icon|accent)"\]/);
 assert.match(snapshot,/putBoolean\("customFontInk",false\);putBoolean\("customIconInk",false\)/);
 const backup=read(main+"feature/backup/BackupContent.kt");
 assert.doesNotMatch(backup,/"(?:icon|accent|custom_icon_ink|custom_font_ink)" to [SB]/);
});
test("Stage 4: Stream forced to global appearance in overlay and patches",()=>{
 const screens=read("android-native/integrations/newpipe/overlay/app/src/main/java/org/schabi/newpipe/aksara/AksaraScreens.kt");
 assert.doesNotMatch(screens,/takeUnless \{ AksaraLook\.fixed \}/);
 const p4=read("android-native/integrations/newpipe/patches/0004-aksara-look.patch");
 assert.match(p4,/AksaraLook\.setFixed\(false\)/);
 assert.doesNotMatch(p4,/setFixed\(!getSelectedThemeKey/);
 assert.match(p4,/AksaraLook\.getCurrent\(\)\.getTheme\(\) == AksaraLook\.Theme\.LIGHT/);
 const p7=read("android-native/integrations/newpipe/patches/0007-shared-material-appearance.patch");
 assert.match(p7,/AksaraLook\.fixed = false/);
 assert.match(p7,/No Theme selector: Stream follows Aksara global appearance/);
 assert.match(p7,/appearance_settings\.xml/);
 assert.match(p7,/isLightThemeSelected[\s\S]*?AksaraLook\.getUsesDarkGlassInk\(\)/);
 assert.match(p7,/^-.*title = stringResource\(Res\.string\.theme_title\)/m);
 assert.doesNotMatch(p7,/fixed = theme !=|THEME_LIGHT -> aksaraLightScheme|THEME_BLACK -> aksaraBlackScheme/);
 const contract=read("docs/GLOBAL_UI_DESIGN_CONTRACT.md");
 assert.match(contract,/Stream is forced to inherit Aksara's global appearance/);
 assert.match(contract,/Tone\.GOLD.*content colour, not UI chrome/s);
 const brain=JSON.parse(read("contracts/aksara-brain.json"));
 assert.doesNotMatch(JSON.stringify(brain),/lapan swatch|tetapan Theme di dalamnya boleh menetapkan/);
});

test("No tap in Aksara flashes a sharp rectangle",()=>{
  // A bare clickable draws the platform's square highlight over whatever shape is under it.
  const bare=[];
  for(const file of require("node:child_process").execFileSync("git",["ls-files","-co","--exclude-standard",main],{cwd:path.resolve(__dirname,".."),encoding:"utf8"}).split("\n")){
    if(!file.endsWith(".kt")||file.endsWith("AksaraMotion.kt"))continue;
    read(file).split("\n").forEach((line,i)=>{if(/\.(?:clickable|combinedClickable)\s*[({]/.test(line)&&!/indication\s*=\s*null|MutableInteractionSource\(\) \}, null\)|enabled\s*=\s*false/.test(line))bare.push(file+":"+(i+1));});
  }
  assert.deepEqual(bare,[]);
  for(const app of ["browser","concat","mochy"]){
    const dir="android-native/integrations/"+app+"/patches/",name=require("node:fs").readdirSync(path.resolve(__dirname,"..",dir)).find(f=>f.endsWith("soft-touch.patch"));
    assert.match(read(dir+name),/LocalIndication provides/,app);assert.match(read(dir+name),/aksaraTouch\(\)/,app);
  }
});
