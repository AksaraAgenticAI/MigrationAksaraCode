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
test("Cortex removes only onboarding heading, retains consent and content; quick labels use white Inter", () => {
  const s = read(cortex);
  assert.doesNotMatch(s,/Text\("Cortex Initialization"/);
  for (const text of ["Tanpa PRoot","Tanpa Root Access","Persistent Storage","Taip setuju untuk mula.","Awaiting Consent"]) assert.ok(s.includes(text));
  assert.match(s,/label in setOf\("GitHub","Packages","Doctor","Storage"\)\) pale/);
  assert.match(s,/fontFamily=FluidityTypography.body,fontWeight=FontWeight.Medium/);
});
test("Motion timing retains shared tokens and protected literary scope", () => {
  const s = read(main+"core/design/AksaraMotion.kt");
  for(const text of ["pressMs=90","entranceMs=220","exitMs=180","LocalAksaraMotionLocked","aksaraAnimationsEnabled()"]) assert.ok(s.includes(text));
});

test("Typography uses bundled Manrope for dialog headings and JetBrains Mono for agent output",()=>{
  const font=fs.readFileSync(path.join(root,"android-native/app/src/main/res/font/manrope_variable.ttf"));
  assert.ok(font.length>100000);
  assert.match(read(main+"core/design/AksaraFluidity.kt"),/R\.font\.manrope_variable/);
  assert.match(read(main+"feature/chat/OfficialPluginsDialog.kt"),/AksaraDialogHeader\(/);
  assert.match(read(main+"feature/chat/AksaraGlassModal.kt"),/weight=600,family=FluidityTypography.dialog/);
  assert.match(read(main+"core/design/FluidityMarkdown.kt"),/if\(terminalOutput\)my\.aksara\.nativeapp\.R\.font\.jetbrains_mono_regular/);
});
test("Nous mark uses original upstream artwork",()=>{
  const b=fs.readFileSync(path.join(root,"android-native/app/src/main/res/drawable-nodpi/nous_research_mark.png"));
  assert.equal(require("node:crypto").createHash("sha1").update("blob "+b.length+"\0").update(b).digest("hex"),"f915fdcfd2a290f7096871643f3638dbd8a8912c");
  assert.match(read(main+"feature/chat/OfficialOrganizationMark.kt"),/R\.drawable\.nous_research_mark/);
});
test("Resource-aware inference admission and release preserve cancellation",()=>{
  const s=read(main+"core/network/NativeInferenceScheduler.kt");
  assert.match(s,/coerceIn\(1,2\)/);
  assert.match(s,/finally/);
  assert.match(s,/ensureActive\(\)/);
  assert.match(read(main+"feature/chat/ChatViewModel.kt"),/NativeInferenceScheduler.configure \{ NativeResourceGovernor.parallelism\(app\) \}/);
});


test("Today revival uses the existing pager and matches all three circular header buttons",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt");
  const top=s.split('testTagCompat("topbar")')[1].split('testTagCompat("conversation")')[0];
  assert.match(s,/val todayPage = 0/);
  assert.doesNotMatch(s,/todayEnabled/);
  assert.match(s,/onOpenToday=\{scope.launch\{navigateDashboard\(todayPage\)\}\}/);
  assert.match(s,/if\(motionBudget && aksaraAnimationsEnabled\(\)\)/);
  assert.match(top,/focus.clearFocus\(\);keyboard\?\.hide\(\);onOpenToday\(\)/);
  const icons=[...top.matchAll(/icon="(menu|search|grid|settings)",height=44.dp,radius=13.dp,iconSize=19.dp,contentColor=AksaraUnifiedGlass.primary/g)].map(x=>x[1]);
  assert.deepEqual(icons,["menu","search","grid","settings"]);
  assert.doesNotMatch(top,/oleh Shaiful Ridhwan/);
  const d=read(main+"core/design/AksaraDesign.kt");
  assert.match(d,/"menu" to listOf\("M4 6h16M4 12h16M4 18h16"\)/);
  assert.match(d,/icon!=null && label.isEmpty\(\)/);
});
test("Dashboard retains all six destinations, ocean and freshness; prayer countdown is detail-only",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), d=read(main+"feature/today/TodayDetailWindows.kt");
  for(const key of ["tutorial","clock","weather","prayer","crypto","development"])assert.ok(s.includes('detailWindow="'+key+'"'),key);
  assert.match(s,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(wallpaperBackdrop\),ocean=true\)/);
  assert.doesNotMatch(s,/AksaraText\("Kalendar Malaysia"|AksaraText\("Cuaca & Lokasi"|Seterusnya: /);
  assert.match(s,/val upcoming=name==countdown\?\.first/);
  assert.match(s,/detectVerticalDragGestures/);
  assert.match(s,/coins.take\(3\)/);
  assert.match(s,/TodayFreshness.STALE/);
  assert.match(d,/PrayerDetail\(prayer,monthly,clock.toLocalTime\(\),onPrayerZoneSelected\)/);
  assert.match(d,/nextPrayer\(data,now\)/);
  assert.match(d,/prayerTimelineProgress\(data,now\)/);
});
test("Header lens is scoped and content backing is transparent without changing modal tint",()=>{
  const s=read(main+"feature/chat/AksaraScreen.kt"), c=read(cortex);
  const d=read(main+"core/design/AksaraDesign.kt"), f=read(main+"core/design/AksaraFluidity.kt");
  for(const source of [s,c]){
    assert.match(source,/refractionScale=.55f/);
    assert.match(source,/role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent/);
  }
  assert.match(d,/LiquidGlassRole.Modal -> Color\(0x650B1722\)/);
  assert.match(d,/refractionScale:Float=1f/);
  assert.match(f,/band\*0.72\*bevel\*strength/);
});
test("Cortex sessions share actual press interaction with a spring-selected tint and no gold line",()=>{
  const s=read(cortex), m=read(main+"core/design/AksaraMotion.kt");
  const chip=s.split("private fun CortexSessionChip(")[1].split("private fun CortexAgentSlotPreview(")[0];
  assert.match(chip,/aksaraMotionClick\(selected=selected,onClick=onSelect\)/);
  assert.match(chip,/springSelection=true/);
  assert.match(chip,/border=Color.Transparent,surfaceTint=selectedTint/);
  assert.doesNotMatch(chip,/drawLine\(|border=outline/);
  assert.match(m,/val pressed by interaction.collectIsPressedAsState\(\)/);
  assert.match(m,/pressLayer.selectable\([\s\S]*?interactionSource=interaction/);
  assert.match(m,/pressLayer.clickable\([\s\S]*?interactionSource=interaction/);
  assert.match(m,/hapticFeedback&&selected!=true/);
});


test("Today has one permanent pager route, one overlay host and six shared glass tiles",()=>{
  const s=read(main+"feature/today/TodayScreen.kt"), c=read(main+"feature/chat/AksaraScreen.kt");
  assert.equal((s.match(/TodayCard\(Modifier/g)||[]).length,6);
  assert.match(s,/modifier\.aksaraBouncyClick\(onClick=onClick\)/);
  assert.match(s,/role=LiquidGlassRole.Floating,border=Color.Transparent,content=content/);
  assert.doesNotMatch(s,/var showLocationDialog/);
  assert.match(s,/val showLocationDialog=detailWindow=="location-permission"/);
  assert.match(s,/if\(detailWindow=="tutorial"\)[\s\S]*?else if\(!showLocationDialog\)[\s\S]*?else \{/);
  assert.match(s,/if\(active && detailWindow!=null\)Modifier.hazeSource\(scene\)/);
  assert.match(s,/CompositionLocalProvider\(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress\)/);
  assert.match(s,/LocalFluidityIme provides imeOpen/);
  assert.match(s,/val feedActive=active && resumed/);
  assert.match(s,/LaunchedEffect\(feedActive,epoch,refreshTick,permissionLocation,manualPrayerZone\)/);
  assert.match(s,/LaunchedEffect\(permissionLocation\)/);
  assert.match(s,/var dragDown=0f/);
  assert.doesNotMatch(s,/var dragDown by remember/);
  assert.match(c,/TodayScreen\(active=pagerState.settledPage==todayPage/);
  assert.match(c,/todayPage -> !todayDialogVisible/);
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
  assert.match(r,/Tekan ikon tiga baris di kiri header Main Chat/);
  assert.match(r,/Buka kad waktu solat untuk countdown, progress/);
  assert.doesNotMatch(r,/Akses swipe Today ditangguhkan/);
});
