"use strict";
// Owner-approved Dashboard panel, Main Chat navigation and responsive windows.
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"..");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
const panel=read(main+"feature/dashboard/DashboardPanel.kt");
const modules=read(main+"feature/dashboard/DashboardModules.kt");
const screen=read(main+"feature/chat/AksaraScreen.kt");
const settings=read(main+"feature/chat/AksaraSettings.kt");
const directory=read(main+"feature/core/WorkspaceDirectory.kt");

test("module identities live in one file, in the owner's order, without protected names",()=>{
 const rows=[...modules.matchAll(/DashboardModule\("([a-z]+)","([^"]+)","([^"]+)"/g)].map(m=>[m[2],m[3]]);
 assert.deepEqual(rows,[["Mochy","Music Player"],["Stream","Videos & Channels"],["Editor","Video Projects"],["Studio","Generative Media"],
  ["Today","Weather & Prayer"],["Crypto","Bitcoin & News"],["Browser","Explore the Web"],["Warden","Network Protection"],
  ["Gutenberg","Classic Books"],["Philosophy","Words of Wisdom"],["Typewriter","Drafts & Pages"],["Literature","Puisi Gaya Bebas"],
  ["Ordinary Puzzles","Games & Logic"]]);
 for(const [name] of rows.filter(([n])=>!["Studio","Browser","Literature","Today","Gutenberg","Philosophy"].includes(n)))
  for(const [file,source] of [["panel",panel],["screen",screen],["settings",settings]])assert.ok(!source.includes('"'+name+'"'),file+" repeats "+name);
 // Upstream names stay in class names, never in a text a person reads.
 assert.doesNotMatch((modules+panel).replace(/_ACTIVITY="[\w.]+"/g,""),/NewPipe|"Concat/i);
});

test("a card needs a wired route or an Activity that resolves in this package",()=>{
 assert.match(modules,/module\.route!=null\|\|module\.activity\?\.let\(resolves\)==true/);
 assert.match(modules,/Intent\(\)\.setClassName\(context,activity\)/);
 assert.match(modules,/packageManager\.resolveActivity\(/);
 assert.match(directory,/availableModules\(DashboardModules\.all\)\{moduleResolves\(context,it\)\}/);
 assert.doesNotMatch(panel,/coming soon|akan datang|placeholder/i);
 // Every in-app route a card can open has a branch in the chat screen or the overlay.
 const overlay=read(main+"feature/chat/AksaraOverlay.kt");
 for(const [,route] of modules.matchAll(/_ROUTE(?::String\?)?="([a-z-]+)"/g))
  assert.ok(screen.includes('"'+route+'"')||overlay.includes('"'+route+'"'),route);
});

test("panel content follows the approved order with Search Messages and New Chat fixed together below",()=>{
 const fixed=['ChatSearchResults(','testTag("dashboard-footer")','"dashboard-search"','testTag("dashboard-new-chat")','item("pinned"'].map(x=>panel.indexOf(x));
 assert.match(panel,/DashboardSearchPill\(uiLabel\("Search Messages"/);
 assert.match(panel,/chatPanel=true/);
 assert.match(read(main+"feature/dashboard/DashboardLayout.kt"),/CHAT_PANEL_RATIO=\.80f/);
 assert.ok(fixed.every((at,i)=>at>0&&(i===0||at>fixed[i-1])),fixed.join());
 // Meaning is a read of the existing memory index, never a second store or a request to a provider.
 assert.match(read(main+"feature/chat/ChatDerivedContextCoordinator.kt"),/fun searchMeaning\([\s\S]{0,600}searchArchive\(/);
 const order=['item("pinned"','item("chats"'].map(x=>panel.indexOf(x));
 assert.ok(order.every((at,i)=>at>0&&(i===0||at>order[i-1])),order.join());
 assert.doesNotMatch(panel,/DashboardHeading\("Explore AKSARA"\)/); assert.match(directory,/DashboardModule\("category-aksara","Aksara Playground"/); assert.match(directory,/DashboardModule\("category-cortex","Cortex Ubuntu LTS"/); assert.doesNotMatch(directory,/AksaraButton\("Explore /);
 // A card answers a tap with sound, touch and its logo before the page covers it; reduced motion waits for nothing.
 assert.match(panel,/AksaraFeedback\.play\(context,AksaraSound\.SWITCH\)[\s\S]{0,120}AksaraHapticEvent\.CONFIRM[\s\S]{0,60}if\(!motion\)latest\(\) else/);
 assert.match(panel,/AksaraText\(primary,size=16f\*fit,line=20f,weight=600/);
 const menu=panel.slice(panel.indexOf("fun ExploreMenu("),panel.indexOf("fun DashboardSection("));
 assert.match(menu,/val heading=options\.firstOrNull\(\)\?\.secondary\?:title/);
 assert.match(menu,/AksaraDialogHeader\(heading,onBack=onClose\)/);
 assert.match(menu,/AksaraText\(module\.primary,Modifier\.weight\(1f\),size=15f,line=20f,weight=600,color=AksaraUnifiedGlass\.primary\)/);
 assert.doesNotMatch(menu,/AksaraText\(module\.secondary/);
 assert.ok(panel.indexOf('testTag("dashboard-new-chat")')<panel.indexOf("fun ColumnScope.DashboardContent("),"New Chat is outside the scrolling grid");
 assert.match(panel,/\.draggable\(/);
 assert.match(panel,/fluidityBackProgress\(/);
});

test("Main Chat has only Dashboard and Settings, and every moved entry has exactly one home",()=>{
 const top=screen.split('testTagCompat("topbar")')[1].split("WorkspaceIslandSlot(false,state,onStop)")[0];
 assert.deepEqual([...top.matchAll(/WorkspaceHeaderIcon\("([^"]+)","([^"]+)"/g)].map(m=>m[2]),["Dashboard","Settings"]);
 // Settings opens no other screen of the app, and Attachment offers no entry for Shared Workspace: Cortex has Storage for that.
 assert.doesNotMatch(settings,/onOpen\(/);
 assert.match(screen,/onSharedWorkspace=\{open\("explorer"\)\}/);
 for(const route of ["today","crypto","library-shortcut","gutenberg","quote-library"]){
  assert.ok(modules.includes('_ROUTE="'+route+'"'),route);
 }
 assert.match(modules,/DashboardModule\("browser",[^\n]*activity=BROWSER_ACTIVITY/);
 assert.doesNotMatch(screen,/"portal"|"search-hub"/);
 for(const gone of ["AksaraHub.kt","AksaraSearchHub.kt"])assert.ok(!fs.existsSync(path.join(root,main,"feature/chat",gone)),gone);
 // Both workspaces carry the Chat | Code selector.
 assert.match(screen,/WorkspaceBottomNavigation\(WorkspaceDestination.CHAT\)/);
 assert.match(require("./lib/ui-source.cjs").cortexWorkspace(),/WorkspaceBottomNavigation\(WorkspaceDestination.CODE\)/);
});

test("no screen locks its orientation and the main window is laid out again in place",()=>{
 for(const file of ["android-native/app/src/main/AndroidManifest.xml","android-native/app/src/debug/AndroidManifest.xml"])
  assert.doesNotMatch(read(file),/screenOrientation/,file);
 const activity=read("android-native/app/src/main/AndroidManifest.xml").match(/<activity[^>]*android:name="\.MainActivity"[^>]*>/)[0];
 for(const change of ["orientation","screenSize","smallestScreenSize","screenLayout","keyboardHidden"])assert.ok(activity.includes(change),change);
 const walk=dir=>fs.readdirSync(path.join(root,dir),{withFileTypes:true}).flatMap(e=>e.isDirectory()?walk(dir+"/"+e.name):e.name.endsWith(".kt")?[dir+"/"+e.name]:[]);
 for(const dir of ["android-native/app/src/main/java","android-native/app/src/cortex/java"])
  for(const file of walk(dir))assert.doesNotMatch(read(file),/requestedOrientation|setRequestedOrientation/,file);
});

test("pins and names are encrypted beside the archive and never enter an export",()=>{
 const store=read(main+"core/storage/SessionStore.kt");
 assert.match(store,/session-marks-v1\.enc/);
 assert.match(read(main+"feature/chat/ChatLocalEraseCoordinator.kt"),/SessionMarks/);
 const actions=read(main+"feature/chat/ChatSessionActions.kt");
 for(const label of ["Pin","Unpin","Rename","Share","Export JSON","Delete"])assert.ok(actions.includes('"'+label),label);
});

test("the space kept for the Dynamic Island never becomes negative while its spring settles",()=>{
 assert.match(screen,/val islandSlotHeight=islandSlotSpring\.coerceAtLeast\(0\.dp\)/);
 assert.match(screen,/LocalWorkspaceIslandHeight provides islandSlotHeight/);
});

test("Global Focus covers the wallpaper beside the Dashboard in Main Chat and in Cortex",()=>{
 assert.match(screen,/AksaraModalFocusLayer\(scene,\{pages\.focus\.value\}/);
 assert.match(read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt"),/val modalFocus by aksaraModalFocusProgress\(open\|\|nativeRequest!=null\)/);
});

test('Applications built together share one media button receiver and one Material library',()=>{
 const manifest=fs.readFileSync('android-native/app/src/main/AndroidManifest.xml','utf8');
 // Media3 refuses to start a playback service when the package declares two of these.
 assert.equal((manifest.match(/<action android:name="android\.intent\.action\.MEDIA_BUTTON"/g)||[]).length,1);
 const version=fs.readFileSync('android-native/settings.gradle.kts','utf8').match(/material3[^\n]*?(1\.\d+\.\d+(?:-alpha\d+)?)/)[1];
 assert.ok(fs.readFileSync('android-native/build.gradle.kts','utf8').includes(version));
});

test('The map is gone with its library, service and permission, and an update deletes what it kept',()=>{
 const read=name=>fs.readFileSync('android-native/app/'+name,'utf8');
 assert.doesNotMatch(read('build.gradle.kts'),/maplibre/i);
 assert.doesNotMatch(read('src/main/AndroidManifest.xml'),/FOREGROUND_SERVICE_LOCATION|TodayNavigationService/);
 assert.match(read('src/main/java/my/aksara/nativeapp/feature/chat/AmbientIntelligence.kt'),/RetiredMapCleanup\.run\(app\)/);
});

test('Widgets carry no gold, no frame and no sample as if it were a reading',()=>{
 const res='android-native/app/src/main/res/';
 for(const name of ['clock','weather','prayer','today','quick_access']){
  const layout=fs.readFileSync(res+`layout/aksara_${name}_widget.xml`,'utf8'),info=fs.readFileSync(res+`xml/aksara_${name}_widget_info.xml`,'utf8');
  assert.doesNotMatch(layout,/#[0-9A-Fa-f]{6}|AKSARA ·|Kali/,name);
  assert.match(info,/initialLayout="@layout\/aksara_widget_loading"/,name);
 }
 assert.doesNotMatch(fs.readFileSync(res+'drawable/aksara_widget_background.xml','utf8'),/stroke|gradient/);
 const widgets=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/AksaraHomeWidgets.kt','utf8');
 assert.match(widgets,/open\(context,"weather",54\)/);
 assert.doesNotMatch(widgets,/setExact|requestLocationUpdates|getCurrentLocation/);
});

test('A card never says its own name twice',()=>{
 const sources=['android-native/app/src/main/java/my/aksara/nativeapp/feature/dashboard/DashboardModules.kt',
  'android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexDashboard.kt'].map(p=>fs.readFileSync(p,'utf8')).join('\n');
 const cards=[...sources.matchAll(/DashboardModule\("[^"]+","([^"]+)","([^"]+)"/g)];
 assert.equal(cards.length,23);
 const stem=word=>word.toLowerCase().slice(0,5);
 for(const [,name,line] of cards)for(const word of name.split(' '))assert.ok(!line.split(' ').some(other=>stem(other)===stem(word)),`${name}: ${line}`);
});

// Owner, 2 January 2027: the tile of Cortex alone has a colour, and every tile has the same dark background.
test('every Explore logo is black and white except Cortex, on one background', () => {
  const folder = path.join(__dirname, '..', 'android-native/app/src/main/res/drawable');
  const logos = fs.readdirSync(folder).filter(name => /^dashboard_.*\.xml$/.test(name));
  assert.equal(logos.length, 24);
  for (const name of logos) {
    const xml = fs.readFileSync(path.join(folder, name), 'utf8');
    assert.equal(xml.split('M15 1H33C42 1 47 6 47 15V33C47 42 42 47 33 47H15C6 47 1 42 1 33V15C1 6 6 1 15 1Z').length, 2, `${name} has one background`);
    if (name === 'dashboard_cortex.xml') continue;
    assert.match(xml, /startColor="#141518" android:endColor="#4A4C52"/, name);
    for (const [, hex] of xml.matchAll(/"#(?:[0-9A-F]{2})?([0-9A-F]{6})"/gi)) {
      const channels = [0, 2, 4].map(at => parseInt(hex.slice(at, at + 2), 16));
      assert.ok(Math.max(...channels) - Math.min(...channels) <= 24, `${name} has the colour #${hex}`);
    }
  }
});

test("Explore cards show a single category line above the original logo and defer launches",()=>{
 const card=panel.slice(panel.indexOf("fun DashboardCard("),panel.indexOf("fun ExploreMenu("));
 assert.match(modules,/dashboard_mochy,category="Music"/);
 assert.match(card,/AksaraText\(primary,[^\n]*maxLines=1[\s\S]*painterResource\(module.artwork\)/);
 assert.doesNotMatch(card,/module.secondary/);
 assert.match(directory,/DashboardCard\(item,heights\[index\],fit\)[\s\S]*category=item.category/);
 assert.match(directory,/ExploreMenu\(title,modules,[\s\S]*openModule\(context,module\)/);
 // Owner, 2 January: a window over Explore or Core is in focus, and the page behind it is blurred like behind every other window.
 assert.match(directory,/windowOpen=category!=null\|\|openList!=null\|\|licences\|\|works/);
 assert.match(directory,/DirectoryWindows\([^\n]*\n[\s\S]*?if\(list!=null\)OpenSourceListPage[\s\S]*?OpenSourceNoticesPage[\s\S]*?OpenSourceJournalPage[\s\S]*?ExploreMenu\(/);
 assert.match(directory,/fun DirectoryWindows\([\s\S]*?AksaraModalFocusLayer\(scene,focus/);
 assert.match(panel,/modules.filter\{it.category==title\}/);
});

test("pinned chat actions use the pin icon without changing the menu action",()=>{
 const pinned=panel.slice(panel.indexOf('items(pinned'),panel.indexOf('item("chats"'));
 const recent=panel.slice(panel.indexOf('items(recent'),panel.indexOf('fun primaryStyle'));
 assert.match(pinned,/pinned=true\)\{onActions\(session.startId\)\}/);
 assert.doesNotMatch(recent,/pinned=true/);
 assert.match(panel,/if\(pinned\)AksaraIcon\("pin"/);
 assert.match(panel,/\.heightIn\(min=48\.dp\)[\s\S]{0,300}onLongClick=onActions/);
 assert.match(panel,/\.semantics\{selected=current\}/);
 assert.match(panel,/item\("pinned-divider"/);
 assert.doesNotMatch(panel.slice(panel.indexOf("fun DashboardChatRow"),panel.indexOf("fun DashboardMore")),/DashboardMore\(/);
 assert.match(panel,/onLongClick=onActions,onClick=onOpen/);
});

test("removed native workspaces leave no cards, routes or workspace sources",()=>{
 for(const id of ["video","office","learning","world"])
  assert.doesNotMatch(modules,new RegExp('DashboardModule\\("'+id+'"'));
 assert.doesNotMatch(modules,/nativeWorkspaceRoutes/);
 assert.ok(!require("node:fs").existsSync(main+"feature/explore/ExploreApps.kt"));
 const device=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/DashboardAppsOpenTest.kt");
 const routeIds=[...modules.matchAll(/DashboardModule\("([a-z]+)",[^\n]*\broute=/g)].map(m=>m[1]).sort();
 const markers=[...device.matchAll(/^\s*"([a-z]+)"->By\.(?:text|desc|res)\("([^"]+)"\)/gm)];
 assert.deepEqual(markers.map(m=>m[1]).sort(),routeIds);
});

test("dashboard search and new-chat use the shared inset control tone without changing Floating or optics",()=>{
 const root="android-native/app/src/main/java/my/aksara/nativeapp/";
 const design=fs.readFileSync(root+"core/design/AksaraDesign.kt","utf8");
 const search=fs.readFileSync(root+"feature/dashboard/DashboardSearch.kt","utf8");
 const panel=fs.readFileSync(root+"feature/dashboard/DashboardPanel.kt","utf8");
 const cortex=fs.readFileSync("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexDashboard.kt","utf8");
 const directory=fs.readFileSync(root+"feature/core/WorkspaceDirectory.kt","utf8");
 assert.match(search,/dashboardControlSurface=true/);
 assert.match(panel,/icon="new-message"[^\n]+dashboardControlSurface=true/);
 assert.match(cortex,/DashboardSearchPill\(uiLabel\("Search Tutorials"/);
 assert.match(design,/LiquidGlassRole.Floating -> AksaraGlassTokens.floatingSurfaceTone/);
 assert.match(design,/val tone = if\(dashboardControlSurface\) AksaraGlassTokens.dashboardControlTone/);
 assert.match(design,/val material = if\(nestedOptical\) LiquidGlassRole.Row else requested/);
 assert.doesNotMatch(directory,/val viewport = grid.layoutInfo.viewportSize.height/);
 assert.match(directory,/snapshotFlow\s*\{\s*grid.layoutInfo.viewportSize.height\s*\}\.first\s*\{\s*it\s*>\s*0\s*\}/);
});


test("workspace selection surfaces follow the actual committed route and reuse Core card geometry",()=>{
 const nav=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt","utf8");
 const root=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 assert.match(directory,/ExploreCategorySelector\(cortex\)\{next->cortex=next;category=null\}/);
 assert.match(directory,/dashboardTitleFit\(selectors,maxWidth,2\)/);
 assert.match(directory,/dashboardCardHeights\(selectors,maxWidth,2,fit\)/);
 assert.match(directory,/DashboardCard\(module,heights\[index\],fit,selected=\(index==1\)==cortex\)/);
 assert.match(panel,/aksaraMotionClick\(hapticFeedback=selected!=null,selected=selected,onClick=activate\)/);
 assert.match(panel,/aksaraMotionColor\(if\(selected\)AksaraThemeState.selectedSurface else Color.Transparent\)/);
 assert.match(root,/activeDestination=WorkspaceDestination.entries.firstOrNull\{it.page==currentPage\}/);
 assert.match(root,/LocalWorkspaceNavigationIndicator provides navigationIndicator/);
 assert.match(nav,/workspaceIndicatorProgress[\s\S]*animateFloatAsState\(selected.ordinal.toFloat\(\),[\s\S]*tween\(AksaraMotionTokens.selectionMs\) else snap\(\)/);
 assert.match(nav,/heightIn\(min=56.dp\),[\s\S]*radius=24.dp,role=LiquidGlassRole.Floating/);
 assert.match(nav,/drawRoundRect\(selectionTone,[\s\S]*cornerRadius=CornerRadius\(h\/2f\)\)/);
 assert.match(nav,/aksaraMotionClick\(selected=current,onClick=/);
 assert.match(nav,/AksaraIcon\(item.icon,Modifier.size\(22.dp\),ink,navigationInk=true\)/);
 assert.match(nav,/WorkspaceHeaderHeight=72.dp/);assert.match(nav,/WorkspaceBisikSize=64.dp/);
});

test("Explore category icons are distinct from bottom navigation icons",()=>{
 assert.match(directory,/DashboardModule\("category-aksara","Aksara Playground","","sparkles"\)/);
 assert.match(directory,/DashboardModule\("category-cortex","Cortex Ubuntu LTS","","server"\)/);
});
