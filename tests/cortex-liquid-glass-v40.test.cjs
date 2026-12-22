const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/';
const s=require("./lib/ui-source.cjs").cortexWorkspace();
const r=fs.readFileSync(root+'CortexPreviewRuntime.kt','utf8');
const p=fs.readFileSync(root+'CortexPanelProbe.kt','utf8');
test('shared modal and fixed runtime layout',()=>{
 assert.match(s,/AksaraGlassModal\(onClose=onClose/);
 assert.doesNotMatch(s,/modalTint|Remove unused Go|Remove Unused Go/);
 const about=s.slice(s.indexOf('private fun CortexAbout()'),s.indexOf('internal fun CortexStorageBrowser('));
 assert.ok(about.length>0,"About Cortex dialog block exists");
 assert.match(about,/painterResource\(R\.drawable\.humanistic_ubuntu\)/);
 assert.doesNotMatch(about,/CortexOrbit|animate|infiniteTransition|Animatable/);
 assert.match(s,/FluidityTypography.heading/);
 assert.match(s,/keyboard\?\.hide\(\)/);
 assert.match(s,/MAX_CORTEX_SESSIONS = 3/);
 assert.match(s,/aksaraAnimationsEnabled\(\)/);
});
test('setup consent and actual extraction phases',()=>{
 assert.match(s,/Text\("Ubuntu 26\.04 ARM64 · Native ELF Loader"/);
 assert.match(r,/workstationManifest\(context\).getLong\("payloadBytes"\)/);
 assert.match(r,/requiredStorage\(payload, isBasic\(context\)\)/);
 assert.match(r,/Download size: \$size/);
 assert.match(r,/Recommended free storage: \$space/);
 assert.match(s,/text.trim\(\).equals\("setuju", true\)/);
 assert.match(r,/CortexInstallStage\.EXTRACT[\s\S]*installBootstrapFromAssets[\s\S]*override fun configure\(\) = BootstrapManager\.initializeFileSystem[\s\S]*verifyShell\(context, installing =/);
 const i=fs.readFileSync(root+'CortexInstall.kt','utf8');
 assert.match(i,/steps\.extract\(report\)[\s\S]*CortexInstallStage\.CONFIGURE[\s\S]*steps\.configure\(\)[\s\S]*CortexInstallStage\.VERIFY[\s\S]*steps\.verify\(access\)/);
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
 assert.match(s,/CortexPanelProbe\.health\(context\)/);
 assert.doesNotMatch(s,/Device Test Required/);
 // Categories come from the guest's @section headers, never from words in a probe label.
 assert.doesNotMatch(s,/val grouped=checks\.groupBy/);
 assert.match(s,/CortexDoctorHealth\.parse\(result\.lines,result\.exit/);
 assert.match(s,/android\.os\.Debug\.getMemoryInfo\(it\)/);
 assert.doesNotMatch(s,/Limited \/ observed/);
 assert.doesNotMatch(s,/CortexStatusLine\("Linux Child CPU"/);
 assert.match(s,/CortexStatusLine\("Active Sessions",active\.toString\(\),AksaraUnifiedGlass\.primary\)/);
 assert.match(s,/NativeResourceGovernor.allowExtraWork\(context\)/);
 assert.match(s,/CortexPanelProbe.packages\(context\)/);
 assert.match(s,/CortexPanelProbe.github\(context,false\)/);
});

test('probe source remains bounded and grouped inventory is searchable; full inventory button retired',()=>{
 assert.ok(p.length<20000);
 assert.match(s,/CortexPanelProbe.packages\(context\)/);
 assert.match(s,/internal fun CortexSearchField\(value:String,onChange:\(String\)->Unit\)/);
 assert.match(s,/AksaraGlobalSearchField\(/);
 assert.doesNotMatch(s,/Text\("Search"/);
 assert.doesNotMatch(s,/Text\("Full Inventory"/);
 assert.match(s,/Lifecycle.Event.ON_RESUME/);
 assert.match(s,/dismissTerminalKeyboard\(\)/);
});
