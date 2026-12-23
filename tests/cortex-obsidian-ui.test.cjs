const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const s=require("./lib/ui-source.cjs").cortexWorkspace();
const n=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraRuntimeService.kt','utf8');
test('Cortex fixed slots use real session count',()=>{
 assert.match(s,/MAX_CORTEX_SESSIONS = 3/);
 assert.match(s,/val next = TerminalSession\(/);
 assert.match(s,/sessions\[CortexSlot.MAIN\] = next/);
 assert.match(s,/closing\.forEach \{ it\.finishIfRunning\(\) \}/);
 assert.match(s,/updateTerminalCount\(activeCount\)/);
 assert.match(n,/val count = terminalCount/);
 assert.match(n,/Cortex Engine · \$count active /);
 assert.match(n,/backgroundUiLabel\(this,/);
});
test('Cortex retains native terminal and glass modal, samples real metrics',()=>{
 assert.match(s,/TerminalView\(ctx,null\)/);
 assert.match(s,/CortexTerminalStyle\.apply\(this,terminalTheme\)/);
 assert.match(s,/internal fun CortexModal\(/);
 assert.doesNotMatch(s,/AlertDialog\(/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme\.current,imeAware=title=="SSH",refinedWallpaperOptics=title in setOf\("Settings","Tutorial Library","Smart Clipboard","About Cortex"\),sound=true\)/);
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
 assert.match(s,/HERMES\("Hermes Agent","hermes-agent"/);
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
 assert.match(s,/AksaraWorkspaceSwitch\(true,/);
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

test('Agent bootstrap checks dependencies and streams pinned Hermes UV',()=>{
 const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-agents','utf8');
 assert.match(script,/curl:curl/);
 assert.match(script,/sudo apt-get install --no-remove -y/);
 assert.match(script,/ensure_agent_prerequisites "\$agent"[\s\S]*?"install_\$agent"/);
 assert.match(script,/cortex_receipt "\$state\/installed-\$agent" verified/);
 assert.match(script,/4bb69cf95ed13f23713bb7bc09f241896ea0c75b7c557e615a20604b82f9c403/);
 assert.match(script,/tar -xOzf "\$archive" "\$member" > "\$tmp\/\$name"/);
 assert.match(script,/prepare_pinned_uv\s+official_stage venv 1200/);
 assert.match(script,/timeout 45 "\$entry\/uv" --version/);
});

test('Cortex agents use a consistent root path and OpenCode disables mouse capture',()=>{
 const runtime=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt','utf8');
 const bridge=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexAgentRuntime.kt','utf8');
 const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-agents','utf8');
 assert.match(runtime,/Files.isSameFile\(root.toPath\(\), alias.toPath\(\)\)/);
 assert.match(runtime,/fun agentEnv\(/);
 assert.match(s,/prepared.third,CortexPreviewRuntime.agentEnv\(app,slot==CortexSlot.HERMES\)/);
 assert.match(bridge,/CortexPreviewRuntime.agentEnv\(context,hermesAppIdentity\)/);
 assert.match(script,/OPENCODE_CLI_CONFIG_CONTENT='\{"mouse":false\}'/);
 assert.match(script,/subprocess.run\(\[real, "--version"\]/);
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

test('The Cortex Dashboard holds the Hub cards in the owner order, then the tutorials',()=>{
 const dashboard=require("./lib/ui-source.cjs").cortexPart("CortexDashboard");
 const cards=[...dashboard.matchAll(/DashboardModule\("[a-z-]+","([^"]+)","([^"]+)","[^"]+",route="([^"]+)",artwork=R\.drawable\.(\w+)\)/g)].map(m=>m.slice(1));
 assert.deepEqual(cards.map(c=>c[0]),["SSH","GitHub","Packages","Doctor","Keyboard","Storage"]);
 for(const [label,,route,artwork] of cards){
  assert.ok(s.includes('"'+route.replace("Settings:","")+'" -> '),label+" opens a page");
  assert.ok(fs.existsSync("android-native/app/src/main/res/drawable/"+artwork+".xml"),artwork);
 }
 const order=['DashboardHeading("Explore Cortex")','itemsIndexed(cortexHubModules','item("shortcuts"','DashboardSection("Tutorial")','items(subjects','"cortex-dashboard-search"'].map(x=>dashboard.indexOf(x));
 assert.ok(order.every((at,i)=>at>0&&(i===0||at>order[i-1])),order.join());
 assert.match(dashboard,/DashboardFrame\(active=true,onClose=onClose\)/);
 assert.deepEqual([...dashboard.matchAll(/Triple\("([^"]+)",R\.drawable\.\w+,"([^"]+)"\)/g)].map(m=>m.slice(1)),[["Ubuntu","Settings:Ubuntu"],["OpenCode","Settings:OpenCode"]]);
 for(const title of ["Ubuntu","OpenCode"])assert.match(s,new RegExp('AksaraSettingsRow\\("'+title+'"'),title+" stays in Settings");
 // Extra keys are one setting with two ways in.
 assert.match(s,/AksaraSettingsRow\("Keyboard","keyboard",\{dialog="Settings:Keyboard"\}/);
 // Whatever a card opened returns to the Dashboard.
 assert.match(s,/dialogOrigin==DASHBOARD && isCortexHubPage\(dialog\)/);
 const settings=s.slice(s.indexOf('"Settings" -> {'),s.indexOf('"Account" -> LocalAccountSettings()'));
 assert.doesNotMatch(settings,/AksaraSettingsRow\("Storage",/);
 assert.doesNotMatch(settings,/AksaraSettingsRow\("Diagnostic","activity"/);
 assert.match(s,/AksaraSettingsRow\("System Monitor","system-monitor"/);
});

test('Tutorial Library replaces the command catalogue with searchable step-by-step guides',()=>{
 assert.match(s,/internal fun CortexTutorialLibrary\(/);
 assert.match(s,/private val cortexTutorials=listOf/);
 assert.match(s,/CortexTutorial\("Git & GitHub","Connect GitHub","Beginner → Advanced"/);
 const library=s.slice(s.indexOf('internal fun CortexTutorialLibrary('),s.indexOf('private data class CortexMetrics('));
 assert.match(library,/CortexSearchField\(query/);
 assert.match(library,/LazyColumn/);
 assert.match(library,/items\(tutorial\.steps\)/);
 assert.match(library,/Copy command/);
 assert.match(s,/CortexTutorialStep\("8 · Advanced: inspect remote"/);
 assert.doesNotMatch(s,/CortexCommandLibrary|cortexCommandLibrary|CortexCommandEntry/);
 assert.doesNotMatch(library,/← Library|tutorial\.level,color=uiTextColor\(muted\)/);
});
test('Main Chat message and code copies enter the shared clipboard history before replacing Android clipboard',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const chat=fs.readFileSync(root+'feature/chat/AksaraScreen.kt','utf8');
 const markdown=fs.readFileSync(root+'core/design/FluidityMarkdown.kt','utf8');
 assert.match(chat,/CortexClipboardHistory\.copy\(\s*context,"Aksara",if\(message\.role=="assistant"\)UnifiedContextEngine\.visibleAssistantText\(message\.text,streaming=message\.incomplete\) else message\.text,persist=false/);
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

test('Cortex Ubuntu, OpenCode and Hermes composer variants share Main Chat sizing',()=>{
 assert.equal((s.match(/heightIn\(min=48\.dp,max=164\.dp\)/g)||[]).length,1);
 const command=s.slice(s.indexOf('internal fun CortexCommandBar('),s.indexOf('internal fun CortexModalAction('));
 assert.match(command,/if\(adaptive\)[\s\S]*heightIn\(min=48\.dp,max=164\.dp\)/);
 assert.match(command,/return[\s\S]*height\(48\.dp\)/);
});
test('Cortex header drops the selector; remaining chrome keeps its geometry',()=>{
       assert.match(s,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\)\.height\(48\.dp\),radius=24\.dp/);
 const thinking=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt","utf8");
 assert.doesNotMatch(thinking,/AksaraIcon\(\s*thinkingModeIcon\(/);
 assert.match(thinking,/AksaraText\(thinkingModeLabel\(id\),size=15f,line=19f,weight=650,color=AksaraUnifiedGlass\.primary\)/);
 assert.match(thinking,/AksaraText\(thinkingModeDescription\(id\),size=12f,line=16f,color=AksaraUnifiedGlass\.secondary\)/);
 assert.doesNotMatch(thinking,/humanistic_hermes_agent/);
 const provider=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderHealthContent.kt","utf8");
 assert.doesNotMatch(provider,/hermes/i);
});
test('First journey prompts stand alone without glass or shadow',()=>{
 const main=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 const prompts=main.slice(main.indexOf('if(state.messages.isEmpty()) BoxWithConstraints'),main.indexOf('if(state.messages.isNotEmpty() &&'));
 assert.match(prompts,/AksaraIcon\(artwork,Modifier\.size\(12\.dp\),AksaraUnifiedGlass\.primary\)/);
 for(const entry of ['Triple("Beyond the Code","Siapa sebenarnya kau?","person-outline")','Triple("Words of Wisdom","Words of Wisdom","aksara-book-mark")','Triple("Puisi Gaya Bebas","Puisi Gaya Bebas","novel")'])assert.ok(prompts.includes(entry),entry);
 assert.doesNotMatch(prompts,/AksaraIcon\("arrow-right"/);
 assert.doesNotMatch(prompts,/AksaraText\("↗"|AksaraColors\.gold/);
 assert.match(prompts,/AksaraText\(title,size=11\.5f\*fit,line=16\.1f\*fit,weight=500,color=AksaraColors\.text,maxLines=1,softWrap=false\)/);
 assert.doesNotMatch(prompts,/Modifier\.shadow|\.shadow\(/);
 assert.ok(prompts.includes('"Words of Wisdom"->open("quote-library")'));
 assert.ok(prompts.includes('"Puisi Gaya Bebas"->open("library-shortcut")'));
 assert.ok(prompts.includes('"Beyond the Code"->open("beyond-the-code")'));
 assert.doesNotMatch(prompts,/AksaraButton|AksaraGlassSurface|border=|blur=/);
});
test('Cortex top bar matches Main Chat geometry and the session header stays minimal',()=>{
 const main=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 const mainTop=main.split('testTagCompat("topbar")')[1].split('WorkspaceIslandSlot(false,state,onStop)')[0];
 const cortexTop=s.split('WorkspaceHeaderIcon("menu","Dashboard"')[1].split('WorkspaceIslandSlot(true)')[0];
 const header=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt","utf8");
 assert.match(s,/WorkspaceHeaderRow \{/);
 assert.match(main,/WorkspaceHeaderRow\(Modifier\.testTagCompat\("topbar"\)\)/);
 assert.match(header,/modifier\.fillMaxWidth\(\)\.padding\(top=5\.dp\)\.height\(58\.dp\)/);
 assert.doesNotMatch(s,/Spacer\(Modifier\.height\(5\.dp\)\)\s*WorkspaceHeaderRow/);
 assert.match(cortexTop,/AksaraWorkspaceSwitch\(true,Modifier\.weight\(1f\)\)/);
 assert.doesNotMatch(cortexTop,/Spacer\(Modifier\.width\(40\.dp\)\)/);
 assert.match(mainTop,/AksaraWorkspaceSwitch\(false,Modifier\.weight\(1f\)\)/);
 assert.doesNotMatch(s,/CortexCompactMetrics/);
 assert.doesNotMatch(s,/Row\(Modifier\.fillMaxWidth\(\)\.padding\(horizontal=3\.dp,vertical=3\.dp\),verticalAlignment=Alignment\.CenterVertically,horizontalArrangement=Arrangement\.spacedBy\(6\.dp\)\) \{\s*Cortex/);
 assert.match(s,/if\(\(project==null && !mainSelected && vm\.raw\(selectedSlot\)\) \|\| hasProjectTerminal\)/);
});
test('New Cortex UI uses Humanistic icon identities and customizable text tokens without gold accents',()=>{
 assert.match(s,/AksaraSettingsRow\("Ubuntu","ubuntu"[\s\S]*iconColor=AksaraUnifiedGlass\.primary/);
 assert.match(s,/Text\(step\.command,color=uiTextColor\(AksaraUnifiedGlass\.primary\)/);
 assert.match(s,/TextButton\(onClick=\{CortexClipboardHistory\.copy\(context,step\.title,step\.command,persist=true\)/);
 const history=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/CortexClipboardHistory.kt','utf8');
 assert.match(history,/manager\.setPrimaryClip\(clip\)/);
 assert.match(history,/ClipData\.newPlainText\(label,text\)/);
 assert.match(history,/putString\("clipboard_history",JSONArray\(items\)\.toString\(\)\)/);
 assert.match(history,/if\(persist&&eligible\(text\)\)/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme\.current,imeAware=title=="SSH",refinedWallpaperOptics=title in setOf\("Settings","Tutorial Library","Smart Clipboard","About Cortex"\),sound=true\)/);
 const shared=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt","utf8");
 assert.match(shared,/iconColor:Color=AksaraColors\.foregroundInk/);
 assert.doesNotMatch(shared,/AksaraColors\.gold|AksaraUnifiedGlass\.accent/);
 assert.match(shared,/AksaraIcon\(icon,Modifier\.size\(20\.dp\),iconColor,navigationInk=navigationInk\)/);
 assert.match(shared,/navigationInk:Boolean=false/);
});

test('Tutorial Library uses searchable scrollable cards and copyable code steps',()=>{
 const library=s.slice(s.indexOf('internal fun CortexTutorialLibrary('),s.indexOf('private data class CortexMetrics('));
 const search=s.slice(s.indexOf('internal fun CortexSearchField('),s.indexOf('private fun CortexThermalLabel('));
 assert.match(search,/AksaraGlobalSearchField\(/);
 assert.match(library,/CortexSearchField\(query/);
 assert.match(library,/LazyColumn/);
 assert.match(library,/items\(tutorial\.steps\)/);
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
 assert.match(registry,/"hermes-agent" to R\.drawable\.humanistic_hermes_agent/);
 // Clean Workspace (owner-approved 2026-12-21): no panel around the terminal; agent bubbles keep their glass.
 assert.doesNotMatch(s,/role=LiquidGlassRole\.Bubble,border=Color\.Transparent,bubbleTint=AksaraUnifiedGlass\.assistantBubble/);
 assert.doesNotMatch(s,/SessionChip|Role\.Tab/);
});
test('Clean Workspace terminal: real SemiBold face at 12sp (post-build #754), white ink, wallpaper-only shadow, ANSI backgrounds preserved',()=>{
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
 assert.match(s,/update=\{ CortexTerminalStyle\.applyShadow\(it,terminalTheme\); vm\.attach\(it\) \}/);
 // Default foreground is solid white outside Light; the default background stays a distinct value, so the renderer
 // still skips default cells (transparent) and draws only explicit ANSI backgrounds.
 assert.match(s,/colors\[256\]=if\(light\)0xFF211E1B\.toInt\(\) else 0xFFFFFFFF\.toInt\(\)/);
 assert.match(s,/colors\[257\]=if\(light\)0xFFF5F1EB\.toInt\(\) else 0xFF101010\.toInt\(\)/);
 assert.doesNotMatch(s,/jetbrains_mono_regular\)\)\s+isFocusable/);
});
