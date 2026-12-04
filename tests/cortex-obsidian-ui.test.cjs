const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const s=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
const n=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraRuntimeService.kt','utf8');
test('Cortex fixed slots use real session count',()=>{
 assert.match(s,/MAX_CORTEX_SESSIONS = 3/);
 assert.match(s,/val next = TerminalSession\(/);
 assert.match(s,/sessions\[CortexSlot.MAIN\] = next/);
 assert.match(s,/closing\.forEach \{ it\.finishIfRunning\(\) \}/);
 assert.match(s,/updateTerminalCount\(activeCount\)/);
 assert.match(n,/\$terminalCount sesi aktif/);
});
test('Cortex retains native terminal and glass modal, samples real metrics',()=>{
 assert.match(s,/TerminalView\(ctx,null\)/);
 assert.match(s,/COMPLEX_UNIT_SP, 10f/);
 assert.match(s,/private fun CortexModal\(/);
 assert.doesNotMatch(s,/AlertDialog\(/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent\)/);
 assert.match(s,/getElapsedCpuTime\(\)/);
 assert.match(s,/getMemoryInfo\(it\)/);
 assert.match(s,/android\.os\.StatFs/);
 assert.match(s,/vm\.exportDocument\(exportPath,it\)/);
});

test('Cortex dialogs have one dismiss affordance and fixed slots cannot be closed',()=>{
 assert.doesNotMatch(s,/CortexModalAction\("Close","close",onClose\)/);
 assert.doesNotMatch(s,/fun (newTab|closeTab)\(/);
 assert.match(s,/private fun CortexEngineSelector\(/);
 assert.match(s,/aksaraMotionClick\(selected=selected,onClick=onSelect\)/);
 const motion=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt','utf8');
 assert.match(motion,/pressLayer\.selectable\([\s\S]*?role=Role.Tab/);
 assert.match(s,/key\(slot\)/);
});
test('Cortex runtime metrics are compact, accurate and open full telemetry',()=>{
 assert.match(s,/CortexCompactMetrics\(runtimeMetrics\)/);
 assert.match(s,/App CPU excludes Linux child processes/);
 assert.match(s,/System Monitor/);
 assert.match(s,/getElapsedCpuTime\(\)/);
 assert.match(s,/getMemoryInfo\(it\)/);
 assert.match(s,/android\.os\.StatFs/);
 assert.doesNotMatch(s,/CortexRuntimeStrip/);
 assert.doesNotMatch(s,/listOf\("GitHub" to "repo-branch"/);
});

test('Fixed agent slots launch native sessions only on request',()=>{
 assert.match(s,/MAIN\("Main Session","terminal"/);
 assert.match(s,/OPENCODE\("OpenCode","code"/);
 assert.match(s,/HERMES\("Hermes Agent","brain"/);
 assert.match(s,/CortexSlot.entries.forEach/);
 assert.match(s,/slot!=CortexSlot.MAIN && agentUsable\(slot\) && nativeAgents.isOnline\(slot\) -> "Online"/);
 assert.match(s,/slot!=CortexSlot.MAIN -> installedAgents\[slot\]\?\.let\{if\(it=="Verified"\) "Installed" else it\} \?: "Checking"/);
 assert.match(s,/CortexAgentRuntime.health\(app,agentId\(it\)\)/);
 assert.match(s,/if\(selectedSlot!=CortexSlot.MAIN && session\?\.isRunning!=true\) return/);
 assert.match(s,/fun command\(value: String\) \{ vm.selectSlot\(CortexSlot.MAIN\)/);
 assert.match(s,/CortexAgentSlotPreview\(selectedSlot/);
 assert.match(s,/CortexNativeAgentPanel\(selectedSlot/);
 const slotPicker=s.slice(s.indexOf('Row(Modifier.fillMaxWidth().selectableGroup()'),s.indexOf('AksaraGlassSurface(Modifier.weight(1f)'));
 assert.doesNotMatch(slotPicker,/horizontalScroll\(/);
 assert.equal((s.match(/val next\s*=\s*TerminalSession\(/g)||[]).length,2);
});

test('Cortex command dock is integrated and preserves explicit interrupt',()=>{
 assert.match(s,/private fun CortexCommandBar\(/);
 assert.match(s,/R.drawable.aksara_cortex_paste/);
 assert.match(s,/AksaraSendGlyph\(enabled \|\| canInterrupt\)/);
 const shared=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ReactiveControls.kt","utf8");
 assert.match(shared,/AksaraIcon\("send",modifier.size\(21.dp\)/);
 assert.match(s,/onInterrupt=\{vm.interrupt\(\)\}/);
 assert.match(s,/onLongClick=if\(canInterrupt\) onInterrupt else null/);
 assert.match(s,/onSend=\{if\(enabled\) onEnter\(\)\}/);
 assert.doesNotMatch(s,/Text\("\$\{vm.activeCount\} sesi · QA"/);
 assert.doesNotMatch(s,/Text\("Ctrl\+C"/);
 assert.doesNotMatch(s,/CortexAction\("Paste"/);
 assert.doesNotMatch(s,/CortexAction\("Enter"/);
 assert.match(s,/AksaraWorkspaceSwitch\(true/);
 assert.match(s,/CortexSlot.MAIN/);
 assert.doesNotMatch(s,/Text\("Ubuntu 26\.04 · ARM64 · Rootless"/);
});

test('Enter icon has no separate circle, border or background',()=>{
 const dock=s.slice(s.indexOf('private fun CortexCommandBar('),s.indexOf('private fun CortexAction('));
 const enter=dock.slice(dock.lastIndexOf('Box(Modifier.size(44.dp)'));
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
 const packages=s.slice(s.indexOf('private fun CortexPackagesPanel('),s.indexOf('private fun CortexGitHubPanel('));
 assert.match(s,/CortexPackageGroup\("Git & Essential"/);
 assert.match(packages,/Text\(group\.name/);
 assert.match(packages,/packageCountLabel\(count,group\.packages\.size\)/);
 assert.doesNotMatch(packages,/group\.packages\.joinToString/);
});
test('Cortex extra keys emit virtual keyboard events and expose a direct IME control',()=>{
 assert.match(s,/fun showTerminalKeyboard\(\)/);
 assert.match(s,/manager\.showSoftInput\(view,0\)/);
 assert.match(s,/if\(label=="Keyboard"\)\{showTerminalKeyboard\(\);return\}/);
 assert.match(s,/KeyCharacterMap\.VIRTUAL_KEYBOARD/);
 assert.match(s,/KeyEvent\.FLAG_SOFT_KEYBOARD,InputDevice\.SOURCE_KEYBOARD/);
 assert.match(s,/override fun onSingleTapUp\(e: MotionEvent\) \{\s*showTerminalKeyboard\(\)/);
 assert.match(s,/listOf\(listOf\("Esc","Tab","Ctrl","Alt","Home","↑","End"\),listOf\("Ins","Del","PgUp","←","↓","→","PgDn","Keyboard"\)\)/);
});

test('Cortex header exposes Search, Hub and Settings as balanced glass icons',()=>{
 assert.match(s,/WorkspaceHeaderIcon\("search","Command Library"/);
 assert.match(s,/WorkspaceHeaderIcon\("grid","Cortex Hub"/);
 assert.match(s,/WorkspaceHeaderIcon\("settings","Settings"/);
 assert.match(s,/WorkspaceHeaderIcon\("menu","Dashboard"/);
 const navigation=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt","utf8");
 assert.match(navigation,/WorkspaceHeaderIcon\(icon:String,label:String/);
 assert.match(navigation,/\.size\(40\.dp\)/);
 assert.doesNotMatch(s,/CortexAction\(item,icon/);
});

test('Cortex Hub owns GitHub, Packages, Doctor and Storage',()=>{
 assert.match(s,/"Cortex Hub" -> AksaraSettingsCluster/);
 for(const label of ["GitHub","Packages","Doctor","Storage"]) assert.match(s,new RegExp('AksaraSettingsRow\\("' + label + '"'));
 const settings=s.slice(s.indexOf('"Settings" -> {'),s.indexOf('"Account" -> LocalAccountSettings()'));
 assert.doesNotMatch(settings,/AksaraSettingsRow\("Storage","cortex-folder"/);
 assert.doesNotMatch(settings,/AksaraSettingsRow\("Diagnostic","activity"/);
 assert.match(s,/AksaraSettingsRow\("System Monitor","gauge"/);
});

test('Command Library is searchable, scrollable and copies each exact command',()=>{
 assert.match(s,/private fun CortexCommandLibrary\(/);
 assert.match(s,/private val cortexCommandLibrary = listOf/);
 assert.match(s,/CortexSearchField\(query/);
 const library=s.slice(s.indexOf('private fun CortexCommandLibrary('),s.indexOf('private fun CortexCompactMetrics('));
 assert.match(library,/expandedCategories/);
 assert.match(library,/visibleCategories/);
 assert.match(library,/items\(entries\)/);
 assert.match(library,/category-\$category/);
 assert.doesNotMatch(library,/horizontalScroll\(rememberScrollState\(\)\)/);
 assert.match(s,/LazyColumn\(Modifier\.weight\(1f\)\.fillMaxWidth\(\)/);
 assert.match(s,/setPrimaryClip\(ClipData\.newPlainText\(entry\.title,entry\.command\)\)/);
 for(const command of ["aksara-doctor --network","git status --short --branch","gh auth status","gh pr list --limit 10","aksara-agents run opencode","aksara-agents run hermes","dpkg-query -W"]) {
   assert.ok(s.includes(command),"missing command: " + command);
 }
 assert.match(s,/dialogOrigin=="Cortex Hub"/);
});

test('Cortex top bar matches Main Chat geometry and metrics stay at the far right',()=>{
 const main=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt","utf8");
 const mainTop=main.split('testTagCompat("topbar")')[1].split('WorkspaceLiveActivity(false)')[0];
 const cortexTop=s.split('WorkspaceHeaderIcon("menu","Dashboard"')[1].split('WorkspaceLiveActivity(true)')[0];
 assert.match(s,/Spacer\(Modifier\.height\(5\.dp\)\)/);
 assert.match(cortexTop,/WorkspaceHeaderIcon\("search","Command Library"/);
 assert.match(cortexTop,/AksaraWorkspaceSwitch\(true,Modifier\.weight\(1f\)\)/);
 assert.doesNotMatch(cortexTop,/Spacer\(Modifier\.width\(40\.dp\)\)/);
 assert.match(mainTop,/AksaraWorkspaceSwitch\(false,Modifier\.weight\(1f\)\)/);
 const sessionHeader=s.slice(s.indexOf('Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp)'),s.indexOf('HorizontalDivider(color=glassEdge.copy(alpha=.45f)'));
 assert.ok(sessionHeader.indexOf('modifier=Modifier.weight(1f)') < sessionHeader.indexOf('CortexCompactMetrics(runtimeMetrics)'));
 assert.match(sessionHeader,/CortexCompactMetrics\(runtimeMetrics\)/);
});
test('New Cortex UI uses white customizable icon and text tokens without gold accents',()=>{
 assert.match(s,/AksaraSettingsRow\("GitHub","repo-branch"[\s\S]*iconColor=AksaraUnifiedGlass\.primary/);
 assert.match(s,/Text\(entry\.command,color=uiTextColor\(pale\)/);
 assert.match(s,/AksaraIcon\(if\(copied==entry\.title\)"check" else "copy",Modifier\.size\(18\.dp\),[\s\S]*?Color\.White\)/);
 assert.match(s,/AksaraGlassModal\(onClose=onClose,preferredHeight=preferred,border=Color\.Transparent\)/);
 const shared=fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt","utf8");
 assert.match(shared,/iconColor:Color=AksaraColors\.gold/);
 assert.match(shared,/AksaraIcon\(icon,Modifier\.size\(20\.dp\),iconColor\)/);
});

test('Cortex Command Library matches Main Chat search and removes explanatory clutter',()=>{
 const library=s.slice(s.indexOf('private fun CortexCommandLibrary('),s.indexOf('private fun CortexCompactMetrics('));
 const search=s.slice(s.indexOf('private fun CortexSearchField('),s.indexOf('private fun CortexThermalLabel('));
 assert.match(search,/AksaraGlobalSearchField\(/);
 assert.match(library,/val categories=listOf\("Aksara","Ubuntu","Git","Hermes","OpenCode"\)/);
 assert.match(library,/expandedCategories/);
 assert.match(library,/if\(expanded\) items\(entries\)/);
 assert.doesNotMatch(library,/selectedCategory|horizontalScroll\(rememberScrollState\(\)\)/);
 assert.doesNotMatch(search,/Text\("Search"/);
 assert.match(s,/AksaraSettingsRow\("Packages","package"/);
 assert.doesNotMatch(library,/Text\(entry\.description/);
 assert.doesNotMatch(library,/Copy untuk salin ke terminal/);
 assert.match(library,/Modifier\.size\(40\.dp\)/);
 assert.match(library,/AksaraIcon\(if\(copied==entry\.title\)"check" else "copy",Modifier\.size\(18\.dp\)/);
 assert.match(s,/clipboard_history/);
 assert.match(s,/clip\.itemCount/);
 const entries=s.slice(s.indexOf('private val cortexCommandLibrary = listOf'),s.indexOf('@Composable\\nprivate fun CortexCommandLibrary'));
 assert.equal(entries.split("CortexCommandEntry(").length-1,200,"expected 200 searchable Cortex commands");
});
test('Cortex command dock has no separator before the placeholder',()=>{
 const dock=s.slice(s.indexOf('private fun CortexCommandBar('),s.indexOf('private fun CortexAction('));
 assert.doesNotMatch(dock,/Modifier\.width\(1\.dp\)\.height\(21\.dp\)/);
});
test('Linux Liquid Glass follows Main Chat without outline borders',()=>{
 const linux=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/AksaraLinuxScreen.kt','utf8');
 assert.match(linux,/LocalGlassOutlineAccent provides null/);
 assert.doesNotMatch(linux,/\.border\(/);
});


test('Engine selector replaces the three tabs while preserving Ubuntu terminal identity',()=>{
 assert.match(s,/MAIN\("Main Session","terminal"/);
 assert.match(s,/val navigationLabel:String get\(\)=if\(this==MAIN\)"Ubuntu" else label/);
 assert.match(s,/CortexEngineSelector\(selectedSlot,onSelect=vm::selectSlot\)/);
 assert.match(s,/Text\(\s*selectedSlot\.navigationLabel/);
 assert.doesNotMatch(s,/SessionChip|selectableGroup\(\)/);
});
test('Floating engine dropdown uses official logos, neutral active material and Customize text color',()=>{
 const selector=s.slice(s.indexOf('private fun CortexEngineSelector('),s.indexOf('private fun CortexAgentSlotPreview('));
 assert.match(selector,/DropdownMenu\(\s*expanded=expanded/);
 assert.match(selector,/role=LiquidGlassRole\.Floating/);
 assert.match(selector,/AksaraUnifiedGlass\.primary\.copy\(alpha=\.15f\)/);
 assert.match(selector,/uiTextColor\(pale\)/);
 assert.match(s,/R\.drawable\.ubuntu_circle_of_friends/);
 assert.match(s,/R\.drawable\.opencode_official_mark/);
 assert.match(s,/R\.drawable\.nous_research_mark/);
 assert.doesNotMatch(selector,/Text\([^\n]*(status|purpose|description)|uiAccent\(\)|gold|check|chevron|arrow|✓/i);
 assert.doesNotMatch(selector,/SessionChip|Role\.Tab/);
});
