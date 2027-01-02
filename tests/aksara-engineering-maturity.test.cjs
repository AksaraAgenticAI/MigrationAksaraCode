const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "..");
const read = p => fs.readFileSync(path.join(root,p),"utf8");
const main = "android-native/app/src/main/java/my/aksara/nativeapp/";
const {cortexWorkspace} = require("./lib/ui-source.cjs");
test("Cortex refreshed engineering onboarding retains consent and content; quick labels use white Inter", () => {
  const s = cortexWorkspace();
  assert.doesNotMatch(s,/Text\("Cortex Initialization"/);
  for (const text of ["Ubuntu 26.04 ARM64 · Native ELF Loader","Install Ubuntu","Pasang Ubuntu","Downloading Ubuntu","Extracting filesystem","Configuring environment","Verifying runtime","Preparing workspace"]) assert.ok(s.includes(text),text);
  for (const removed of ["Your Engineering Workspace","Integrated Developer Toolchain","Agree & Install"]) assert.ok(!s.includes(removed),removed);
  assert.ok(s.includes('onAgree={vm.submit("agree")}'));
  assert.match(s,/fontFamily=FluidityTypography.body,fontWeight=FontWeight\(AksaraVisualPolicy\.opticalWeight\(550\)\)/);
});
test("Motion timing retains shared tokens and protected literary scope", () => {
  const s = read(main+"core/design/AksaraMotion.kt");
  for(const text of ["pressMs=90","entranceMs=220","exitMs=180","LocalAksaraMotionLocked","aksaraAnimationsEnabled()"]) assert.ok(s.includes(text));
});

test("V40 uses shared Inter for UI headers and preserves literary typography and terminal mono",()=>{
  const font=fs.readFileSync(path.join(root,"android-native/app/src/main/res/font/inter_variable.ttf"));
  assert.ok(font.length>100000);
  assert.match(read(main+"core/design/AksaraFluidity.kt"),/R\.font\.inter_variable/);
  assert.match(read(main+"feature/chat/AksaraConnectorsDialog.kt"),/AksaraDialogHeader\(/);
  assert.match(read(main+"feature/chat/AksaraGlassModal.kt"),/weight=600,[\s\S]*?family=if\(LocalAksaraMotionLocked.current\)FluidityTypography.literaryDialog else FluidityTypography.dialog/);
  const md=read(main+"core/design/FluidityMarkdown.kt");
  // Prose uses the app font on every surface; monospace is for code only.
  assert.match(md,/family=FluidityTypography\.mono/);assert.doesNotMatch(md,/terminalOutput|jetbrains_mono_regular/);
});
test("Nous catalog uses distinct local Humanistic artwork",()=>{
  assert.match(read(main+"core/design/HumanisticArtwork.kt"),/"org-nous-research" to R\.drawable\.humanistic_org_nous_research/);
});
test("Resource-aware inference admission and release preserve cancellation",()=>{
  const s=read(main+"core/network/NativeInferenceScheduler.kt");
  assert.match(s,/coerceIn\(1,2\)/);
  assert.match(s,/finally/);
  assert.match(s,/ensureActive\(\)/);
  assert.match(read(main+"feature/chat/ChatViewModel.kt"),/NativeInferenceScheduler.configure \{ NativeResourceGovernor.parallelism\(app\) \}/);
});


test("Today and Cortex use direct navigation without slide, and the header keeps only Dashboard and Settings",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),n=read(main+"feature/chat/AksaraWorkspaceNavigation.kt");
  const top=s.split('testTagCompat("topbar")')[1].split('WorkspaceIslandSlot(false,state,onStop)')[0];
  assert.match(s,/val todayPage = 0/);
  assert.doesNotMatch(s,/HorizontalPager|rememberPagerState|todayEnabled/);
  assert.match(s,/val page=currentPage/);
  assert.match(s,/workspaceState.SaveableStateProvider\(page\)/);
  assert.match(s,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.match(top,/WorkspaceHeaderIcon\("menu","Dashboard",\{[^\n]*open\("dashboard"\)\}/);
  assert.deepEqual([...top.matchAll(/WorkspaceHeaderIcon\("([^"]+)"/g)].map(x=>x[1]),["menu","settings"]);
  assert.match(s,/LocalWorkspaceNavigation provides navigation/);
  assert.doesNotMatch(top,/oleh Shaiful Ridhwan|AksaraGlassSurface/);
  assert.match(n,/fun WorkspaceBottomNavigation\(/);
  assert.match(s,/if\(todayOpen\) CompositionLocalProvider\(LocalFocusedGlassBackdrop provides todayFocused\) \{\s*TodayScreen/);
  assert.doesNotMatch(n,/surfaceTint=AksaraUnifiedGlass.userBubble/);
});
test("Today opens its weather, calendar and prayer details and keeps wallpaper and freshness; prayer countdown is detail-only",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), d=read(main+"feature/today/TodayDetailWindows.kt");
  for(const key of ["weather","calendar","prayer"])assert.ok(s.includes('detailWindow="'+key+'"'),key);
  // Weather opens its own page from here, GitHub lives in the Journal, and the map is gone.
  assert.match(s,/if\(detailWindow=="weather"\)WeatherExperience\(onClose=\{closeDetail\(\)\}\)/);
  // Owner, 1 January: crypto has its own place in Explore.
  assert.doesNotMatch(s+d,/crypto/i);assert.doesNotMatch(read(main+"feature/today/TodayDashboardViewModel.kt"),/\.crypto\(/);
  for(const key of ["clock","development","map"])assert.ok(!s.includes('"'+key+'"'),key);
  assert.match(s,/PrayerRow\(name,shown,if\(upcoming\)countdown\?\.second else null/);
  assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(wallpaperBackdrop\)\)/);
  assert.doesNotMatch(s,/AksaraText\("Kalendar Malaysia"|AksaraText\("Cuaca & Lokasi"|Seterusnya: /);
  assert.match(s,/val upcoming=name==countdown\?\.first/);
  // One pull to refresh for every page and window size; it says so in the island and nowhere else.
  assert.match(s,/RefreshScroll\([^\n]*onRefresh=\{epoch\+\+\}/);
  assert.doesNotMatch(s,/detectVerticalDragGestures|WorkspaceActivity\("Dashboard"/);
  assert.match(d,/PrayerDetail\(prayer,monthly,clock.toLocalTime\(\),onPrayerZoneSelected\)/);
  assert.match(d,/nextPrayer\(data,now,uiLabel\("en","ms"\)=="en"\)/);
  assert.match(d,/prayerTimelineProgress\(data,now\)/);
});
test("Header lens is scoped and Code content sits on the shared wallpaper like Main Chat",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"), c=cortexWorkspace();
  const d=read(main+"core/design/AksaraDesign.kt"), f=read("android-native/integrations/look/src/main/java/my/aksara/look/LiquidGlassMaterial.kt");
  assert.doesNotMatch(read(main+"feature/chat/AksaraWorkspaceNavigation.kt"),/refractionScale=\.35f/);
  assert.match(s,/role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent/);
  assert.doesNotMatch(c,/role=LiquidGlassRole\.Bubble,border=Color\.Transparent,bubbleTint=AksaraUnifiedGlass\.assistantBubble/);
  assert.match(c,/Box\(Modifier\.weight\(1f\)\.fillMaxWidth\(\)\) \{\s+Column\(Modifier\.fillMaxSize\(\)\.padding\(horizontal=13\.dp,vertical=4\.dp\)\)/);
  assert.match(d,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating -> AksaraGlassTokens\.floatingSurfaceTone/);
  assert.match(d,/floatingSurfaceTone get\(\) = if\(AksaraThemeState\.isDefault\)wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=\.94f\)/);
  assert.match(d,/refractionScale:Float=1f/);
  // The new Snell-inspired kernel still scales edge displacement by physical
  // bevel width and requested refraction strength; default header stays full strength.
  assert.match(f,/float sinI = 0\.92 \* bevel;/);
  assert.match(f,/float bend = \(sinI\*cosT - cosI\*sinT\) \* band \* 0\.58 \* strength;/);
  assert.match(f,/float2 d = -normal \* bend;/);
  assert.match(f,/backdrop\.eval\(bounded\(p \+ d\)\)/);
  assert.match(d,/strength=refractionScale,dispersion=interactive/);
});
test("Cortex header carries no engine selector; tasks and environment live inside the Terminal; press feedback stays shared",()=>{
  const s=cortexWorkspace(), m=read(main+"core/design/AksaraMotion.kt");
  assert.doesNotMatch(s,/CortexEngineSelector|CortexEngineLogo|CortexCompactMetrics/);
  assert.doesNotMatch(s,/AksaraSettingsRow\(uiLabel\("Tasks"|AksaraSettingsRow\("Terminal"/);
  // One input: no Tasks or Execution Environment shortcut in the composer.
  assert.doesNotMatch(s,/CortexEnvironmentButton|contentDescription="Run as task"|onTask=/);
  assert.match(s,/vm\.composer\.routeComposer\(value\)/);
  assert.match(m,/val pressed by interaction\.collectIsPressedAsState\(\)/);
  assert.match(m,/pressLayer\.clickable\([\s\S]*?interactionSource=interaction/);
  assert.match(m,/hapticFeedback&&selected!=true/);
});

test("Today has one direct workspace route, one overlay host and four shared glass tiles",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), c=read(main+"feature/chat/AksaraScreen.kt");
  assert.equal((s.match(/TodayCard\(Modifier/g)||[]).length,4);
  assert.match(s,/modifier\.aksaraBouncyClick\(onClick=onClick\)/);
  assert.match(s,/role=LiquidGlassRole\.Row,border=Color\.Transparent,content=content/);
  assert.doesNotMatch(s,/var showLocationDialog/);
  assert.match(s,/val showLocationDialog=detailWindow=="location-permission"/);
  // The redesign once left this window with nothing that opened it, so Today never asked for location.
  assert.match(s,/detailWindow=if\(!permissionLocation&&manualPrayerZone==null\)"location-permission" else "prayer"/);
  assert.match(s,/\{detailWindow="prayer"\}/);
  assert.doesNotMatch(s,/TutorialScreen|detailWindow=="tutorial"/);
  assert.match(s,/val scene=if\(flatTheme\) flatScene else wallpaperBackdrop/);
  assert.match(s,/aksaraModalForeground\(!flatTheme && active && \(detailWindow!=null \|\| detailFocus>\.001f\)\)/);
  assert.match(s,/if\(flatTheme && [^\n]*hazeSource\(scene\)/);
  assert.match(s,/CompositionLocalProvider\(LocalBackdrop provides scene,LocalFocusedGlassBackdrop provides focused,LocalFluidityBackProgress provides backProgress\)/);
  assert.match(s,/LocalFluidityIme provides imeOpen/);
  assert.match(s,/val feedActive=active && resumed/);
  assert.match(s,/LaunchedEffect\(feedActive,epoch,refreshTick,permissionLocation,manualPrayerZone,clock.toLocalDate\(\)\)/);
  assert.match(s,/LaunchedEffect\(permissionLocation\)/);
  assert.match(s,/if\(forceReload\)PageRefresh\.run/);
  // A refresh of Crypto is over when its chart is too, and fails when the chart does.
  assert.match(fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/crypto/CryptoExperience.kt"),"utf8"),
    /PageRefresh\.run\(\{model\.load\(context,true\)\},\{model\.chart\(context,range,true\)\}\)/);
  assert.match(c,/TodayScreen\(active=true/);
  assert.match(c,/if\(todayOpen\) CompositionLocalProvider\(LocalFocusedGlassBackdrop provides todayFocused\) \{\s*TodayScreen\(active=true,onBack=\{todayOpen=false\}/);
  assert.match(c,/screenActive=currentPage==chatPage && !todayOpen/);
  assert.match(s,/AksaraDialogHeader\(uiLabel\("Today","Hari Ini"\),onBack=onBack\)/);
  assert.match(c,/enabled=screenActive && overlay!=null/);
});
test("Today tutorial and calendar use the new interaction system and current navigation guide",()=>{
  const d=read(main+"feature/today/TodayDetailWindows.kt"),r=read(main+"feature/today/TutorialRegistry.kt");
  assert.doesNotMatch(d,/\bclickable\(/);
  assert.match(d,/aksaraBouncyClick\(enabled=date!=null\)/);
  assert.match(d,/AksaraDialogHeader\(/);
  assert.match(r,/Tekan ikon menu di kiri header Chat untuk Dashboard\./);
  assert.match(r,/Gunakan tab Chat \| Code untuk bertukar ruang kerja\./);
  assert.doesNotMatch(r,/Tutorial Library/);
  assert.match(r,/Buka kad waktu solat dalam Today untuk kiraan, zon dan takwim bulanan/);
  assert.doesNotMatch(r,/Akses swipe Today ditangguhkan/);
});

test("Unified experience keeps appearance preferences isolated and protected foundation fixed",()=>{
  const a=read(main+"core/design/AksaraAppearance.kt"),u=read(main+"feature/chat/AksaraCustomize.kt"),d=read(main+"core/design/AksaraDesign.kt"),w=read(main+"feature/chat/ChatWallpaper.kt");
  assert.match(a,/language:String="en"/);
  assert.doesNotMatch(a,/iconHex|accentHex|customIconInk|customFontInk/);
  assert.match(a,/wallpaper:String=defaultWallpaperId/);
  assert.doesNotMatch(a,/twilight_butterfly_meadow/);
  assert.doesNotMatch(u,/twilight_butterfly_meadow|Twilight Butterfly Meadow/);
  assert.match(a,/builtInWallpaperIds/);
  assert.match(a,/getSharedPreferences\("aksara_appearance_v1"/);
  assert.match(a,/retiredSwatchKeys/);
   assert.doesNotMatch(u,/"79B9EF","9ED8B5"/);
  assert.match(a,/AtomicFile\(photo\)/);
  assert.match(a,/inJustDecodeBounds=true/);
  assert.match(a,/maxOf\(bounds.outWidth,bounds.outHeight\)\/sample>2400/);
  assert.match(a,/bitmap.recycle\(\)/);
  assert.match(a,/fun reset\(\)\{apply\(AksaraAppearance/);
  assert.match(u,/AksaraCustomizeTitle\("language"\)/);
  assert.doesNotMatch(u,/AksaraCustomizeTitle\("colors"\)|appearancePresets/);
  assert.match(u,/AksaraCustomizeTitle\("wallpaper"\)/);
  assert.match(u,/controller.importPhoto\(uri\)/);
  assert.doesNotMatch(u,/"Typography"|Glass Appearance|Motion Profiles|Haptic Profiles|Search Settings/);
  assert.match(w,/requested=="custom"/);
  assert.match(w,/R.drawable.a_parliament_of_kittens/);
  assert.match(u,/"A Parliament of Kittens"/);
  assert.match(d,/LocalAksaraMotionLocked.current/);
  assert.match(d,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=AksaraGlassTokens\.modalFlatOpacity\)\s+LiquidGlassRole\.Floating -> AksaraGlassTokens\.floatingSurfaceTone/);
  assert.match(d,/floatingSurfaceTone get\(\) = if\(AksaraThemeState\.isDefault\)wallpaperOpticalTint else AksaraThemeState\.surface\.copy\(alpha=\.94f\)/);
});
test("Unified header and Settings use actual Back icon and no decorative arrows or dividers",()=>{
  const m=read(main+"feature/chat/AksaraGlassModal.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),u=read(main+"feature/chat/AksaraCustomize.kt");
  assert.match(m,/Modifier.align\(Alignment.Center\).padding\(horizontal=48.dp\)/);
  assert.match(m,/weight=600,[\s\S]*?family=if\(LocalAksaraMotionLocked.current\)FluidityTypography.literaryDialog else FluidityTypography.dialog/);
  assert.match(m,/Modifier.align\(Alignment.CenterStart\).size\(44.dp\).aksaraBouncyClick/);
  assert.match(m,/if\(dismiss==null\|\|!closeModal\)onBack\(\) else dismiss\(onBack\)/);
  const voice=read(main+"feature/chat/VoiceUiFoundation.kt");
  assert.match(voice,/closeModal=!showHistory/);
  assert.match(voice,/if\(notes&&showHistory\)\{listen.stop\(\);showHistory=false\}else onClose\(\)/);
  assert.match(m,/AksaraIcon\("arrow-left",Modifier.size\(19.dp\)/);
  assert.match(s,/AksaraDialogHeader\(/);
  assert.match(s,/AksaraSettingsCluster \{/);
  assert.match(s,/AksaraCustomize\(customizePage,onPage=/);
  assert.doesNotMatch(s,/AksaraButton\("×"|AksaraButton\("‹"/);
  const row=u.split("fun AksaraSettingsRow(")[1].split("private val builtInWallpaperOptions")[0];
  assert.match(row,/aksaraBouncyClick\(onClick=onClick\)/);
  assert.doesNotMatch(row,/arrow-right|HorizontalDivider/);
});
test("New Chat stays fixed in the Dashboard while Session management is reached through Memory & Privacy",()=>{
  const s=read(main+"feature/dashboard/DashboardPanel.kt"),p=read(main+"feature/chat/AksaraSettings.kt"),c=read(main+"feature/chat/AksaraScreen.kt"),v=read(main+"feature/chat/ChatViewModel.kt");
  assert.match(s,/val newChatLabel=uiLabel\("New Chat","Chat Baharu"\)/);
  assert.match(s,/AksaraButton\("",onNewChat,[^\n]*testTag\("dashboard-new-chat"\)[^\n]*contentDescription=newChatLabel/);
  assert.match(s,/icon="new-message"[^\n]*enabled=state.loaded&&!state.busy/);
  assert.match(c,/onNewChat=\{startNewChat\(\)\}/);
  assert.doesNotMatch(s,/Manage Memory & Session|Urus Sesi & Memori/);
  assert.match(p,/AksaraSettingsLine\(uiLabel\("Session","Sesi"\),"history",null,Modifier\.aksaraBouncyClick\(enabled=canEdit,onClick=onSessions\),canEdit\)/);
  assert.match(c,/if\(attachmentLoading \|\| attachmentName!=null\) \{/);
  assert.match(c,/draft.isNotBlank\(\)&&!onSaveDraft\(draft\)/);
  assert.match(c,/else if\(onNewSession\(\)\)/);
  assert.match(c,/attachments.isNotEmpty\(\) \|\| attachmentLoading \|\| pendingRemoteSelection.isNotEmpty\(\)/);
  assert.match(v,/fun clearScreen\(\):Boolean/);
  assert.match(v,/if \(!state.value.loaded \|\| state.value.busy \|\| archiveMutation\) return false/);
  assert.match(v,/savedContext = savedContext.copy\(sessionFirstId = "", summary = "", summarizedThrough = 0, thoughtLedger = emptyList\(\)\)/);
});


test("unified dialog chrome has no optional subtitle or redundant tutorial footer",()=>{
  const m=read(main+"feature/chat/AksaraGlassModal.kt"),o=read(main+"feature/chat/AksaraOverlay.kt");
  assert.match(m,/fun AksaraDialogHeader\(title:String,onBack:\(\)->Unit,size:Float=19f,closeModal:Boolean=true,onRefresh:\(\(\)->Unit\)\?=null\)/);
  assert.doesNotMatch(m,/subtitle:String|AksaraText\(subtitle/);
  assert.doesNotMatch(o,/Autonomous reasoning, adaptive learning and code execution/);
  assert.match(o,/AksaraDialogHeader\(AdaptiveMenuRoutes\.title/);
  assert.doesNotMatch(o,/AksaraButton\("Kembali",onClose|AksaraButton\("×",requestClose/);
});
test("one shared header and one parent route replace overlapping navigation chrome",()=>{
  const c=read(main+"feature/chat/AksaraScreen.kt"),s=read(main+"feature/chat/AksaraSettings.kt"),t=read(main+"feature/today/TodayScreen.kt"),d=read(main+"feature/today/TodayDetailWindows.kt");
  assert.match(c,/fun dismissOverlay\(\)/);
  assert.match(c,/onBack=\{dismissOverlay\(\)\}/);
  assert.match(c,/AksaraOverlay\(overlay, state, onClose=\{dismissOverlay\(\)\}/);
  assert.match(c,/AksaraConnectorsDialog\(onClose=\{dismissOverlay\(\)\}\)/);
  assert.doesNotMatch(s,/val tabs=listOf/);
  assert.match(t,/detailWindow=null/);
  assert.match(t,/onClose=\{closeDetail\(\)\}/);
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
  assert.match(v,/fluidityBackProgress\(enabled=voiceDialog!=null\|\|panel!=null/);
  assert.match(v,/LocalFluidityBackProgress provides pickerBack/);
  // The microphone of the bar is red while it is muted; Stop in the island ends the session and is always there (owner decision 2027-01-02).
  const bar=read(main+"feature/voice/VoiceBar.kt");
  assert.match(bar,/if\(word==VoiceBarWord\.MUTED\)EditorialEnd\("mic",micLabel,onMic,/);
  assert.doesNotMatch(bar,/End call|onEnd/);
  assert.match(read(main+"feature/chat/AksaraWorkspaceNavigation.kt"),/val spoken=if\(allowVoiceStop&&!allowVoiceOpen\)operations\.firstOrNull\{it\.label=="Voice"\} else null\s+val primary=spoken \?: recoveryLabel/);
  assert.match(read(main+"feature/library/EditorialLayout.kt"),/fun EditorialEnd\([\s\S]{0,200}aksaraBouncyClick\(onClick=onClick\)/);
});


test("appearance separates icon color from accent and preserves semantic status",()=>{
  const r=read(main+"feature/chat/ReactiveControls.kt"),d=read(main+"core/design/AksaraDesign.kt"),a=read(main+"core/design/AksaraAppearance.kt"),s=read(main+"feature/chat/AksaraSettings.kt");
  assert.match(r,/AksaraIcon\("adaptive-intelligence-pulse",Modifier\.size\(24\.dp\)/);
  assert.match(d,/neutralIcon->uiCustomIcon\(color\)/);
  assert.match(d,/LocalWorkspaceOpticsReady.current/);
  assert.match(a,/if\(LocalAksaraMotionLocked.current\)default/);
  assert.ok(s.includes('uiLabel("Customize","Personalisasi")'));
  assert.doesNotMatch(s,/AksaraSettingsRow\(uiLabel\("Aksara Engineering"/);
  assert.ok(s.includes('AksaraSettingsRow(uiLabel("About"'));
  assert.ok(s.includes('AksaraSettingsCluster { AksaraAccountCard { expanded="account" } }'));
  const account=read(main+"feature/chat/AksaraLocalAccount.kt");
  assert.match(account,/fun AksaraAccountCard[\s\S]*LocalAksaraAccount.current[\s\S]*LocalAccountAvatar/);
  assert.ok(s.includes('uiLabel("Account","Akaun")'));
});


test("Cortex UI accent follows preferences without replacing status and terminal syntax colors",()=>{
  const c=require("./lib/ui-source.cjs").cortexWorkspace();
  assert.ok(c.includes('DashboardModule("cortex-storage","Storage"'));
  const artwork=read(main+"core/design/HumanisticArtwork.kt");
   assert.match(artwork,/"cortex-folder" to "cortex-folder"/);
   assert.match(artwork,/"cortex-folder" to R\.drawable\.humanistic_cortex_folder/);
  assert.ok(c.includes('cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary))'));
  assert.ok(c.includes('if(m.value.startsWith("-"))AksaraUnifiedGlass.primary else AksaraUnifiedGlass.ready'));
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
  assert.match(controller,/inferenceOnline\[slot\]=result\.exit==0/);
  // Exit 0 is given only to a settled turn with an answer or finished tool work, and to a test only for its exact reply.
  assert.match(read(base+"CortexNativeAgentEngine.kt"),/rc==0&&evidence\?\.complete\(\)==true&&\(!test\|\|verifiedReply\(answer\)\)/);
  assert.match(read(main+"feature/chat/AutonomousOpenCodeProgress.kt"),/answer\.isBlank\(\)&&!worked\)fatal=true/);
  assert.match(controller,/profile\?\.info\?\.id.orEmpty\(\)!=old.profileId/);
  assert.match(checkpoint,/put\("profileId",s.profileId\)/);
  assert.doesNotMatch(checkpoint,/put\("(secret|key|apiKey|prompt|answer)"/);
  assert.match(diag,/it.module in modules&&it.status in statuses/);
  assert.match(screen,/LocalWorkspaceOpticsReady provides destinationReady/);
  assert.match(design,/val primary get\(\)=AksaraThemeState\.foreground/);
  assert.match(design,/val highlightInk get\(\)=AksaraThemeState\.foreground/);
});

test("Composer preserves one editor, focus-driven Main Chat and Cortex measured geometry",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"),c=read(main+"feature/chat/AdaptiveComposerLayout.kt");
  const form=s.slice(s.indexOf('testTagCompat("composer-form")'),s.indexOf('AksaraModalFocusLayer(scene,{pages.focus.value}'));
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
  assert.match(s,/"voice"->open\("voice-permission"\)/); // local owner menu remains direct
  assert.match(s,/VoiceEntryPolicy\.externalVoiceRoute\(overlay,my\.aksara\.nativeapp\.feature\.voice\.VoiceConversation\.live\.value\)/);
  const thinking=read(main+"feature/chat/NativeThinkingContent.kt");
  assert.match(s,/ComposerThinkingLabel\(state\.mode,ThinkingActivity\.awaitingFirstReply\(state\)\)\{\s*if\(composerThinkingOpen\|\|composerThinkingPending\)\{composerThinkingPending=false;dismissComposerThinking\(\)\}\s*else \{focus.clearFocus\(\);keyboard\?\.hide\(\);composerThinkingPending=true\}/);
  assert.match(s,/LaunchedEffect\(imeOpen,composerThinkingPending,screenActive,overlay\)\{\s*if\(!screenActive\|\|overlay!=null\)composerThinkingPending=false\s*else if\(composerThinkingPending&&!imeOpen\)\{\s*androidx\.compose\.runtime\.withFrameNanos \{ \}\s*composerThinkingOpen=true;composerThinkingPending=false/);
  assert.match(s,/\.onFocusChanged\{composerFocused=it\.isFocused;if\(it\.isFocused\)\{autoFollow=true;composerThinkingPending=false;composerThinkingOpen=false;composerThinkingClosing=false\}\}/);
  assert.match(s,/ComposerThinkingPopover\(state,onDismiss=/);
 assert.match(thinking,/aksaraAttachmentEntrance\(/);
 assert.doesNotMatch(thinking.slice(thinking.indexOf("fun ComposerThinkingPopover")),/AdaptiveAccessContent|AdaptiveMenuRoutes|AI Models/);
  assert.match(s,/"connection"->connectionParent.also/);
  assert.match(o,/AdaptiveAccessContent\(state,onRefresh[\s\S]*?onMode=onMode/);
  assert.doesNotMatch(o,/NativeThinkingContent\(state,onMode\)/);
  assert.doesNotMatch(o,/AdaptiveEntryRow/);
  const account=u.split('AksaraAccountCard { expanded="account" }')[1].split('uiLabel("Customize"')[0];
  assert.doesNotMatch(account,/AdaptiveEntryRow|AI Models/);
  assert.match(read(main+"feature/core/WorkspaceDirectory.kt"),/AdaptiveMenuContent\(state,showThinking=false,onOpen=/);
  // Owner, 2026-12-23: the entry has no status label; the Free Fallback page shows it.
  assert.doesNotMatch(r,/ProviderConnectionStatus/);
  assert.match(read(main+"feature/chat/ProviderHealthContent.kt"),/ProviderConnectionStatus.label\(state.providers\)/);
  assert.doesNotMatch(r,/onLongClickLabel="Adaptive AI"|onAdaptive:\(/);
});

test("Global foundation unifies UI heading families with one shared dialog header",()=>{
 const f=read(main+"core/design/AksaraFluidity.kt"),h=read(main+"feature/chat/AksaraGlassModal.kt"),o=read(main+"feature/chat/AksaraOverlay.kt");
 assert.match(f,/val heading get\(\) = body/);
 assert.match(f,/val dialog get\(\) = body/);
 assert.match(f,/val literaryDialog by lazy/);
 assert.match(h,/weight=600/);
 assert.match(h,/else AksaraUnifiedGlass.primary/);
 assert.doesNotMatch(o,/literary-notice/);
 assert.match(f,/R\.font\.jetbrains_mono_regular/);
});

test("Phase II shares bounded adaptive message and composer geometry without changing terminal execution",()=>{
 const chat=read(main+"feature/chat/AksaraScreen.kt"),layout=read(main+"feature/chat/AdaptiveComposerLayout.kt"),metrics=read(main+"core/design/AdaptiveMessageMetrics.kt"),md=read(main+"core/design/FluidityMarkdown.kt"),marks=read(main+"feature/chat/ChatSessionMarksCoordinator.kt");
 const c=cortexWorkspace(),agent=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt");
 assert.match(layout,/val draft=currentDraft.value/);
 assert.match(layout,/fontSize:Float=11f/);
 assert.match(layout,/AksaraTypography.style\(refinedSize,AksaraVisualPolicy.precisionLine\(fontSize,18f,refinedSize\)/);
 assert.match(chat,/AksaraComposerPlaceholder\(\s*uiLabel\("Ask Aksara Anything\.\.\.","Tanya Aksara Apa Sahaja\.\.\."\),fontSize=11f\)/);
 assert.doesNotMatch(chat,/SaraAssistantToggle|saraMode|Ask Sara anything/);
 const composer=chat.slice(chat.indexOf('testTagCompat("composer-form")'),chat.indexOf("AksaraModalFocusLayer(scene,{pages.focus.value}"));
 assert.ok(composer.indexOf("attachment={")<composer.indexOf("editor={"));
 assert.ok(composer.indexOf("ComposerThinkingLabel(")<composer.indexOf("editor={"));
 assert.ok(composer.indexOf("editor={")<composer.indexOf("ComposerVoiceButton("));
 assert.match(composer,/forceExpanded=composerExpanded/);
 assert.match(composer,/if\(draft\.isNotBlank\(\)\|\|hasAttachments\) ReactiveSendButton/);
 assert.doesNotMatch(composer,/ReactiveThinkingButton\(/);
 // Post-build #754: the Cortex composer uses Main Chat's placeholder size (the shared 11f default).
 assert.equal((c.match(/AksaraComposerPlaceholder\(placeholder\)/g)||[]).length,2);
 assert.match(layout,/minHeight=measuredHeight,maxHeight=editorH/);
 assert.match(c,/adaptive=project!=null\|\|nativeSelected/);
 assert.equal((c.match(/heightIn\(min=48\.dp,max=164\.dp\)/g)||[]).length,1);
 assert.match(c,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\)\.height\(48\.dp\),radius=24\.dp/);
 assert.match(c,/enabled=enabled,singleLine=true/);
 assert.match(chat,/adaptiveMessageWidth\(displayText/);
 assert.match(agent,/adaptiveMessageWidth\(value,maxWidth,30\.dp,style,minimum=minimum\)/);
 assert.match(agent,/AksaraGlassSurface\([\s\S]*?role=LiquidGlassRole\.Bubble/);
 assert.match(metrics,/messageNeedsWideLayout/);
 assert.match(md,/SoftBreakAddsNewLinePlugin.create\(\)/);
 assert.match(marks,/plainMessagePreview\(session\.title\)/);
 assert.doesNotMatch(chat,/Message\("welcome-expanded","assistant",WelcomeText/);
 assert.match(c,/onInterrupt=\{if\(project!=null\)vm\.ssh\.cancel\(\) else vm\.interrupt\(\)\}/);
});

test("Phase III keeps verified prayer dates and shared runtime samples; voice bypasses redundant disclosure",()=>{
 const repo=read(main+"feature/today/TodayRepository.kt"),chat=read(main+"feature/chat/AksaraScreen.kt"),voice=read(main+"feature/voice/VoiceContent.kt"),screen=cortexWorkspace();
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
 const entry=read(main+"feature/voice/VoiceEntryPolicy.kt");
 assert.match(chat,/VoiceEntryPolicy\.route\(requested,my\.aksara\.nativeapp\.feature\.voice\.IlmuVoiceConsent\.allowed\(context\)\)/);
 assert.match(entry,/ cloudGranted && requested == "voice-permission" -> "voice"/);
 assert.match(entry,/requested == EXTERNAL_CONFIRM -> EXTERNAL_CONFIRM/);
 // The conversation belongs to the process (owner decision 2027-01-02): a page that goes away does not end it.
 const session=read(main+"feature/voice/VoiceConversation.kt"),service=read(main+"feature/voice/VoiceSessionService.kt");
 assert.match(voice,/Lifecycle\.Event\.ON_STOP -> VoiceConversation\.visible\(page,false\)/);
 assert.doesNotMatch(voice,/client\.close\(\)|LiveVoiceClient\(/);
 assert.match(voice,/VoiceConversation\.ended\.collect\{if\(!ended\)\{ended=true;latestClose\(\)\}\}/);
 assert.match(session,/NativeRuntimeBus\.cancellations\.register\("Voice",this\)\{end\(\)\}/);
 assert.match(session,/NativeRuntimeBus\.publish\("voice\.live","idle"\)/);
 assert.match(service,/onTaskRemoved\(rootIntent:Intent\?\)\{VoiceConversation\.end\(\)/);
 assert.match(service,/FOREGROUND_SERVICE_TYPE_MICROPHONE/);
 const manifest=read("android-native/app/src/main/AndroidManifest.xml");
 assert.match(manifest,/\.feature\.voice\.VoiceSessionService" android:exported="false" android:foregroundServiceType="microphone" android:stopWithTask="false"/);
 // Ending after silence is a choice and off until somebody makes it (owner decision 2027-01-02).
 assert.match(session,/getBoolean\("end_after_silence",false\)/);
 assert.match(screen,/val readySince=vm\?\.readySince \?: 0L/);
 assert.match(screen,/CortexMonitor\([^\n]*rememberCortexMetrics\(readySince\)\)/);
 assert.match(read(main+"feature/chat/AksaraSettings.kt"),/CortexMonitorSettings\(CortexSessionOwner\.peek\(\)\)/);
 assert.doesNotMatch(screen,/CortexCompactMetrics|val runtimeMetrics=/);
});

test("Phase IV shares provider overview, contextual Listen and simplified display-only Cortex facts",()=>{
 const o=read(main+"feature/chat/AksaraOverlay.kt"),p=read(main+"feature/chat/ProviderHealthContent.kt"),s=read(main+"feature/chat/AksaraScreen.kt"),dashboard=read(main+"feature/dashboard/DashboardPanel.kt");
 const access=read(main+"feature/chat/PersonalProviderContent.kt");
 assert.match(access,/ProviderHealthContent\(state,onRefresh/);
 assert.doesNotMatch(access,/listOf\("Adaptive","BYOK"/);assert.match(access,/AksaraSettingsLine\("BYOK","key"/);
 assert.match(access,/Automatic Adaptive use/);
 const listen=read(main+"feature/chat/MessageListenEngine.kt"),counts=read(main+"core/design/PackageCountLabel.kt"),c=cortexWorkspace();
 const thinking=o.split('if(kind=="connection"||kind=="thinking") {')[1].split("val margins=")[0];
 assert.doesNotMatch(thinking,/NativeThinkingContent\(state,onMode\)/);
 assert.match(thinking,/AdaptiveAccessContent\(state,onRefresh[\s\S]*?onMode=onMode/);
 assert.match(access,/expandedId==AdaptiveMenuRoutes.THINKING/);
 assert.match(thinking,/AdaptiveAccessContent\(state,onRefresh/);
 assert.doesNotMatch(thinking,/AdaptiveEntryRow|onNavigate\("connection"\)/);
 assert.doesNotMatch(p,/AdaptiveNeuralOverview\(state,/);
 assert.match(p,/ProviderConnectionStatus\.expected\.forEach/);
 const action=s.slice(s.indexOf('val actions=if(showActions) buildList'),s.indexOf('if(ai&&onRetry!=null)')+30);
 assert.ok(action.includes('MessageContextAction')&&action.includes('onListen')&&action.includes('onCopy'));
 assert.doesNotMatch(action,/MessageContextAction\("Branch"/);
 assert.ok(action.indexOf('onListen')<action.indexOf('onCopy'));
 assert.doesNotMatch(s,/LiveExecutionFeedback\(state\)/);
 // One voice for books and replies: nothing that is read aloud leaves the phone.
 assert.doesNotMatch(listen,/StudioGateway|OkHttp|HttpURLConnection/);
 assert.match(listen,/TextToSpeech\(app\)/);
 assert.match(listen,/abandonAudioFocusRequest/);
 assert.match(s,/cancelSpeech\(\);stopListening\(\)/);
 const footer=dashboard.indexOf('testTag("dashboard-footer")');
 assert.ok(footer>dashboard.indexOf('DashboardContent(state'));
 assert.ok(dashboard.indexOf('testTag("dashboard-new-chat")')>footer);
 assert.ok(dashboard.indexOf('testTag("dashboard-new-chat")')<dashboard.indexOf('fun ColumnScope.DashboardContent'));
 assert.match(c,/packageCountLabel\(count,group.packages.size\)/);
 assert.match(counts,/count==total\) total.toString\(\)/);
 assert.match(c,/shellEnv\["AKSARA_ANDROID_RELEASE"\]=android.os.Build.VERSION.RELEASE/);
});


test("Post-install dashboard, provider directory, notification glass and Linux Git PATH refinements",()=>{
  const today=read(main+"feature/today/TodayScreen.kt");
  assert.ok(!today.includes("Aksara Tutorial"));
  assert.ok(!today.includes("Aksara AI Tutorial"));
  assert.ok(!today.includes("TutorialScreen("));
  assert.ok(!today.includes("TutorialRegistry"));
  assert.ok(!today.includes('detailWindow=="tutorial"'));

  const provider=read(main+"feature/chat/ProviderHealthContent.kt");
  // The AI Models directory no longer duplicates Cortex agent status; the agents keep their Cortex owner.
  assert.doesNotMatch(provider,/opencode|Agentic/i);
  assert.match(require("./lib/ui-source.cjs").cortexWorkspace(),/OPENCODE\("OpenCode","opencode"/);
  assert.doesNotMatch(provider,/androidx\.compose\.animation\.core|foundation\.border|foundation\.clickable|foundation\.background/);

  const notification=read(main+"feature/chat/AksaraNotificationSettings.kt");
  // Owner, 26 December: the channels are grouped by the app that owns them, one row each, and Android keeps the switches.
  assert.match(notification,/channels\.groupBy\{notificationOwner\(it\.id\)\}/);
  assert.match(notification,/for\(owner in listOf\("Aksara","Stream","Mochy",OTHER_NOTIFICATIONS\)\)/);
  assert.match(notification,/AksaraSettingsCluster \{\s*rows\.forEach\{channel->/);
  assert.match(notification,/ACTION_CHANNEL_NOTIFICATION_SETTINGS/);
  // Owner, 1 January: Today holds the weather, prayer times, the date and the next holiday.
  assert.equal(today.match(/^\s*TodayCard\(Modifier/gm)?.length,4);
  assert.match(today,/uiLabel\("Prayer Times","Waktu Solat"\)/);
  assert.match(today,/uiLabel\("Next holiday","Cuti seterusnya"\)/);
  assert.doesNotMatch(today,/TodayMap|"GitHub"|TodayWeather/);

  const cortexRuntime=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt");
  assert.match(cortexRuntime,/const val sourceRevision = "50ccea5b22f029d576a6810d3dd0d4786424ebcf"/);
  assert.match(cortexRuntime,/"PATH=" \+ guestPath\(context, originalPath\)/);
  assert.match(cortexRuntime,/private fun guestPath\(context: Context, path: String\)/);
  assert.doesNotMatch(cortexRuntime,/aksara-path\.sh|AksaraLinuxRuntime/);
  const doctor=read("android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor");
  assert.match(doctor,/aksara-doctor-functional full gh/);
  assert.match(read("android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor-functional"),/gh auth setup-git --hostname github\.com/);
});

// The app exposes the speech contract; the bundled Sherpa runtime is pinned.
test("the engines stay separate modules and native speech binaries require an explicit source pin",()=>{
  const modules=["runtime","voice","knowledge-graph"];
  assert.ok(!fs.existsSync(path.join(__dirname,"../android-native/engine/avatar")),"retired avatar module must not remain");
  const gradle=read("android-native/app/build.gradle.kts");
  for(const m of modules)assert.ok(gradle.includes('project(":engine:'+m+'")'),m);
  assert.match(gradle,/implementation\(project\(":engine:local-inference"\)\)/);
  assert.match(gradle,/implementation\(project\(":engine:speech-local"\)\)/);
  const speech=read("android-native/engine/speech-local/build.gradle.kts");
  assert.ok(speech.includes('providers.gradleProperty("aksaraSherpaBundle")'));
  assert.ok(speech.includes('jniLibs.srcDir'));
  const build=read(".github/workflows/aksara-cortex-preview.yml");
  assert.ok(build.includes("prepare_bundled_speech.py prepare"));
  assert.ok(build.includes("prepare_bundled_speech.py verify"));
  assert.doesNotMatch(build,/aksaraWhisperSource|whisper\.cpp/);
  for(const m of modules){
    assert.doesNotMatch(read("android-native/engine/"+m+"/build.gradle.kts"),/project\s*\(\s*["']:engine:(?:local-inference|speech-local)["']/);
  }
  const settings=read("android-native/settings.gradle.kts");
  for(const m of ["local-inference","speech-local"])assert.ok(settings.includes('include(":engine:'+m+'")'),m);
});
