const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {spawnSync}=require('node:child_process');
const script=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor','utf8');
const start=script.indexOf('    execution_probe() {');
const end=script.indexOf('    export LC_ALL=C',start);
assert.ok(start>=0 && end>start);
const probe=script.slice(start,end);
function run(command){
  return spawnSync('bash',['-c','failed=0\n'+probe+'\n'+command+'\nexit "$failed"'],{encoding:'utf8',timeout:10000});
}
test('child probe verifies marker, not exit code alone',()=>{
  let r=run("execution_probe good bash -c 'printf CORTEX_CHILD_OK'");
  assert.equal(r.status,0); assert.match(r.stdout,/\[PASS\] good/);
  r=run("execution_probe false_success bash -c 'printf wrong'");
  assert.equal(r.status,1); assert.match(r.stdout,/\[FAIL 0\] false_success/);
});
test('child probe classifies denial without printing arbitrary output',()=>{
  const r=run("execution_probe denied bash -c 'echo permission denied private-details >&2; exit 126'");
  assert.equal(r.status,1); assert.match(r.stdout,/EACCES/); assert.doesNotMatch(r.stdout,/private-details/);
});
test('execution matrix includes absolute and physical Bash plus Node Python and agent boundary',()=>{
  for(const label of ['Bash guest path','Bash rootfs path','Bash nested child and pipeline','Python subprocess -> Bash','Node child_process -> Bash','Python subprocess -> Git','Python subprocess -> FFmpeg','Antigravity CLI launcher (version only)'])assert.ok(script.includes(label));
  assert.match(script,/launcher success is not tool success/);
});

