const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const s=require("./lib/ui-source.cjs").cortexWorkspace();
const n=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraRuntimeService.kt','utf8');
test('Cortex fixed slots use real session count',()=>{
 assert.match(s,/MAX_CORTEX_SESSIONS = 2/);
 assert.match(s,/val next = TerminalSession\(/);
 assert.match(s,/sessions\[CortexSlot.MAIN\] = next/);
 assert.match(s,/closing\.forEach \{ it\.finishIfRunning\(\) \}/);
 assert.match(s,/activeCount = activeSlots.size/);
 assert.match(s,/val active = \(sessions.filterValues \{ it.isRunning \}.keys \+ nativeAgents.activeSlots\(\)\).size/);
 assert.match(s,/AksaraRuntimeService.update\(getApplication<Application>\(\), active, operations\)/);
 assert.match(n,/val count = lease.sessions/);
 assert.match(n,/Cortex Engine · \$count active /);
 assert.match(n,/backgroundUiLabel\(this,/);
});
test('Cortex retains native terminal and glass modal, samples real metrics',()=>{
 assert.match(s,/TerminalView\(ctx,null\)/);
 assert.match(s,/CortexTerminalStyle\.apply\(this,terminalTheme\)/);
 assert.match(s,/internal fun CortexModal\(/);
 assert.doesNotMatch(s,/AlertDialog\(/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme\.current,imeAware=title in setOf\("SSH","Backup"\),refinedWallpaperOptics=title in setOf\("Tutorial Library","Smart Clipboard"\),open=open\)/);
 assert.match(s,/getElapsedCpuTime\(\)/);
 assert.match(s,/getMemoryInfo\(it\)/);
 assert.match(s,/android\.os\.StatFs/);
 assert.match(s,/vm\.exportDocument\(exportPath,it\)/);
});

test('Cortex presents one Terminal workspace with no header selector or tab semantics',()=>{
 assert.doesNotMatch(s,/CortexModalAction\("Close","close",onClose\)/);
 assert.doesNotMatch(s,/fun (newTab|closeTab)\(/);
 assert.doesNotMatch(s,/CortexEngineSelector|CortexEngineLogo/);
 assert.doesNotMatch(s,/contentDescription="Run as task"/);
 assert.doesNotMatch(s,/SessionChip|selectableGroup\(\)|Role\.Tab/);
});
test('Cortex header carries no resource indicators; System Monitor keeps the full telemetry',()=>{
 assert.doesNotMatch(s,/CortexCompactMetrics|val runtimeMetrics=/);
 assert.doesNotMatch(s,/"APP \$cpu"|"RAM \$ram"|"DISK \$disk"/);
 assert.match(s,/System Monitor/);
 assert.match(s,/getElapsedCpuTime\(\)/);
 assert.match(s,/getMemoryInfo\(it\)/);
 assert.match(s,/android\.os\.StatFs/);
 assert.doesNotMatch(s,/CortexRuntimeStrip/);
 assert.doesNotMatch(s,/listOf\("GitHub" to "repo-branch"/);
});

test('Fixed agent slots launch native sessions only on request',()=>{
 assert.match(s,/MAIN\("Main Session","terminal"/);
 assert.match(s,/OPENCODE\("OpenCode","opencode"/);
 assert.match(s,/CortexSlot.entries/);
 assert.match(s,/slot!=CortexSlot.MAIN && agentUsable\(slot\) && nativeAgents.isOnline\(slot\) -> "Online"/);
 assert.match(s,/slot!=CortexSlot.MAIN -> installedAgents\[slot\]\?\.let\{if\(it=="Verified"\) "Installed" else it\} \?: "Checking"/);
 assert.match(s,/runInterruptible\(Dispatchers.IO\)\{CortexAgentRuntime.healthSnapshot\(app\)\}/);
 assert.match(s,/if\(selectedSlot!=CortexSlot.MAIN && session\?\.isRunning!=true\) return/);
 assert.match(s,/fun command\(value: String\) \{\s*if\(vm\.ssh\.taskLocked\)return\s*if\(vm\.ssh\.selected!=null\)\{\s*vm\.ssh\.report\("Switch to Local to use this Ubuntu command\."\)/);
 assert.match(s,/CortexAgentSlotPreview\(selectedSlot/);
 assert.match(s,/CortexNativeAgentPanel\(selectedSlot/);
 const slotPicker=s.slice(s.indexOf('Row(Modifier.fillMaxWidth().selectableGroup()'),s.indexOf('AksaraGlassSurface(Modifier.weight(1f)'));
 assert.doesNotMatch(slotPicker,/horizontalScroll\(/);
 assert.equal((s.match(/val next\s*=\s*TerminalSession\(/g)||[]).length,2);
});

test('Cortex command dock is integrated and preserves explicit interrupt',()=>{
 assert.match(s,/internal fun CortexCommandBar\(/);
 assert.equal((s.match(/AksaraIcon\("cortex-paste",Modifier\.size\(21\.dp\)/g)||[]).length,2);
 assert.match(s,/AksaraSendGlyph\(enabled \|\| canInterrupt\)/);
 const shared=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt","utf8");
 assert.match(shared,/AksaraIcon\("send",modifier.size\(21.dp\)/);
 assert.match(s,/onInterrupt=\{if\(project!=null\)vm\.ssh\.cancel\(\) else vm\.interrupt\(\)\}/);
 assert.match(s,/onLongClick=if\(canInterrupt\) onInterrupt else null/);
 assert.match(s,/onSend=\{if\(enabled\) onEnter\(\)\}/);
 assert.doesNotMatch(s,/Text\("\$\{vm.activeCount\} sesi · QA"/);
 assert.doesNotMatch(s,/Text\("Ctrl\+C"/);
 assert.doesNotMatch(s,/CortexAction\("Paste"/);
 assert.doesNotMatch(s,/CortexAction\("Enter"/);
 assert.match(s,/WorkspaceBottomNavigation\(WorkspaceDestination.CODE\)/);
 assert.match(s,/CortexSlot.MAIN/);
 assert.doesNotMatch(s,/Text\("Ubuntu 26\.04 · ARM64 · Rootless"/);
});

test('Enter icon has no separate circle, border or background',()=>{
 const dock=s.slice(s.indexOf('internal fun CortexCommandBar('),s.indexOf('internal fun CortexModalAction('));
 const start=dock.lastIndexOf('Box(Modifier.size(40.dp)');
 assert.ok(start>=0,'Aligned Enter control must exist');
 const enter=dock.slice(start);
 assert.match(enter,/AksaraSendGlyph\(/);
 assert.doesNotMatch(enter,/\.(background|border|clip)\(/);
 assert.match(enter,/\.aksaraMotionCombinedClick\(/);
 const motion=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt","utf8");
 assert.match(motion,/pressLayer\.combinedClickable\(/);
});

test('Agent bootstrap checks dependencies and installs the pinned OpenCode',()=>{
 const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-agents','utf8');
 assert.match(script,/curl:curl/);
 assert.match(script,/sudo apt-get install --no-remove -y/);
 assert.match(script,/ensure_agent_prerequisites workstation[\s\S]*?"install_\$agent"/);
 assert.match(script,/cortex_receipt "\$state\/installed-\$agent" verified/);
 assert.match(script,/fed468566215fd38b26abab99018240c0d30772d3f45aee25621664ceff7e360/);
 assert.match(script,/tar -xOzf "\$archive" "\$member" > "\$tmp\/opencode"/);
});

test('Cortex agents use a consistent root path and OpenCode disables mouse capture',()=>{
 const runtime=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt','utf8');
 const bridge=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexAgentRuntime.kt','utf8');
 const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-agents','utf8');
 assert.match(runtime,/Files.isSameFile\(root.toPath\(\), alias.toPath\(\)\)/);
 assert.match(runtime,/fun agentEnv\(/);
 assert.match(s,/prepared.third,CortexPreviewRuntime.agentEnv\(app\)/);
 assert.match(bridge,/CortexPreviewRuntime.agentEnv\(context\)/);
 assert.match(script,/OPENCODE_CLI_CONFIG_CONTENT='\{"mouse":false\}'/);
});

test('Cortex GitHub and package panels stay concise and preserve package counts',()=>{
 assert.doesNotMatch(s,/Termux workspace:|Clone with: gh repo clone OWNER\/REPO/);
 const packages=s.slice(s.indexOf('internal fun CortexPackagesPanel('),s.indexOf('internal fun CortexGitHubPanel('));
 assert.match(s,/CortexPackageGroup\("Git & Essential"/);
 assert.match(packages,/Text\(group\.name/);
 assert.match(packages,/packageCountLabel\(count,group\.packages\.size\)/);
 assert.doesNotMatch(packages,/group\.packages\.joinToString/);
});
test('Cortex extra keys emit virtual keyboard events and expose a direct IME control',()=>{
 assert.match(s,/fun showTerminalKeyboard\(\)/);
 assert.match(s,/manager\.showSoftInput\(view,0\)/);
 assert.match(s,/if\(label=="Keyboard"\)\{showTerminalKeyboard\(\);return\}/);
 // Post-build #754: key dispatch lives in the shared TerminalExtraKeys, latched modifiers consumed once.
 const keys=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/core/linux/TerminalModifierLatch.kt","utf8");
 assert.match(keys,/KeyCharacterMap\.VIRTUAL_KEYBOARD/);
 assert.match(keys,/KeyEvent\.FLAG_SOFT_KEYBOARD,\s*InputDevice\.SOURCE_KEYBOARD/);
 assert.match(s,/TerminalExtraKeys\.dispatch\(view,code,modifiers\.takeMeta\(\)\)/);
 assert.match(s,/override fun onSingleTapUp\(e: MotionEvent\) \{\s*showTerminalKeyboard\(\)/);
 assert.match(s,/listOf\(listOf\("Esc","Tab","Ctrl","Alt","Home","↑","End"\),listOf\("Ins","Del","PgUp","←","↓","→","PgDn","Keyboard"\)\)/);
});

test('Cortex header holds the Dashboard, the selector and Settings',()=>{
 // Tutorials and the Hub are in the Dashboard, so the header is Main Chat's header.
 assert.doesNotMatch(s,/WorkspaceHeaderIcon\("(?:search|grid)"/);
 assert.match(s,/WorkspaceHeaderIcon\("settings","Settings"/);
 assert.match(s,/WorkspaceHeaderIcon\("menu","Dashboard"/);
 const navigation=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt","utf8");
 assert.match(navigation,/WorkspaceHeaderIcon\(icon:String,label:String/);
 assert.match(navigation,/\.size\(40\.dp\)/);
 assert.doesNotMatch(s,/CortexAction\(item,icon/);
});

test('Explore keeps Cortex cards in owner order; Dashboard uses documentation index',()=>{
 const dashboard=require("./lib/ui-source.cjs").cortexPart("CortexDashboard");
 const cards=[...dashboard.matchAll(/DashboardModule\("[a-z-]+","([^"]+)","([^"]+)","[^"]+",route="([^"]+)",artwork=R\.drawable\.(\w+)\)/g)].map(m=>m.slice(1));
 assert.deepEqual(cards.map(c=>c[0]),["Ubuntu","OpenCode","GitHub","Projects","SSH","Keyboard","Doctor","Backup","Packages","Storage"]);
 for(const [label,,route,artwork] of cards){
  assert.match(s,new RegExp('"'+route.replace("Settings:","")+'"(,"[^"]+")* -> '),label+" opens a page");
  assert.ok(fs.existsSync("android-native/app/src/main/res/drawable/"+artwork+".xml"),artwork);
 }
 const order=['"cortex-dashboard-search"','TutorialResults(','CortexTutorials.index.forEach','items(group.links'].map(x=>dashboard.indexOf(x));
 assert.ok(order.every((at,i)=>at>0&&(i===0||at>order[i-1])),order.join());
 assert.match(dashboard,/DashboardFrame\(active=true,onClose=onClose\)/);
 assert.match(dashboard,/TutorialIndexHeading\(group.heading.text\(english\)\)/);
 assert.match(dashboard,/onTutorials\(link.subject.text\(english\)\)/);
 const doc=require("./lib/ui-source.cjs").cortexPart("CortexTutorialLibrary");
 const row=doc.slice(doc.indexOf("fun TutorialIndexRow"),doc.indexOf("private fun CortexTutorialPage"));
 assert.match(row,/padding\(start=16.dp,end=4.dp\)/);
 assert.doesNotMatch(row,/AksaraGlassSurface|AksaraIcon|chevron|AksaraButton/);
 assert.doesNotMatch(dashboard,/ExploreMenu\(/); assert.match(fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/core/WorkspaceDirectory.kt","utf8"),/if\(cortex\)cortexDestinations/);
 assert.deepEqual(cards.filter(c=>["Ubuntu","OpenCode"].includes(c[0])).map(c=>c.slice(1,3)),[["Native ELF Loader","Settings:Ubuntu"],["Coding Agent","Settings:OpenCode"]]);
 const settings=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt","utf8");
 for(const title of ["Ubuntu","OpenCode","Storage","Diagnostic"])assert.ok(!settings.includes('AksaraSettingsRow("'+title+'"'),title+" remains outside Global Settings");
 // Extra keys are one setting with two ways in.
 assert.match(settings,/AksaraSettingsRow\("Keyboard","keyboard",\{expanded="Keyboard"\}/);
 assert.match(settings,/"Keyboard" -> GlobalCortexKeyboardSettings\(\)/);
 assert.match(s,/"Keyboard" -> CortexKeyboardSettings\(extraKeys\)/);
 assert.match(s,/CortexKeyboardSettings\(extraKeys\)\{/);
 // Whatever a card opened returns to the Dashboard.
 assert.match(s,/dialogOrigin==DASHBOARD && isCortexHubPage\(dialog\)/);
 assert.match(settings,/AksaraSettingsRow\("System Monitor","system-monitor"/);
 assert.doesNotMatch(s,/fun CortexDialogState\.SettingsMenu\(/);
});

test('Tutorial Library replaces the command catalogue with searchable step-by-step guides',()=>{
 assert.match(s,/internal fun CortexTutorialLibrary\(/);
 const tutorials=require("./lib/ui-source.cjs").cortexPart("CortexTutorials");
 // CortexTutorialsTest compares every label, place and command in them with the app.
 assert.ok([...tutorials.matchAll(/CortexTutorial\("([a-z-]+)",/g)].length>=25);
 for(const gone of ["java/my/aksara/nativeapp/core/linux/CortexAdvancedTutorials.kt","assets/cortex-advanced-tutorials.tsv"])
  assert.ok(!fs.existsSync("android-native/app/src/cortex/"+gone),gone);
 const library=s.slice(s.indexOf('internal fun CortexTutorialLibrary('),s.indexOf('private data class CortexMetrics('));
 assert.match(library,/onOpen\(tutorial\.place\)/);
 assert.match(library,/tutorial\.trouble\.text\(english\)/);
 assert.doesNotMatch(s,/CortexCommandLibrary|cortexCommandLibrary|CortexCommandEntry/);
 assert.doesNotMatch(library,/← Library|tutorial\.level,color=uiTextColor\(muted\)/);
});
test('Main Chat message and code copies enter the shared clipboard history before replacing Android clipboard',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const chat=fs.readFileSync(root+'feature/chat/AksaraScreen.kt','utf8');
 const markdown=fs.readFileSync(root+'core/design/FluidityMarkdown.kt','utf8');
 // The chunk path must materialize the exact live/captured Message, not copy its
 // metadata-only display record or a list of Markdown rendering blocks.
 assert.match(chat,/val full=if\(message\.incomplete\)growingReply\(message\.id\)\?:chunks\?\.lastOrNull\(\)\?:message else message/);
 assert.match(chat,/CortexClipboardHistory\.copy\(\s*context,"Aksara",if\(full\.role=="assistant"\)UnifiedContextEngine\.visibleAssistantText\(full\.text,streaming=full\.incomplete\) else full\.text,persist=false/);
 assert.match(markdown,/CortexClipboardHistory\.copy\(context,"Aksara code",part\.text,persist=false\)/);
 assert.doesNotMatch(chat,/setPrimaryClip\(/);
 assert.doesNotMatch(markdown,/clipboard\.setText\(/);
});
test('Smart Clipboard shares the same UI, pastes without sending and can clear',()=>{
 const shared=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/SmartClipboardContent.kt','utf8');
 const history=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/CortexClipboardHistory.kt','utf8');
 assert.ok(s.includes('SmartClipboardContent(clipboardItems,selectedSlot.label'));
 assert.ok(s.includes('setInput(item);closeDialog()'));
 assert.ok(shared.includes('Tap to paste · not sent'));
 assert.ok(shared.includes('Confirm Clear'));
 assert.ok(history.includes('remove("clipboard_history")'));
 assert.ok(history.includes('setPrimaryClip(ClipData.newPlainText("", ""))'));
 assert.doesNotMatch(s,/clipboardPreview/);
});

test('Cortex Ubuntu and OpenCode composer variants share Main Chat sizing',()=>{
 assert.equal((s.match(/heightIn\(min=48\.dp,max=164\.dp\)/g)||[]).length,1);
 const command=s.slice(s.indexOf('internal fun CortexCommandBar('),s.indexOf('internal fun CortexModalAction('));
 assert.match(command,/if\(adaptive\)[\s\S]*heightIn\(min=48\.dp,max=164\.dp\)/);
 assert.match(command,/return[\s\S]*height\(48\.dp\)/);
});
test('Cortex header drops the selector; remaining chrome keeps its geometry',()=>{
       assert.match(s,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\)\.height\(48\.dp\),radius=24\.dp/);
 const thinking=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt","utf8");
 assert.doesNotMatch(thinking,/AksaraIcon\(\s*thinkingModeIcon\(/);
 assert.match(thinking,/AksaraSettingsLine\(thinkingModeLabel\(id\),null,thinkingModeDescription\(id\),/);
 assert.match(thinking,/\{AksaraChoiceMark\(active==index\)\}/);
 const provider=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt","utf8");
 assert.doesNotMatch(provider,/opencode/i);
});
test('Nothing sits above the empty composer; the reading rows live in the Dashboard',()=>{
 const main=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 assert.doesNotMatch(main,/thinking-suggestion-row|Siapa sebenarnya kau\?/);
 const dashboard=["DashboardPanel.kt","DashboardModules.kt"].map(f=>fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/dashboard/"+f,"utf8")).join("\n");
 for(const route of ["quote-library","library-shortcut"])assert.ok(dashboard.includes(`"${route}"`),route);
});
test('Cortex top bar matches Main Chat geometry and the session header stays minimal',()=>{
 const main=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 const mainTop=main.split('testTagCompat("topbar")')[1].split('WorkspaceIslandSlot(false,state,onStop)')[0];
 const cortexTop=s.split('WorkspaceHeaderIcon("menu","Dashboard"')[1].split('WorkspaceIslandSlot(true)')[0];
 const header=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt","utf8");
 assert.match(s,/WorkspaceHeaderRow \{/);
 assert.match(main,/WorkspaceHeaderRow\(Modifier\.testTagCompat\("topbar"\)\)/);
 assert.match(header,/WorkspaceHeaderHeight=72\.dp/);
 assert.match(header,/WorkspaceBisikSize=64\.dp/);
 assert.match(header,/modifier\.fillMaxWidth\(\)\.height\(WorkspaceHeaderHeight\)/);
 assert.match(header,/Bisik\(state,aksaraMotionAllowed\(\),Modifier\.align\(Alignment\.Center\)\)/);
 assert.match(header,/modifier\.size\(40\.dp\)/);
 assert.match(main,/else WorkspaceHeaderHeight/);
 assert.doesNotMatch(header,/islandOccupiesSpace=[^\n]*showBisik/);
 assert.doesNotMatch(s,/Spacer\(Modifier\.height\(5\.dp\)\)\s*WorkspaceHeaderRow/);
 assert.match(cortexTop,/Spacer\(Modifier\.weight\(1f\)\)/);
 assert.doesNotMatch(cortexTop,/Spacer\(Modifier\.width\(40\.dp\)\)/);
 assert.match(mainTop,/Spacer\(Modifier\.weight\(1f\)\)/);
 assert.doesNotMatch(s,/CortexCompactMetrics/);
 assert.doesNotMatch(s,/Row\(Modifier\.fillMaxWidth\(\)\.padding\(horizontal=3\.dp,vertical=3\.dp\),verticalAlignment=Alignment\.CenterVertically,horizontalArrangement=Arrangement\.spacedBy\(6\.dp\)\) \{\s*Cortex/);
 assert.match(s,/if\(\(project==null && !mainSelected && vm\.raw\(selectedSlot\)\) \|\| hasProjectTerminal\)/);
});
test('New Cortex UI uses Humanistic icon identities and customizable text tokens without gold accents',()=>{
 const dashboard=require("./lib/ui-source.cjs").cortexPart("CortexDashboard");
 assert.match(dashboard,/DashboardModule\("[^"]+","Ubuntu","Native ELF Loader","[^"]+",route="Settings:Ubuntu",artwork=R\.drawable\.\w+\)/);
 assert.match(s,/AksaraText\(step\.command,[^\n]*color=AksaraUnifiedGlass\.primary\)/);
 const history=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/CortexClipboardHistory.kt','utf8');
 assert.match(history,/manager\.setPrimaryClip\(clip\)/);
 assert.match(history,/ClipData\.newPlainText\(label,text\)/);
 assert.match(history,/putString\("clipboard_history",JSONArray\(items\)\.toString\(\)\)/);
 assert.match(history,/if\(persist&&eligible\(text\)\)/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme\.current,imeAware=title in setOf\("SSH","Backup"\),refinedWallpaperOptics=title in setOf\("Tutorial Library","Smart Clipboard"\),open=open\)/);
 const shared=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt","utf8");
 assert.match(shared,/iconColor:Color=AksaraColors\.foregroundInk/);
 assert.doesNotMatch(shared,/AksaraColors\.gold|AksaraUnifiedGlass\.accent/);
 assert.match(shared,/AksaraIcon\(icon,Modifier\.size\(21\.dp\),iconColor,navigationInk=navigationInk\)/);
 assert.match(shared,/navigationInk:Boolean=false/);
});

test('Tutorial Library uses searchable scrollable cards and copyable code steps',()=>{
 const library=s.slice(s.indexOf('internal fun CortexTutorialLibrary('),s.indexOf('private data class CortexMetrics('));
 const search=s.slice(s.indexOf('internal fun CortexSearchField('),s.indexOf('private fun CortexThermalLabel('));
 assert.match(search,/AksaraGlobalSearchField\(/);
 assert.match(library,/CortexSearchField\(query/);
 assert.match(library,/LazyColumn/);
 assert.match(library,/items\(tutorial\.steps\.size\)/);
 assert.match(library,/Copy command/);
 const sharedHistory=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/CortexClipboardHistory.kt','utf8');
  assert.match(sharedHistory,/clipboard_history/);
 assert.match(sharedHistory,/clip\.itemCount/);
  assert.match(s,/CortexClipboardHistory\.read\(getApplication<Application>\(\)\)/);
 assert.doesNotMatch(s,/CortexCommandEntry|cortexCommandLibrary/);
});
test('Cortex command dock has no separator before the placeholder',()=>{
 const dock=s.slice(s.indexOf('internal fun CortexCommandBar('),s.indexOf('internal fun CortexModalAction('));
 assert.doesNotMatch(dock,/Modifier\.width\(1\.dp\)\.height\(21\.dp\)/);
});


test('One Terminal workspace replaces the three tabs while preserving Ubuntu terminal identity',()=>{
 assert.match(s,/MAIN\("Main Session","terminal"/);
 assert.doesNotMatch(s,/contentDescription="Execution Environment: "\+label/);
 assert.doesNotMatch(s,/SessionChip|selectableGroup\(\)/);
});
test('Hub rows use local Humanistic artwork, neutral material and Customize text colour',()=>{
 const registry=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt","utf8");
 assert.match(registry,/"ubuntu" to R\.drawable\.humanistic_ubuntu/);
 assert.match(registry,/"opencode" to R\.drawable\.humanistic_opencode/);
 // Clean Workspace (owner-approved 2026-12-21): no panel around the terminal; agent bubbles keep their glass.
 assert.doesNotMatch(s,/role=LiquidGlassRole\.Bubble,border=Color\.Transparent,bubbleTint=AksaraUnifiedGlass\.assistantBubble/);
 assert.doesNotMatch(s,/SessionChip|Role\.Tab/);
});
test('Clean Workspace terminal: real SemiBold face at 12sp (post-build #754), global font ink, wallpaper-only shadow, ANSI backgrounds preserved',()=>{
 const dir="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
 const style=fs.readFileSync(dir+"CortexTerminalStyle.kt","utf8");
 const font=fs.readFileSync("android-native/app/src/main/res/font/jetbrains_mono_semibold.ttf");
 // The bundled face is the real JetBrains Mono NL SemiBold (OS/2 usWeightClass 600), not a synthetic weight.
 const tables=font.readUInt16BE(4); let os2=-1;
 for(let i=0;i<tables;i++){const r=12+i*16; if(font.toString("latin1",r,r+4)==="OS/2")os2=font.readUInt32BE(r+8)}
 assert.ok(os2>0); assert.equal(font.readUInt16BE(os2+4),600);
 assert.ok(font.includes(Buffer.from("JetBrains Mono NL SemiBold","latin1"))||font.includes(Buffer.from("JetBrains Mono NL SemiBold","utf16le").swap16()));
 assert.match(style,/const val TEXT_SP = 12f/);
 assert.match(style,/R\.font\.jetbrains_mono_semibold/);
 assert.doesNotMatch(style,/setFakeBoldText|Typeface\.BOLD|Typeface\.create/);
 assert.match(style,/setBackgroundColor\(android\.graphics\.Color\.TRANSPARENT\)/);
 assert.match(style,/if \(theme == "light" \|\| theme == "dark"\) paint\.clearShadowLayer\(\)/);
 assert.ok(style.indexOf("view.setTypeface(")<style.indexOf("applyShadow(view, theme)"),"shadow after the renderer is rebuilt");
 assert.match(s,/uiTextColor\(AksaraThemeState.foreground\).toArgb\(\)/);
 assert.match(s,/update=\{ CortexTerminalStyle\.applyShadow\(it,terminalTheme\); vm\.attach\(it,terminalAppearance\) \}/);
 const palette=fs.readFileSync(dir+"CortexTerminalPalette.kt","utf8");
 assert.match(s,/TerminalColors.COLOR_SCHEME.mDefaultColors/);
 assert.match(s,/terminalPalette.apply\(defaults,live,appearance\)/);
 assert.match(palette,/if\(!ownership.explicit\[index\] && colors\[index\]==previous\)\{[\s\S]*?colors\[index\]=new/);
 assert.match(palette,/update\(TextStyle.COLOR_INDEX_FOREGROUND,appearance.foreground\)/);
 assert.match(palette,/update\(TextStyle.COLOR_INDEX_CURSOR,appearance.foreground\)/);
 assert.match(palette,/update\(TextStyle.COLOR_INDEX_BACKGROUND,defaultBackground\(appearance.foreground\)\)/);
 assert.match(palette,/if\(sessions.getValue\(current\).explicit\[index\]\)current\[index\] else 0/);
 assert.doesNotMatch(s,/jetbrains_mono_regular\)\)\s+isFocusable/);
});


test('Cortex ordinary section headings, storage actions and progress use global typography and resolved Font Color',()=>{
 const base="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
 const read=name=>fs.readFileSync(base+name,"utf8");
 const github=read("CortexGitHubPanel.kt"), packages=read("CortexPackagesPanel.kt"), storage=read("CortexStorage.kt"), controls=read("CortexControls.kt");
 assert.match(github,/AksaraText\(uiLabel\("Connection Status"/);
 assert.match(github,/AksaraText\(if\(busy\)"Verifying…" else "Verify Connection",[\s\S]*?color=cortexActionInk\(!busy\)/);
 assert.match(packages,/AksaraText\(uiLabel\("Developer Environment"/);
 assert.match(packages,/LinearProgressIndicator[^\n]*color=uiTextColor\(AksaraUnifiedGlass.primary\)/);
 for(const name of ["GitHubPanel","PackagesPanel","Storage"]){assert.doesNotMatch(read("Cortex"+name+".kt"),/uiAccent\(/);}
 for(const label of ['"Home"','"Import"','"Export"','"Download"','"Folder"'])assert.match(storage,new RegExp("AksaraText[^\\n]*"+label));
 assert.match(storage,/cortexActionInk\(!loading&&selected!=null\)/);
 assert.match(controls,/fun cortexActionInk\(enabled:Boolean=true\):Color =[\s\S]*?uiTextColor[\s\S]*?if\(enabled\)it else it.copy\(alpha=.45f\)/);
 const ssh=read("CortexSshManager.kt");assert.doesNotMatch(ssh,/LinearProgressIndicator[^\n]*Color.White/);
});

test('Artifact terminal uses same native palette and typography as Cortex, including mounted updates',()=>{
 const base="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
 const artifact=fs.readFileSync(base+"CortexArtifacts.kt","utf8");
 // The artifact terminal lives in core.linux, not core.design: all three
 // design tokens referenced by its native palette must be imported.
 for(const name of ["LocalAksaraSurfaceColor","AksaraThemeState","AksaraSemanticColour"]){
  assert.ok(artifact.includes("import my.aksara.nativeapp.core.design."+name+"\n"),name);
 }
 const terminal=artifact.slice(artifact.indexOf("private fun CortexArtifactTerminal"));
 assert.match(terminal,/CortexTerminalStyle.apply\(this,theme\)/);
 assert.match(terminal,/vm.attachArtifactTerminal\(this,active,appearance\)/);
 assert.match(terminal,/update=\{CortexTerminalStyle.applyShadow\(it,theme\);vm.attachArtifactTerminal\(it,active,appearance\)/);
 assert.match(terminal,/onDispose\{vm.detachArtifactTerminal\(active\);active.finishIfRunning\(\)/);
 assert.doesNotMatch(terminal,/setBackgroundColor\(android.graphics.Color.BLACK\)|Typeface.MONOSPACE/);
 const vm=fs.readFileSync(base+"CortexPreviewViewModel.kt","utf8");
 assert.match(vm,/val live=\(sessions.values\+artifactTerminals\)/);
 assert.match(vm,/terminalPalette.viewBackground\(defaults,current\)/);
});
