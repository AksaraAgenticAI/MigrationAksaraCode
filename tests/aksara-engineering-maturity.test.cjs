const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "..");
const read = p => fs.readFileSync(path.join(root,p),"utf8");
const main = "android-native/app/src/main/java/my/aksara/nativeapp/";
const cortex = "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt";
test("Deep Ocean uses valid Android resource name and exact uploaded bytes", () => {
  const asset = "android-native/app/src/main/res/drawable-nodpi/";
  assert.equal(fs.existsSync(path.join(root,asset,"105111.jpg")),false);
  const crypto = require("node:crypto");
  const bytes = fs.readFileSync(path.join(root,asset,"aksara_ocean.jpg"));
  const blob = crypto.createHash("sha1").update("blob "+bytes.length+"\0").update(bytes).digest("hex");
  assert.equal(blob,"92fc9a40e81fca1180e3ef1b9a74b6f3221a3438");
  assert.deepEqual(bytes,fs.readFileSync(path.join(root,"android-native/aksara_ocean.jpg")));
  assert.match(read(main+"feature/chat/ChatWallpaper.kt"),/R\.drawable\.aksara_ocean/);
});
test("Cortex refreshed engineering onboarding retains consent and content; quick labels use white Inter", () => {
  const s = read(cortex);
  assert.doesNotMatch(s,/Text\("Cortex Initialization"/);
  for (const text of ["Your Engineering Workspace","Native ELF Loader without root access or PRoot","Native ELF Loader tanpa akses root atau PRoot","Native ELF Execution","Integrated Developer Toolchain","OpenCode & Hermes Agents","Local & Remote Workspaces","Persistent Storage","Background Execution","Setuju dan pasang","Awaiting Consent"]) assert.ok(s.includes(text),text);
  assert.ok(s.includes("Agree & Install"));
  assert.ok(s.includes('onAgree={vm.submit("agree")}'));
  assert.match(s,/label in setOf\("GitHub","Packages","Doctor","Storage"\)\) uiTextColor\(pale\)/);
  assert.match(s,/fontFamily=FluidityTypography.body,fontWeight=FontWeight\(AksaraVisualPolicy\.opticalWeight\(500\)\)/);
});
test("Motion timing retains shared tokens and protected literary scope", () => {
  const s = read(main+"core/design/AksaraMotion.kt");
  for(const text of ["pressMs=90","entranceMs=220","exitMs=180","LocalAksaraMotionLocked","aksaraAnimationsEnabled()"]) assert.ok(s.includes(text));
});