test('Cortex keeps Go child execution in Ubuntu guest paths without widening rootfs permissions',()=>{
  const runtime=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt','utf8');
  assert.match(runtime,/BROWSER=\/usr\/local\/bin\/aksara-browser/);
  assert.match(runtime,/Files\.createSymbolicLink\(git\.toPath\(\), File\("\/usr\/bin\/git"\)\.toPath\(\)\)/);
  assert.match(runtime,/Os\.chmod\(temp\.absolutePath, 0x16D\)/);
  assert.ok(runtime.includes('private fun guestPath(context: Context, path: String)'));
  assert.ok(runtime.includes('"PATH=" + guestPath(context, originalPath)'));
  assert.ok(runtime.includes("Go's os/exec"));
  assert.doesNotMatch(runtime,/ensureChildExecTraversal|Os\.chmod\(root\.absolutePath/);
  assert.ok(!runtime.includes('Os.chmod(context.filesDir'));
});

test('Cortex Doctor exercises the actual gh Go-to-Git subprocess path in isolated config',()=>{
  const doctor=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor','utf8');
  const functional=fs.readFileSync('android-native/app/src/cortex/assets/cortex-foundation/aksara-doctor-functional','utf8');
  assert.match(doctor,/aksara-doctor-functional full gh/);
  assert.match(functional,/env GH_TOKEN="\$token" gh auth setup-git --hostname github\.com/);
  assert.match(functional,/token=aksara-local-exec-probe/);
  assert.match(functional,/GIT_CONFIG_GLOBAL=/);
  assert.match(functional,/git credential fill/);
});

test('Cortex exposes Git to gh and opens queued browser requests in the built-in WebView',()=>{
 const build=fs.readFileSync('android-native/scripts/build-cortex-workstation.sh','utf8');
 const runtime=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt','utf8');
 const screen=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
 const manifest=fs.readFileSync('android-native/app/src/cortex/AndroidManifest.xml','utf8');
 const browser=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexBrowserActivity.kt','utf8');
  const sharedBrowser=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/browser/AksaraBrowserActivity.kt','utf8');
 assert.match(build,/ln -sfn \/usr\/bin\/git "\$root\/usr\/local\/bin\/git"/);
 assert.match(build,/aksara-browser "\$root\/usr\/local\/bin\/aksara-browser"/);
 assert.match(runtime,/gh auth setup-git --hostname github\.com --force/);
 assert.match(screen,/PATH=\/usr\/local\/bin:\/usr\/bin:\/bin gh auth login/);
 assert.match(screen,/CortexBrowserActivity\.EXTRA_URL/);
 assert.match(manifest,/\.core\.linux\.CortexBrowserActivity/);
 assert.match(sharedBrowser,/WebView\(lightContext\)/);
  assert.match(sharedBrowser,/UI_MODE_NIGHT_NO/);
  assert.match(sharedBrowser,/isAlgorithmicDarkeningAllowed=false/);
 assert.match(sharedBrowser,/MIXED_CONTENT_NEVER_ALLOW/);
 assert.match(sharedBrowser,/handler\.cancel\(\)/);
 assert.match(sharedBrowser,/allowFileAccess = false/);
});

test('Aksara Browser uses shared Liquid Glass, legible address input and a floating navigation dock',()=>{
  const browser=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/browser/AksaraBrowserActivity.kt','utf8');
 assert.match(browser,/AksaraGlassSurface/);
 assert.match(browser,/AksaraText\(/);
 assert.match(browser,/AksaraIcon\(/);
 assert.match(browser,/hazeSource\(haze\)/);
 assert.match(browser,/BasicTextField\(/);
 assert.match(browser,/AksaraUnifiedGlass\.primary/);
 assert.match(browser,/SolidColor\(AksaraUnifiedGlass\.primary\)/);
 assert.match(browser,/BrowserDockAction\("Kembali"/);
 assert.match(browser,/safeDrawingPadding\(\)/);
 assert.match(browser,/imePadding\(\)/);
 assert.match(browser,/LinearProgressIndicator/);
 assert.doesNotMatch(browser,/AksaraColors\.gold|E6C58B/);
 assert.match(browser,/Halaman tak dapat dibuka/);
 assert.match(browser,/onReceivedHttpError/);
 assert.match(browser,/onRenderProcessGone/);
 assert.match(browser,/val webBackdrop=if\(AksaraThemeState\.isLight\)AksaraThemeState\.background\.toArgb\(\) else AndroidColor\.rgb\(8, 14, 22\)/);
 assert.match(browser,/setBackgroundColor\(webBackdrop\)/);
 assert.match(browser,/LaunchedEffect\(webView,webBackdrop\)\{webView\?\.setBackgroundColor\(webBackdrop\)\}/);
 assert.match(browser,/LAYER_TYPE_HARDWARE/);
 assert.match(browser,/override fun onResume\(\)/);
 assert.match(browser,/override fun onPause\(\)/);
 assert.doesNotMatch(browser,/OutlinedTextField|material3\.Button/);
});

test('Cortex GitHub CLI build avoids Android-seccomp-blocked Go executable lookup',()=>{
 const resolver=fs.readFileSync('android-native/tools/cortex-gh-safeexec/lookpath.go','utf8');
 const module=fs.readFileSync('android-native/tools/cortex-gh-safeexec/go.mod','utf8');
 const build=fs.readFileSync('android-native/scripts/build-cortex-workstation.sh','utf8');
 const workflow=fs.readFileSync('.github/workflows/aksara-cortex-preview.yml','utf8');
 assert.match(module,/module github\.com\/cli\/safeexec/);
 assert.match(resolver,/os\.Stat\(/);
 assert.match(resolver,/Mode\(\)\.Perm\(\).*0111/);
 assert.doesNotMatch(resolver,/exec\.LookPath\(/);
 assert.match(build,/go mod edit -replace="github\.com\/cli\/safeexec=/);
 assert.match(build,/GOOS=linux GOARCH=arm64 go build/);
 assert.match(build,/sudo install -m 755 "\$work\/gh" "\$root\/usr\/bin\/gh"/);
 assert.match(build,/gh auth setup-git --hostname github\.com --force/);
 assert.match(build,/credential\.https:\/\/github\.com\.helper/);
 assert.match(workflow,/actions\/setup-go@[a-f0-9]{40} # v5/);
 assert.match(workflow,/android-native\/tools\/cortex-gh-safeexec/);
});

test('Cortex stages the patched GitHub CLI into upgraded rootfs installs',()=>{
 const runtime=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt','utf8');
 const workflow=fs.readFileSync('.github/workflows/aksara-cortex-preview.yml','utf8');
 assert.match(runtime,/stageGhRepair\(context\)/);
 assert.match(runtime,/assets\.open\(repairGh\)/);
 assert.match(runtime,/ghSha256/);
 assert.match(workflow,/gh-linux-arm64/);
 assert.match(workflow,/m\['ghVersion'\]=='2\.46\.0'/);
});
