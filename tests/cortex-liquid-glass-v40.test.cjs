const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const s=fs.readFileSync(root+'CortexPreviewScreen.kt','utf8');
const r=fs.readFileSync(root+'CortexPreviewRuntime.kt','utf8');
const p=fs.readFileSync(root+'CortexPanelProbe.kt','utf8');
test('shared modal and fixed runtime layout',()=>{
 assert.match(s,/AksaraGlassModal\(onClose=onClose/);
 assert.doesNotMatch(s,/modalTint|Remove unused Go|Remove Unused Go/);
 const about=s.slice(s.indexOf('"About Cortex" -> {'),s.indexOf('"Smart Clipboard" -> {'));
 assert.ok(about.length>0,"About Cortex dialog block exists");
 assert.match(about,/painterResource\(R\.drawable\.humanistic_ubuntu\)/);
 assert.doesNotMatch(about,/CortexOrbit|animate|infiniteTransition|Animatable/);
 assert.match(s,/FluidityTypography.heading/);
 assert.match(s,/keyboard\?\.hide\(\)/);
 assert.match(s,/MAX_CORTEX_SESSIONS = 3/);
 assert.match(s,/aksaraAnimationsEnabled\(\)/);
});
test('setup consent and actual extraction phases',()=>{
 assert.match(s,/uiLabel\("Your Engineering Workspace","Ruang Kerja Kejuruteraan Anda"\)/);
 assert.match(s,/Ubuntu 26\.04 ARM64[^"\n]*Native ELF Loader without root access or PRoot\./);
 assert.match(s,/Ubuntu 26\.04 ARM64[^"\n]*Native ELF Loader tanpa akses root atau PRoot\./);
 assert.match(r,/workstationManifest\(context\).getLong\("payloadBytes"\)/);
 assert.match(r,/requiredStorage\(payload, isBasic\(context\)\)/);
 assert.match(r,/Download size: \$size/);
 assert.match(r,/Recommended free storage: \$space/);
 assert.match(s,/text.trim\(\).equals\("setuju", true\)/);
 assert.match(r,/stage\(1\)[\s\S]*installBootstrapFromAssets[\s\S]*stage\(2\)[\s\S]*initializeFileSystem[\s\S]*stage\(3\)[\s\S]*verifyShell/);
});
test('storage filtering and panel probes do not expose credentials',()=>{
 assert.match(r,/privateStorageName/);
 assert.match(r,/!privateStorageName\(it\)/);
 assert.match(r,/privateStorageName\(name\)/);
 assert.match(p,/gh auth token >\/dev\/null 2>&1/);
 assert.match(p,/gh api user --jq \.login/);
 assert.match(p,/dpkg-query/);
 assert.match(p,/finally \{[\s\S]*destroyForcibly\(\)/);
});
test('diagnostics and runtime are grounded in measured values',()=>{
 assert.match(s,/CortexPanelProbe.doctor\(context,network\)/);
 assert.doesNotMatch(s,/Device Test Required/);
 assert.match(s,/val grouped=checks.groupBy/);
 assert.match(s,/val presenceOnly=entries\.all\{it\.startsWith\("\[FOUND\]"\)\}/);
 assert.match(s,/android\.os\.Debug\.getMemoryInfo\(it\)/);
 assert.match(s,/Limited \/ observed/);
 assert.match(s,/CortexPanelProbe.quickDoctor\(context\)/);
 assert.doesNotMatch(s,/CortexStatusLine\("Linux Child CPU"/);
 assert.match(s,/CortexStatusLine\("Active Sessions",active\.toString\(\),gold\)/);
 assert.match(s,/NativeResourceGovernor.allowExtraWork\(context\)/);
 assert.match(s,/CortexPanelProbe.packages\(context\)/);
 assert.match(s,/CortexPanelProbe.github\(context,false\)/);
});

test('probe source remains bounded and grouped inventory is searchable; full inventory button retired',()=>{
 assert.ok(p.length<20000);
 assert.match(s,/CortexPanelProbe.packages\(context\)/);
 assert.match(s,/private fun CortexSearchField\(value:String,onChange:\(String\)->Unit\)/);
 assert.match(s,/AksaraGlobalSearchField\(/);
 assert.doesNotMatch(s,/Text\("Search"/);
 assert.doesNotMatch(s,/Text\("Full Inventory"/);
 assert.match(s,/Lifecycle.Event.ON_RESUME/);
 assert.match(s,/dismissTerminalKeyboard\(\)/);
});