test("V40 uses shared Inter for UI headers and preserves literary typography and terminal mono",()=>{
  const font=fs.readFileSync(path.join(root,"android-native/app/src/main/res/font/inter_variable.ttf"));
  assert.ok(font.length>100000);
  assert.match(read(main+"core/design/AksaraFluidity.kt"),/R\.font\.inter_variable/);
  assert.match(read(main+"feature/chat/OfficialPluginsDialog.kt"),/AksaraDialogHeader\(/);
  assert.match(read(main+"feature/chat/AksaraGlassModal.kt"),/weight=600,[\s\S]*?family=if\(LocalAksaraMotionLocked.current\)FluidityTypography.literaryDialog else FluidityTypography.dialog/);
  assert.match(read(main+"core/design/FluidityMarkdown.kt"),/if\(terminalOutput\)my\.aksara\.nativeapp\.R\.font\.jetbrains_mono_regular/);
});
test("Nous catalog retains provenance and uses distinct local Humanistic artwork",()=>{
  const b=fs.readFileSync(path.join(root,"android-native/app/src/main/res/drawable-nodpi/nous_research_mark.png"));
  assert.equal(require("node:crypto").createHash("sha1").update("blob "+b.length+"\0").update(b).digest("hex"),"f915fdcfd2a290f7096871643f3638dbd8a8912c");
  assert.match(read(main+"feature/chat/OfficialOrganizationMark.kt"),/"Nous Research" to "org-nous-research"/);
  assert.match(read(main+"core/design/HumanisticArtwork.kt"),/"org-nous-research" to R\.drawable\.humanistic_org_nous_research/);
});
test("Resource-aware inference admission and release preserve cancellation",()=>{
  const s=read(main+"core/network/NativeInferenceScheduler.kt");
  assert.match(s,/coerceIn\(1,2\)/);
  assert.match(s,/finally/);
  assert.match(s,/ensureActive\(\)/);
  assert.match(read(main+"feature/chat/ChatViewModel.kt"),/NativeInferenceScheduler.configure \{ NativeResourceGovernor.parallelism\(app\) \}/);
});


test("Today and workspace switches use direct navigation without slide or full header glass",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),n=read(main+"feature/chat/AksaraWorkspaceNavigation.kt");
  const top=s.split('testTagCompat("topbar")')[1].split('WorkspaceIslandSlot(false,state,onStop)')[0];
  assert.match(s,/val todayPage = 0/);
  assert.doesNotMatch(s,/HorizontalPager|rememberPagerState|todayEnabled/);
  assert.match(s,/val page=currentPage/);
  assert.match(s,/workspaceState.SaveableStateProvider\(page\)/);
  assert.match(s,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.match(s,/onOpenToday=\{navigateDashboard\(todayPage\)\}/);
  assert.match(top,/focus.clearFocus\(\);keyboard\?\.hide\(\);onOpenToday\(\)/);
  assert.deepEqual([...top.matchAll(/WorkspaceHeaderIcon\("(menu|search|grid|settings)"/g)].map(x=>x[1]),["menu","search","grid","settings"]);
  assert.match(top,/AksaraWorkspaceSwitch\(false/);
  assert.doesNotMatch(top,/oleh Shaiful Ridhwan|AksaraGlassSurface/);
  assert.match(n,/aksaraMotionClick\(selected=selected/);
  assert.match(n,/sharedPosition\?\.value/);
  assert.match(s,/LocalWorkspaceSelection provides workspaceSelection/);
  assert.match(s,/if\(todayOpen\) TodayScreen/);
  assert.doesNotMatch(n,/surfaceTint=AksaraUnifiedGlass.userBubble/);
});
test("Dashboard retains its five remaining destinations, ocean and freshness; prayer countdown is detail-only",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), d=read(main+"feature/today/TodayDetailWindows.kt");
  for(const key of ["clock","weather","prayer","crypto","development"])assert.ok(s.includes('detailWindow="'+key+'"'),key);
  assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(wallpaperBackdrop\),ocean=true\)/);
  assert.doesNotMatch(s,/AksaraText\("Kalendar Malaysia"|AksaraText\("Cuaca & Lokasi"|Seterusnya: /);
  assert.match(s,/val upcoming=name==countdown\?\.first/);
  assert.match(s,/detectVerticalDragGestures/);
  assert.match(s,/val coins=dashboard\.crypto\?\.value\.orEmpty\(\)\.associateBy\{it\.symbol\}/);
  assert.match(s,/listOf\("BTC","ETH","SOL"\)\.forEach \{ symbol ->\s*val coin=coins\[symbol\]/);
  assert.match(s,/AksaraText\(symbol,[\s\S]*?coin\?\.usd\?\.let\(::money\)\?:"—"[\s\S]*?if\(coin!=null\)CryptoChangeText\(coin\.change24h,[\s\S]*?else AksaraText\("—"/);
  assert.match(s,/TodayFreshness.STALE/);
  assert.match(d,/PrayerDetail\(prayer,monthly,clock.toLocalTime\(\),onPrayerZoneSelected\)/);
  assert.match(d,/nextPrayer\(data,now,uiLabel\("en","ms"\)=="en"\)/);
  assert.match(d,/prayerTimelineProgress\(data,now\)/);
});
test("Header lens is scoped and Code content shares the assistant message bubble material",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"), c=read(cortex);
  const d=read(main+"core/design/AksaraDesign.kt"), f=read(main+"core/design/AksaraFluidity.kt");
  assert.doesNotMatch(read(main+"feature/chat/AksaraWorkspaceNavigation.kt"),/refractionScale=\.35f/);
  assert.match(s,/role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent/);
  assert.match(c,/role=LiquidGlassRole\.Bubble,border=Color\.Transparent,bubbleTint=AksaraUnifiedGlass\.assistantBubble/);
  assert.match(d,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=\.94f\)/);
  assert.match(d,/refractionScale:Float=1f/);
  assert.match(f,/band\*0.72\*bevel\*strength/);
});
test("Cortex engine selector shares floating glass press feedback and a neutral active tint",()=>{
  const s=read(cortex), m=read(main+"core/design/AksaraMotion.kt");
  const selector=s.split("private fun CortexEngineSelector(")[1].split("private fun CortexAgentSlotPreview(")[0];
  assert.match(selector,/aksaraBouncyClick\(onClick=\{expanded=true\}\)/);
  assert.match(selector,/DropdownMenu\(\s*expanded=expanded/);
  assert.match(selector,/role=LiquidGlassRole\.Floating,[\s\S]*?border=Color\.Transparent/);
  assert.doesNotMatch(selector,/refractionScale=\.35f/);
  assert.match(selector,/AksaraUnifiedGlass\.primary\.copy\(alpha=\.15f\)/);
  assert.doesNotMatch(selector,/Role\.Tab|drawLine\(|border=outline|gold/);
  assert.match(m,/val pressed by interaction\.collectIsPressedAsState\(\)/);
  assert.match(m,/pressLayer\.clickable\([\s\S]*?interactionSource=interaction/);
  assert.match(m,/hapticFeedback&&selected!=true/);
});

test("Today has one direct workspace route, one overlay host and five shared glass tiles",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), c=read(main+"feature/chat/AksaraScreen.kt");
  assert.equal((s.match(/TodayCard\(Modifier/g)||[]).length,5);
  assert.match(s,/modifier\.aksaraBouncyClick\(onClick=onClick\)/);
  assert.match(s,/role=LiquidGlassRole\.Row,border=Color\.Transparent,content=content/);
  assert.doesNotMatch(s,/var showLocationDialog/);
  assert.match(s,/val showLocationDialog=detailWindow=="location-permission"/);
  assert.doesNotMatch(s,/TutorialScreen|detailWindow=="tutorial"/);
  assert.match(s,/val scene=if\(flatTheme\) flatScene else wallpaperBackdrop/);
  assert.match(s,/aksaraModalForeground\(!flatTheme && active && \(detailWindow!=null \|\| detailFocus>\.001f\)\)/);
  assert.match(s,/if\(flatTheme && [^\n]*hazeSource\(scene\)/);
  assert.match(s,/CompositionLocalProvider\(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress\)/);
  assert.match(s,/LocalFluidityIme provides imeOpen/);
  assert.match(s,/val feedActive=active && resumed/);
  assert.match(s,/LaunchedEffect\(feedActive,epoch,refreshTick,permissionLocation,manualPrayerZone,clock.toLocalDate\(\)\)/);
  assert.match(s,/LaunchedEffect\(permissionLocation\)/);
  assert.match(s,/var dragDown=0f/);
  assert.doesNotMatch(s,/var dragDown by remember/);
  assert.match(c,/TodayScreen\(active=true/);
  assert.match(c,/if\(todayOpen\) TodayScreen\(active=true,onBack=\{todayOpen=false\}/);
  assert.match(c,/screenActive=currentPage==chatPage && !todayOpen/);
  assert.match(s,/AksaraDialogHeader\("Dashboard",onBack=onBack\)/);
  assert.match(c,/enabled=screenActive && overlay!=null/);
});
test("Today tutorial and calendar use the new interaction system and current navigation guide",()=>{
  const t=read(main+"feature/today/TutorialScreen.kt"),d=read(main+"feature/today/TodayDetailWindows.kt"),r=read(main+"feature/today/TutorialRegistry.kt");
  assert.doesNotMatch(t,/\bclickable\(/);
  assert.doesNotMatch(d,/\bclickable\(/);
  assert.match(t,/aksaraBouncyClick\(onClick=onClick\)/);
  assert.match(d,/aksaraBouncyClick\(enabled=date!=null\)/);
  assert.match(t,/AksaraDialogHeader\(/);
  assert.match(d,/AksaraDialogHeader\(/);
  assert.match(t,/fluidityBackProgress\(enabled=true/);
  assert.match(r,/Tekan ikon menu di kiri header Chat untuk Dashboard\./);
  assert.match(r,/Gunakan tab Chat \| Code untuk bertukar ruang kerja\./);
  assert.match(r,/Buka Tutorial Library daripada Dashboard\./);
  assert.match(r,/Buka kad waktu solat untuk countdown, progress/);
  assert.doesNotMatch(r,/Akses swipe Today ditangguhkan/);
});

test("Unified experience keeps appearance preferences isolated and protected foundation fixed",()=>{
  const a=read(main+"core/design/AksaraAppearance.kt"),u=read(main+"feature/chat/AksaraCustomize.kt"),d=read(main+"core/design/AksaraDesign.kt"),w=read(main+"feature/chat/ChatWallpaper.kt");
  assert.match(a,/language:String="en"/);
  assert.match(a,/iconHex:String="F4F7FB"/);
  assert.match(a,/accentHex:String="F4F7FB"/);
  assert.match(a,/wallpaper:String="the_quiet_between_tides"/);
  assert.doesNotMatch(a,/twilight_butterfly_meadow/);
  assert.doesNotMatch(u,/twilight_butterfly_meadow|Twilight Butterfly Meadow/);
  assert.match(a,/builtInWallpaperIds/);
  assert.match(a,/getSharedPreferences\("aksara_appearance_v1"/);
  assert.match(a,/Regex\("\[0-9A-F\]\{6\}"\)/);
  assert.match(a,/clean=="000000" \|\| it.luminance\(\)>=.32f/);
   assert.match(a,/migratedAppearanceHex/);
   assert.match(u,/"000000","F4F7FB"/);
  assert.match(a,/AtomicFile\(photo\)/);
  assert.match(a,/inJustDecodeBounds=true/);
  assert.match(a,/maxOf\(bounds.outWidth,bounds.outHeight\)\/sample>2400/);
  assert.match(a,/bitmap.recycle\(\)/);
  assert.match(a,/fun reset\(\)\{apply\(AksaraAppearance/);
  assert.match(u,/AksaraCustomizeTitle\("language"\)/);
  assert.match(u,/AksaraCustomizeTitle\("colors"\)/);
  assert.match(u,/AksaraCustomizeTitle\("wallpaper"\)/);
  assert.match(u,/controller.importPhoto\(uri\)/);
  assert.doesNotMatch(u,/"Typography"|Glass Appearance|Motion Profiles|Haptic Profiles|Search Settings/);
  assert.match(w,/state\?\.wallpaper=="custom"/);
  assert.match(w,/R.drawable.aksara_ocean/);
  assert.match(w,/R.drawable.veil_of_clouds/);
  assert.match(u,/"Veil of Clouds"/);
  assert.doesNotMatch(u,/"Deep Ocean"/);
  assert.match(d,/LocalAksaraMotionLocked.current/);
  assert.match(d,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=\.94f\)/);
});
test("Unified header and Settings use actual Back icon and no decorative arrows or dividers",()=>{
  const m=read(main+"feature/chat/AksaraGlassModal.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),u=read(main+"feature/chat/AksaraCustomize.kt");
  assert.match(m,/Modifier.align\(Alignment.Center\).padding\(horizontal=48.dp\)/);
  assert.match(m,/weight=600,[\s\S]*?family=if\(LocalAksaraMotionLocked.current\)FluidityTypography.literaryDialog else FluidityTypography.dialog/);
  assert.match(m,/Modifier.align\(Alignment.CenterStart\).size\(44.dp\).aksaraBouncyClick/);
  assert.match(m,/if\(dismiss==null\|\|!closeModal\)onBack\(\) else dismiss\(onBack\)/);
  const voice=read(main+"feature/chat/VoiceUiFoundation.kt"),intelligence=read(main+"feature/chat/AksaraIntelligencePanel.kt");
  assert.match(voice,/closeModal=!showHistory/);
  assert.match(voice,/if\(notes&&showHistory\)\{listen.stop\(\);showHistory=false\}else onClose\(\)/);
  assert.match(intelligence,/AksaraDialogHeader\(page,onBack=\{page=""\},closeModal=false\)/);
  assert.match(m,/AksaraIcon\("arrow-left",Modifier.size\(19.dp\)/);
  assert.match(s,/AksaraDialogHeader\(/);
  assert.match(s,/AksaraSettingsCluster \{/);
  assert.match(s,/AksaraCustomize\(customizePage,onPage=/);
  assert.doesNotMatch(s,/AksaraButton\("×"|AksaraButton\("‹"/);
  const row=u.split("fun AksaraSettingsRow(")[1].split("private val appearancePresets")[0];
  assert.match(row,/aksaraBouncyClick\(onClick=onClick\)/);
  assert.doesNotMatch(row,/arrow-right|HorizontalDivider/);
});
test("New Chat stays in Search while Session management is reached through Memory & Privacy",()=>{
  const s=read(main+"feature/chat/AksaraSearchHub.kt"),p=read(main+"feature/chat/AksaraSettings.kt"),c=read(main+"feature/chat/AksaraScreen.kt"),v=read(main+"feature/chat/ChatViewModel.kt");
  assert.match(s,/AksaraButton\(uiLabel\("New Chat","Chat Baharu"\),onNewMessage/);
  assert.doesNotMatch(s,/Manage Memory & Session|Urus Sesi & Memori/);
  assert.match(p,/MemoryNavigationRow\(uiLabel\("Session","Sesi"\),onSessions,enabled=canEdit\)/);
  assert.match(c,/attachmentLoading \|\| attachmentName!=null \|\| pluginLoading/);
  assert.match(c,/draft.isNotBlank\(\)&&!onSaveDraft\(draft\)/);
  assert.match(c,/else if\(onNewSession\(\)\)/);
  assert.match(c,/attachments.isNotEmpty\(\) \|\| attachmentLoading \|\| pendingRemoteSelection.isNotEmpty\(\)/);
  assert.match(v,/fun clearScreen\(\):Boolean/);
  assert.match(v,/if \(!state.value.loaded \|\| state.value.busy \|\| archiveMutation\) return false/);
  assert.match(v,/savedContext = savedContext.copy\(sessionFirstId = "", summary = "", summarizedThrough = 0, thoughtLedger = emptyList\(\)\)/);
});


test("unified dialog chrome has no optional subtitle or redundant tutorial footer",()=>{
  const m=read(main+"feature/chat/AksaraGlassModal.kt"),h=read(main+"feature/chat/AksaraHub.kt"),t=read(main+"feature/today/TutorialScreen.kt"),o=read(main+"feature/chat/AksaraOverlay.kt");
  assert.match(m,/fun AksaraDialogHeader\(title:String,onBack:\(\)->Unit,size:Float=19f,closeModal:Boolean=true,onSettings:\(\(\)->Unit\)\?=null\)/);
  assert.doesNotMatch(m,/subtitle:String|AksaraText\(subtitle/);
  assert.doesNotMatch(h,/subtitle=tool\.description/);
  assert.doesNotMatch(t,/subtitle=TutorialRegistry\.SUBTITLE|Panduan berdasarkan kod/);
  assert.doesNotMatch(o,/Autonomous reasoning, adaptive learning and code execution/);
  assert.match(o,/Preserve literary layout and dismissal; use the shared visual typography/);
  assert.match(o,/AudioControl\("arrow-left",uiLabel\("Back","Kembali"\),requestClose,diameter=37.dp\)/);
  assert.doesNotMatch(o,/AksaraButton\("Kembali",onClose|AksaraButton\("×",requestClose/);
});
test("one shared header and one parent route replace overlapping navigation chrome",()=>{
  const c=read(main+"feature/chat/AksaraScreen.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),a=read(main+"feature/chat/AksaraAdvancedSettings.kt"),t=read(main+"feature/today/TodayScreen.kt"),d=read(main+"feature/today/TodayDetailWindows.kt");
  assert.match(c,/fun dismissOverlay\(\)/);
  assert.match(c,/onBack=\{dismissOverlay\(\)\}/);
  assert.match(c,/AksaraOverlay\(overlay!!, state, onClose=\{dismissOverlay\(\)\}/);
  assert.match(c,/OfficialPluginsDialog\(onClose=\{dismissOverlay\(\)\}/);
  assert.doesNotMatch(s,/val tabs=listOf/);
  assert.match(s,/advancedPage->advancedTitle\?:/);
  assert.match(a,/onTitle\(selected\?\.title\?:group\.takeIf/);
  assert.doesNotMatch(a,/AksaraText\(selected\.title|AksaraText\(selected\.subtitle|AksaraText\(group,size=16f/);
  assert.match(t,/if\(detailWindow=="map"\)detailWindow="weather"/);
  assert.match(t,/onClose=\{detailWindow=if\(detailWindow=="map"\)"weather" else null\}/);
  assert.doesNotMatch(d,/AksaraButton\("[‹›<>]"/);
  assert.match(d,/contentDescription=previousMonth\},icon="arrow-left"/);
  assert.match(d,/contentDescription=nextMonth\},icon="arrow-right"/);
});
test("Studio and Voice pickers have exclusive presentation state",()=>{
  const s=read(main+"feature/studio/StudioWorkspace.kt"),v=read(main+"feature/voice/VoiceScreen.kt");
  assert.match(s,/var studioDialog by remember/);
  assert.match(s,/when\(studioDialog\)/);
  assert.doesNotMatch(s,/\b(showIdeas|showTemplates|showViewer|showSpeech|confirmClear)\b/);
  assert.match(s,/AksaraDialogHeader\(uiLabel\("Image Templates","Templat Imej"\)/);
  assert.match(v,/var voiceDialog by remember/);
  assert.doesNotMatch(v,/var (modePicker|stylePicker|routePicker|captionEditor) by remember/);
  assert.match(v,/fluidityBackProgress\(enabled=voiceDialog!=null/);
  assert.match(v,/LocalFluidityBackProgress provides pickerBack/);
  assert.match(v,/aksaraBouncyClick\(onClick=onClose\)/);
});


test("appearance separates icon color from accent and preserves semantic status",()=>{
  const r=read(main+"feature/chat/ReactiveControls.kt"),d=read(main+"core/design/AksaraDesign.kt"),a=read(main+"core/design/AksaraAppearance.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),q=read(main+"feature/chat/AksaraSearchHub.kt");
  assert.match(r,/if\(status==VoiceLinkState.IDLE \|\| status==VoiceLinkState.CONNECTING\) uiIconAccent\(\) else status.tone/);
  assert.match(r,/drawLine\(ink,/);
  assert.match(r,/val gold = uiIconAccent\(\)/);
  assert.match(r,/AksaraIcon\("adaptive-intelligence-pulse",Modifier\.size\(24\.dp\)/);
  assert.match(d,/neutralIcon->uiCustomIcon\(color\)/);
  assert.match(d,/LocalWorkspaceOpticsReady.current/);
  assert.match(a,/!LocalAksaraMotionLocked.current/);
  assert.ok(s.includes('uiLabel("Customize","Personalisasi")'));
  assert.ok(q.includes('Triple("Customize","palette"'));
  assert.doesNotMatch(s,/AksaraSettingsRow\(uiLabel\("Aksara Engineering"/);
  assert.ok(s.includes('AksaraSettingsRow(uiLabel("About"'));
  assert.ok(s.includes('AksaraAccountEntry { expanded="account" }'));
  const account=read(main+"feature/chat/AksaraLocalAccount.kt");
  assert.match(account,/fun AksaraAccountEntry[\s\S]*LocalAksaraAccount.current[\s\S]*LocalAccountAvatar/);
  assert.ok(q.includes('Triple("Account","user"'));
});


test("Cortex UI accent follows preferences without replacing status and terminal syntax colors",()=>{
  const c=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
  assert.match(c,/if\(selectedSlot==CortexSlot\.MAIN\) "Cortex Ubuntu" else if\(selectedSlot==CortexSlot\.OPENCODE\) "OpenCode-ZEN" else selectedSlot\.navigationLabel,\s*color=uiTextColor\(pale\)/);
  assert.ok(c.includes('AksaraIcon(icon,Modifier.size(16.dp),if(enabled) gold else muted)'));
  assert.ok(c.includes('AksaraSettingsRow("Storage","storage"'));
  const artwork=read(main+"core/design/HumanisticArtwork.kt");
   assert.match(artwork,/"cortex-folder" to "cortex-folder"/);
   assert.match(artwork,/"cortex-folder" to R\.drawable\.humanistic_cortex_folder/);
  assert.ok(c.includes('cursorBrush=SolidColor(uiTextColor(pale))'));
  assert.ok(c.includes('if(m.value.startsWith("-"))gold else green'));
  assert.match(c,/animateColorAsState\(AksaraSemanticColour\.status\(vm\.status\)/);
  assert.match(c,/val color=AksaraSemanticColour\.status\(health\)/);
  const design=read(main+"core/design/AksaraDesign.kt");
  assert.match(design,/object AksaraSemanticColour/);
  assert.match(design,/"failed","error","offline"/);
});

test("Maturity provider evidence, runtime journal and pressure-aware optics have explicit boundaries",()=>{
  const base="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
  const catalog=read(base+"CortexProviderCatalog.kt"),vault=read(base+"CortexProfileVault.kt"),controller=read(base+"CortexNativeAgentController.kt"),checkpoint=read(base+"CortexSessionCheckpoint.kt");
  const diag=read(main+"feature/chat/AksaraRuntimeDiagnostics.kt"),screen=read(main+"feature/chat/AksaraScreen.kt"),design=read(main+"core/design/AksaraDesign.kt");
  assert.match(catalog,/instanceFollowRedirects=false/);
  assert.match(catalog,/Catalog observed · inference not tested/);
  assert.match(catalog,/if\(slot==CortexSlot.OPENCODE\)info.model.removePrefix/);
  assert.match(vault,/AndroidKeyStore/);
  assert.match(vault,/AES\/GCM\/NoPadding/);
  assert.match(vault,/CortexProfileRoutes.validate/);
  assert.match(controller,/result.exit==0&&result.answer.isNotBlank\(\)/);
  assert.match(controller,/profile\?\.info\?\.id.orEmpty\(\)!=old.profileId/);
  assert.match(checkpoint,/put\("profileId",s.profileId\)/);
  assert.doesNotMatch(checkpoint,/put\("(secret|key|apiKey|prompt|answer)"/);
  assert.match(diag,/it.module in modules&&it.status in statuses/);
  assert.match(diag,/rows.count\{it.group=="poetry"\}==33/);
  assert.match(screen,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.match(design,/val primary get\(\)=AksaraThemeState\.saraPalette\?\.let\{Color\(it\.foreground\)\} \?: if\(AksaraThemeState\.isDefault\)Color\(0xFFF4F7FB\) else AksaraThemeState\.foreground/);
  assert.match(design,/val highlightInk get\(\)=AksaraThemeState\.saraPalette\?\.let\{Color\(it\.foreground\)\} \?: if\(AksaraThemeState\.isDefault\)Color\.White else AksaraThemeState\.foreground/);
});

test("Composer preserves one editor, focus-driven Main Chat and Cortex measured geometry",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),c=read(main+"feature/chat/AdaptiveComposerLayout.kt");
  const form=s.slice(s.indexOf('testTagCompat("composer-form")'),s.indexOf('AksaraModalFocusLayer(scene,modalFocus'));
  assert.match(s,/heightIn\(min=48.dp,max=164.dp\).testTagCompat\("composer-form"\)/);
  assert.match(form,/radius=composerRadius/);
  assert.match(s,/if\(composerExpanded\)20.dp else 24.dp/);
  assert.equal((form.match(/BasicTextField\(/g)||[]).length,1);
  assert.match(form,/singleLine=false,minLines=1,maxLines=Int.MAX_VALUE/);
  assert.match(form,/forceExpanded=composerExpanded/);
  assert.match(c,/val expanded=currentExpansion.value \?: \(!inlineOnly&&draft.isNotEmpty\(\)/);
  assert.match(c,/val inlineWidth=/);
  assert.match(c,/it.lineCount>1\|\|it.hasVisualOverflow/);
  assert.match(c,/if\(expanded\)w else inlineWidth/);
  assert.match(c,/field.placeRelative\(0,0\)/);
  assert.match(c,/maxH-controlsH-gap/);
  assert.match(c,/animateContentSize/);
});
test("V39 removes second header and moves voice and adaptive entry points without engine changes",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),o=read(main+"feature/chat/AksaraOverlay.kt"),u=read(main+"feature/chat/AksaraSettings.kt"),r=read(main+"feature/chat/ReactiveControls.kt");
  assert.doesNotMatch(s,/testTagCompat\("conversation-head"\)/);
  assert.match(s,/ComposerVoiceButton\(voiceIndicator,motionVisible=overlay==null,onHoldState=[\s\S]*?onHoldFinished=[\s\S]*?\)\{open\("voice-menu"\)\}/);
  assert.match(s,/"voice"->open\("voice-permission"\)/);
  const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
  assert.match(s,/ComposerThinkingLabel\(state\.mode,ThinkingActivity\.awaitingFirstReply\(state\)\)\{\s*if\(composerThinkingOpen\|\|composerThinkingPending\)\{composerThinkingPending=false;dismissComposerThinking\(\)\}\s*else \{focus.clearFocus\(\);keyboard\?\.hide\(\);composerThinkingPending=true\}/);
  assert.match(s,/LaunchedEffect\(imeOpen,composerThinkingPending,screenActive,overlay\)\{\s*if\(!screenActive\|\|overlay!=null\)composerThinkingPending=false\s*else if\(composerThinkingPending&&!imeOpen\)\{\s*androidx\.compose\.runtime\.withFrameNanos \{ \}\s*composerThinkingOpen=true;composerThinkingPending=false/);
  assert.match(s,/\.onFocusChanged\{composerFocused=it\.isFocused;if\(it\.isFocused\)\{autoFollow=true;composerThinkingPending=false;composerThinkingOpen=false;composerThinkingClosing=false\}\}/);
  assert.match(s,/ComposerThinkingPopover\(state,onRefresh,onDismiss=/);
 assert.match(thinking,/aksaraAttachmentEntrance\(/);
 assert.match(thinking,/ThinkingModeSelector\(state\.mode,!state\.busy,onMode\)/);
  assert.match(s,/"connection"->connectionParent.also/);
  assert.match(o,/AdaptiveAccessContent\(state,onRefresh[\s\S]*?onMode=onMode/);
  assert.doesNotMatch(o,/NativeThinkingContent\(state,onMode\)/);
  assert.doesNotMatch(o,/AdaptiveEntryRow\(state,showStatus=false\)/);
  const account=u.split('AksaraAccountEntry { expanded="account" }')[1].split('uiLabel("Customize"')[0];
  assert.match(account,/AdaptiveEntryRow\(state,showStatus=true,onClick=onAdaptive\)/);
  assert.match(r,/ProviderConnectionStatus.label\(state.providers\)/);
  assert.doesNotMatch(r,/onLongClickLabel="Adaptive AI"|onAdaptive:\(/);
});

test("Global foundation unifies UI heading families while preserving literary access protection",()=>{
 const f=read(main+"core/design/AksaraFluidity.kt"),h=read(main+"feature/chat/AksaraGlassModal.kt"),o=read(main+"feature/chat/AksaraOverlay.kt");
 assert.match(f,/val heading get\(\) = body/);
 assert.match(f,/val dialog get\(\) = body/);
 assert.match(f,/val literaryDialog by lazy/);
 assert.match(h,/weight=600/);
 assert.match(h,/else AksaraUnifiedGlass.primary/);
 assert.match(o,/family=if\(LocalFluidityEnabled.current\)FluidityTypography.dialog else AksaraTypography.body/);
 assert.match(o,/PERMANENT READ-ONLY · ACCESS DENIED/);
 assert.match(o,/AksaraIcon\("shield",Modifier.size\(29.dp\),Color\(0xffffa29c\)\)/);
 assert.match(f,/R\.font\.jetbrains_mono_regular/);
});

test("Phase II shares bounded adaptive message and composer geometry without changing terminal execution",()=>{
 const chat=read(main+"feature/chat/AksaraScreen.kt"),layout=read(main+"feature/chat/AdaptiveComposerLayout.kt"),metrics=read(main+"core/design/AdaptiveMessageMetrics.kt"),md=read(main+"core/design/FluidityMarkdown.kt"),search=read(main+"feature/chat/AksaraSearchHub.kt");
 const c=read(cortex),agent=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt");
 assert.match(layout,/val draft=currentDraft.value/);
 assert.match(layout,/fontSize:Float=11f/);
 assert.match(layout,/AksaraTypography.style\(refinedSize,AksaraVisualPolicy.precisionLine\(fontSize,18f,refinedSize\)/);
 assert.match(chat,/AksaraComposerPlaceholder\(\s*if\(AksaraThemeState\.experience==AksaraExperience\.SARA\)uiLabel\("Talk to me\.\.\.","Ceritakan pada saya\.\.\."\) else uiLabel\("Ask Aksara Anything\.\.\.","Tanya Aksara Apa Sahaja\.\.\."\),fontSize=11f\)/);
 assert.doesNotMatch(chat,/SaraAssistantToggle|saraMode|Ask Sara anything/);
 const composer=chat.slice(chat.indexOf('testTagCompat("composer-form")'),chat.indexOf("AksaraModalFocusLayer(scene,modalFocus"));
 assert.ok(composer.indexOf("attachment={")<composer.indexOf("editor={"));
 assert.ok(composer.indexOf("ComposerThinkingLabel(")<composer.indexOf("editor={"));
 assert.ok(composer.indexOf("editor={")<composer.indexOf("ComposerVoiceButton("));
 assert.match(composer,/forceExpanded=composerExpanded/);
 assert.match(composer,/if\(draft\.isNotBlank\(\)\|\|hasAttachments\) ReactiveSendButton/);
 assert.doesNotMatch(composer,/ReactiveThinkingButton\(/);
 assert.equal((c.match(/AksaraComposerPlaceholder\(placeholder,fontSize=12f\)/g)||[]).length,2);
 assert.match(layout,/minHeight=measuredHeight,maxHeight=editorH/);
 assert.match(c,/adaptive=project!=null\|\|nativeSelected/);
 assert.equal((c.match(/heightIn\(min=48\.dp,max=164\.dp\)/g)||[]).length,1);
 assert.match(c,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\)\.height\(48\.dp\),radius=24\.dp/);
 assert.match(c,/enabled=enabled,singleLine=true/);
 assert.match(chat,/adaptiveMessageWidth\(displayText/);
 assert.match(agent,/adaptiveMessageWidth\(value,cap/);
 assert.match(agent,/AksaraGlassSurface\([\s\S]*?role=LiquidGlassRole\.Bubble/);
 assert.match(metrics,/messageNeedsWideLayout/);
 assert.match(md,/SoftBreakAddsNewLinePlugin.create\(\)/);
 assert.match(search,/plainMessagePreview\(session.messages.lastOrNull/);
 assert.doesNotMatch(chat,/Message\("welcome-expanded","assistant",WelcomeText/);
 assert.match(c,/onInterrupt=\{if\(project!=null\)vm\.ssh\.cancel\(\) else vm\.interrupt\(\)\}/);
});

test("Phase III keeps verified prayer dates and shared runtime samples; voice bypasses redundant disclosure",()=>{
 const repo=read(main+"feature/today/TodayRepository.kt"),chat=read(main+"feature/chat/AksaraScreen.kt"),voice=read(main+"feature/voice/VoiceContent.kt"),screen=read(cortex);
 assert.match(repo,/const val ANDROID_BRANCH="main"/);
 assert.match(repo,/head_sha="\+commits.getJSONObject/);
 assert.match(repo,/prayer-zone:\$lat:\$lon/);
 assert.match(repo,/TodayParsers\.normalizePrayerPayload\(request\(url\),zone,date\)/);
 assert.match(repo,/TodayParsers\.prayer\(root\.toString\(\),zone,date\)/);
 assert.match(repo,/TodayParsers\.prayer\(it,zone,today\)/);
 assert.match(repo,/require\(time\.toLocalDate\(\)==day\)/);
 assert.match(repo,/root\.optInt\("year"\)==requested\.year && root\.optInt\("month_number"\)==requested\.monthValue/);
 assert.match(repo,/api\.waktusolat\.app\/v2\/solat/);
 assert.match(repo,/solat.my\/api\/monthly/);
 assert.doesNotMatch(repo,/indexed.singleOrNull/);
 assert.match(chat,/microphoneGranted && requested=="voice-permission" -> "voice"/);
 assert.match(voice,/onClose=endSession/);
 assert.match(voice,/if\(!ended\)\{ended=true;closeLive\(\);my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish\("voice.live","idle"\);latestClose\(\)\}/);
 assert.match(voice,/RegisterWorkspaceCancellation\("Voice",!ended&&state.phase in setOf\("connecting","reconnecting","listening","thinking","speaking","paused"\),endSession\)/);
 assert.match(screen,/val runtimeMetrics=rememberCortexMetrics\(vm.readySince\)/);
 assert.match(screen,/CortexCompactMetrics\(runtimeMetrics\)/);
 assert.match(screen,/App CPU excludes Linux child processes/);
});

test("Phase IV shares provider overview, contextual Listen and simplified display-only Cortex facts",()=>{
 const o=read(main+"feature/chat/AksaraOverlay.kt"),p=read(main+"feature/chat/ProviderHealthContent.kt"),s=read(main+"feature/chat/AksaraScreen.kt"),search=read(main+"feature/chat/AksaraSearchHub.kt");
 const access=read(main+"feature/chat/PersonalProviderContent.kt");
 assert.match(access,/ProviderHealthContent\(state,onRefresh/);
 assert.match(access,/listOf\("Adaptive","BYOK"\)/);
 assert.doesNotMatch(access,/listOf\("Adaptive","BYOK","Hybrid"\)/);
 assert.match(access,/Automatic Adaptive use/);
 const listen=read(main+"feature/chat/MessageListenEngine.kt"),counts=read(main+"core/design/PackageCountLabel.kt"),c=read(cortex);
 const thinking=o.split('"thinking" -> {')[1].split('"attachments" -> {')[0];
 assert.doesNotMatch(thinking,/NativeThinkingContent\(state,onMode\)/);
 assert.match(thinking,/AdaptiveAccessContent\(state,onRefresh[\s\S]*?onMode=onMode/);
 assert.match(access,/expandedId==AdaptiveMenuRoutes.THINKING/);
 assert.match(thinking,/AdaptiveAccessContent\(state,onRefresh/);
 assert.doesNotMatch(thinking,/AdaptiveEntryRow|onNavigate\("connection"\)/);
 assert.doesNotMatch(p,/AdaptiveNeuralOverview\(state,/);
 assert.match(p,/providerDisplayOrder\.forEach/);
 const action=s.slice(s.indexOf('val actions=if(showActions) buildList'),s.indexOf('if(ai&&onRetry!=null)')+30);
 assert.ok(action.includes('MessageContextAction')&&action.includes('onListen')&&action.includes('onCopy'));
 assert.doesNotMatch(action,/MessageContextAction\("Branch"/);
 assert.ok(action.indexOf('onListen')<action.indexOf('onCopy'));
 assert.doesNotMatch(s,/LiveExecutionFeedback\(state\)/);
 assert.match(listen,/StudioGateway.speech\(text,"gemini","ms"\)/);
 assert.match(listen,/TextToSpeech\(app\)/);
 assert.match(listen,/abandonAudioFocusRequest/);
 assert.match(s,/cancelSpeech\(\);listen\.stop\(\);listeningMode=false/);
 assert.ok(search.indexOf('AksaraButton(uiLabel("New Chat"')>search.indexOf('AksaraFixedLazyPages('));
 assert.match(c,/packageCountLabel\(count,group.packages.size\)/);
 assert.match(counts,/count==total\) total.toString\(\)/);
 assert.match(c,/shellEnv\["AKSARA_ANDROID_RELEASE"\]=android.os.Build.VERSION.RELEASE/);
});


test("Post-install dashboard, Agentic AI, notification glass and Linux Git PATH refinements",()=>{
  const today=read(main+"feature/today/TodayScreen.kt");
  assert.ok(!today.includes("Aksara Tutorial"));
  assert.ok(!today.includes("Aksara AI Tutorial"));
  assert.ok(!today.includes("TutorialScreen("));
  assert.ok(!today.includes("TutorialRegistry"));
  assert.ok(!today.includes('detailWindow=="tutorial"'));

  const provider=read(main+"feature/chat/ProviderHealthContent.kt");
  const agenticStart=provider.indexOf('else if(expandedId=="opencode")');
  const agenticEnd=provider.indexOf('        }else{\n            val detail=',agenticStart);
  assert.ok(agenticStart>=0 && agenticEnd>agenticStart);
  const agentic=provider.slice(agenticStart,agenticEnd);
  assert.match(agentic,/AksaraIcon\(if\(id=="opencode"\)"opencode" else "hermes-agent",Modifier\.size\(ProviderListIconSize\),directAsset=true,navigationInk=true\)/);
  assert.doesNotMatch(agentic,/humanistic_opencode|humanistic_hermes_agent/);
  assert.match(agentic,/AksaraText\(name/);
  assert.match(agentic,/"Installed"/);
  assert.doesNotMatch(agentic,/Agentic Software Engineering|Adaptive Agentic Intelligence|Code generation|Persistent memory|AksaraButton|Launch |Open /);
  assert.doesNotMatch(agentic,/AksaraColors.gold|AksaraColors.foregroundInk|accent.copy/);
  assert.equal((agentic.match(/AksaraGlassSurface\(/g)||[]).length,1);
  assert.match(agentic,/agentNames\.forEach/);
  assert.match(agentic,/evidence=="Setup Required" -> "Setup required"/);
  assert.match(agentic,/evidence=="Degraded" -> "Installed · Degraded"/);
  assert.match(agentic,/evidence=="Installed \(last inference passed\)" -> "Verified"/);
  assert.match(agentic,/val statusColor=aiModelStatusInk\(evidence\)/);
  assert.match(agentic,/heightIn\(min=47\.dp\)/);
  assert.doesNotMatch(agentic,/heightIn\(min=52\.dp\)|padding\(horizontal=13\.dp,vertical=9\.dp\)/);
  assert.doesNotMatch(provider,/androidx\.compose\.animation\.core|foundation\.border|foundation\.clickable|foundation\.background/);

  const notification=read(main+"feature/chat/AksaraNotificationSettings.kt");
  assert.match(notification,/NotificationCenteredLabel\("App Notifications",12f,FontWeight\.SemiBold\)/);
  assert.match(notification,/heightIn\(min=43\.dp\)/);
  assert.match(notification,/Column\(Modifier\.fillMaxWidth\(\),verticalArrangement=Arrangement\.spacedBy\(8\.dp\)\)/);
  assert.match(notification,/channels\.forEach \{ channel ->\s+AksaraSettingsCluster/);
  assert.match(today,/weight\(if\(compact\)\.31f else \.26f\)/);
  assert.match(today,/weight\(if\(compact\)\.29f else \.33f\)/);
  assert.match(today,/weight\(if\(compact\)\.20f else \.20f\),uiLabel\("Crypto market","Pasaran kripto"\)/);
  assert.match(today,/weight\(if\(compact\)\.20f else \.21f\),\"GitHub\"/);

  const cortexRuntime=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt");
  assert.match(cortexRuntime,/const val sourceRevision = "8f0c2c9408738c95c31bb5fcf73a4d419f15b054"/);
  assert.match(cortexRuntime,/"PATH=" \+ guestPath\(context, originalPath\)/);
  assert.match(cortexRuntime,/private fun guestPath\(context: Context, path: String\)/);
  assert.doesNotMatch(cortexRuntime,/aksara-path\.sh|AksaraLinuxRuntime/);
  const doctor=read("android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor");
  assert.match(doctor,/gh auth setup-git/);
  assert.match(doctor,/GitHub CLI Go subprocess -> Git config/);
  assert.doesNotMatch(read("android-native/app/src/main/java/my/aksara/nativeapp/core/linux/AksaraLinuxRuntime.kt"),/aksara-path\.sh/);
});

// The app exposes the speech contract; the native Whisper library remains opt-in.
test("local inference remains gated and native speech binaries require an explicit source pin",()=>{
  const modules=["runtime","voice","knowledge-graph"];
  assert.ok(!fs.existsSync(path.join(__dirname,"../android-native/engine/avatar")),"retired avatar module must not remain");
  const gradle=read("android-native/app/build.gradle.kts");
  for(const m of modules)assert.ok(gradle.includes('project(":engine:'+m+'")'),m);
  assert.match(gradle,/val enableLocalGenerative = providers\.gradleProperty\("aksaraLocalGenerative"\)\.orNull != "false"/);
  const gate='    if (enableLocalGenerative) implementation(project(":engine:local-inference"))';
  assert.equal(gradle.split(gate).length,2);
  assert.doesNotMatch(gradle.replace(gate,""),/project\s*\(\s*["']:engine:local-inference["']/);
  assert.match(gradle,/implementation\(project\(":engine:speech-local"\)\)/);
  const speech=read("android-native/engine/speech-local/build.gradle.kts");
  assert.match(speech,/providers\.gradleProperty\("aksaraWhisperSource"\)\.orNull/);
  assert.match(speech,/if\(whisperSource!=null\)\{[\s\S]*?externalNativeBuild/);
  const manifest=JSON.parse(read("android-native/app/src/main/assets/voice-model-candidates.json"));
  assert.equal(manifest.status,"approved");
  assert.equal(manifest.models[0].status,"approved");
  assert.deepEqual(manifest.models.map(row=>row.id),["whisper-base-q5"]);
  assert.equal(manifest.models[0].file,"ggml-base-q5_1.bin");
  assert.match(gradle,/java\.srcDir\(if \(enableLocalGenerative\) "src\/localGenerative\/java" else "src\/noLocalGenerative\/java"\)/);
  for(const m of modules){
    assert.doesNotMatch(read("android-native/engine/"+m+"/build.gradle.kts"),/project\s*\(\s*["']:engine:(?:local-inference|speech-local)["']/);
  }
  const settings=read("android-native/settings.gradle.kts");
  for(const m of ["local-inference","speech-local"])assert.ok(settings.includes('include(":engine:'+m+'")'),m);
});
