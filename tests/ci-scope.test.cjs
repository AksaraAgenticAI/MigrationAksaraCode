const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { execFileSync } = require('node:child_process');
const { scope } = require('../scripts/ci-scope.cjs');

const kotlin = 'android-native/app/src/main/java/my/aksara/nativeapp';
const emulator = [
  ['Main Chat', `${kotlin}/feature/chat/ChatViewModel.kt`],
  ['provider routing', `${kotlin}/core/network/PublicInferenceEngine.kt`],
  ['streaming', `${kotlin}/core/network/PublicInferenceWire.kt`],
  ['cancellation and Retry', `${kotlin}/feature/chat/ChatTurnFailure.kt`],
  ['offline', `${kotlin}/core/network/DeviceNetwork.kt`],
  ['Adaptive interface', `${kotlin}/feature/chat/AdaptiveMenuContent.kt`],
  ['provider registration', 'contracts/aksara-providers.json'],
  ['permissions', `${kotlin}/AksaraPermissions.kt`],
  ['Activity lifecycle', `${kotlin}/MainActivity.kt`],
  ['Dashboard and Hub', `${kotlin}/feature/chat/AksaraScreen.kt`],
  ['Camera', `${kotlin}/feature/chat/PhoneCamera.kt`],
  ['shared Compose', `${kotlin}/core/design/AksaraNativeGlassDialog.kt`],
  ['resources', 'android-native/app/src/main/res/values/colors.xml'],
  ['Cortex screens', 'android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt'],
  ['an engine module', 'android-native/engine/voice/src/main/java/my/aksara/engine/voice/LiveVoiceClient.kt'],
  ['build configuration', 'android-native/app/build.gradle.kts'],
  ['the journeys themselves', 'android-native/app/src/androidTest/java/my/aksara/nativeapp/ChatJourneyTest.kt'],
  ['the emulator script', 'forge/visual-ci.sh'],
  ['the shared build setup', '.github/actions/android-build-setup/action.yml'],
];
const compileOnly = [
  ['gateway', 'gateway/netlify/functions/aksara-adaptive-mesh.js'],
  ['JVM tests', 'android-native/app/src/test/java/my/aksara/nativeapp/feature/chat/LocalChatRouteTest.kt'],
  ['workstation scripts', 'android-native/app/src/cortex/assets/cortex-foundation/aksara_opencode_bridge.py'],
  ['release workflow', '.github/workflows/aksara-cortex-preview.yml'],
  ['an unclassified file', 'something-new.xyz'],
];
const upgrade = [
  `${kotlin}/core/storage/SessionStore.kt`, `${kotlin}/core/network/PersonalProviderVault.kt`, 'android-native/app/src/main/AndroidManifest.xml',
  'android-native/app/build.gradle.kts', 'android-native/ci/validate_upgrade.py', 'android-native/ci/sign_release_apk.py',
];

test('every runtime area starts the emulator suites', () => {
  for (const [area, path] of emulator) assert.deepEqual([area, scope([path]).build, scope([path]).emulator], [area, true, true]);
});
test('changes the emulator cannot show only build', () => {
  for (const [area, path] of compileOnly) assert.deepEqual([area, scope([path])], [area, { build: true, emulator: false, upgrade: false }]);
});
test('prose runs nothing, and never hides a code change beside it', () => {
  const prose = ['README.md', 'docs/RELEASE_SIGNING.md', 'forge/CONSTITUTION.md', 'gateway/README.md'];
  assert.deepEqual(scope(prose), { build: false, emulator: false, upgrade: false });
  assert.equal(scope([...prose, emulator[0][1]]).emulator, true);
  // Text shipped inside the application is not prose.
  assert.equal(scope(['android-native/app/src/main/assets/library/about.md']).build, true);
});
test('identity, signing and stored state start the upgrade check, a screen does not', () => {
  for (const path of upgrade) assert.deepEqual([path, scope([path]).upgrade], [path, true]);
  assert.equal(scope([`${kotlin}/feature/chat/AdaptiveMenuContent.kt`]).upgrade, false);
});
test('the representative paths are real, so a move cannot silently turn a filter off', () => {
  const tracked = new Set(execFileSync('git', ['ls-files'], { encoding: 'utf8', maxBuffer: 1 << 26 }).split('\n'));
  for (const path of [...emulator, ...compileOnly.slice(0, -1)].map(([, path]) => path).concat(upgrade)) assert.ok(tracked.has(path), path);
});
test('the workflow asks this script', () => {
  const workflow = fs.readFileSync('.github/workflows/android-source-check.yml', 'utf8');
  assert.match(workflow, /node scripts\/ci-scope\.cjs < "\$RUNNER_TEMP\/changes" \| tee -a "\$GITHUB_OUTPUT"/);
  const printed = execFileSync('node', ['scripts/ci-scope.cjs'], { input: 'README.md\nandroid-native/app/build.gradle.kts\n', encoding: 'utf8' });
  assert.equal(printed, 'build=true\nemulator=true\nupgrade=true\n');
});

test('isolated Netlify preview builds reuse verified Android debug job without changing production',()=>{
  const workflow=fs.readFileSync('.github/workflows/android-source-check.yml','utf8');
  const debug=workflow.slice(workflow.indexOf('  android-debug:\n'),workflow.indexOf('  android-release:\n'));
  const preview=debug.slice(debug.indexOf('Assemble explicit Netlify Server preview debug APK'));
  assert.ok(preview.length<debug.length);
  assert.ok(debug.indexOf('name: aksara-debug-apks')<debug.indexOf('Assemble explicit Netlify Server preview debug APK'));
  assert.ok(debug.indexOf('Verify real E5 ONNX CPU inference')<debug.indexOf('Assemble explicit Netlify Server preview debug APK'));
  for(const term of ["github.event_name == 'pull_request'","github.repository == 'AksaraAgenticAI/MigrationAksaraCode'",
    "github.event.pull_request.head.repo.full_name == github.repository","github.head_ref == 'fix/netlify-streaming-recovery'"]){
    assert.equal(preview.split(term).length-1,2); // build AND upload guarded
  }
  for(const term of ['github.event.pull_request.number','https://deploy-preview-${PR_NUMBER}--aksara-native-gateway.netlify.app',
    '-PaksaraNetlifyPreviewGateway=$PREVIEW_ORIGIN','-PaksaraNetlifyPreviewServer=true',
    'dex code --class my.aksara.nativeapp.core.network.BackendRoutes','/api/aksara-native-stream-preview',
    'manifest application-id','io.renaissance.dev.preview','manifest debuggable','apksigner" verify --print-certs',
    'SOURCE_COMMIT_SHA','sha256sum','name: aksara-netlify-preview-apks'])assert.ok(preview.includes(term),term);
  const release=workflow.slice(workflow.indexOf('  android-release:\n'));
  assert.doesNotMatch(release,/-PaksaraNetlifyPreviewGateway|-PaksaraNetlifyPreviewServer/);
  const gradle=fs.readFileSync('android-native/app/build.gradle.kts','utf8');
  assert.match(gradle,/buildConfigField\("String", "API_ORIGIN", quotedBuildConfig\(dedicatedGatewayOrigin\)\)/);
  assert.match(gradle,/buildConfigField\("boolean", "NETLIFY_PREVIEW_SERVER", "false"\)/);
  const debugConfig=gradle.slice(gradle.indexOf('getByName("debug")'),gradle.indexOf('getByName("release")'));
  assert.match(debugConfig,/netlifyPreviewGateway\?\.let/);
  assert.match(debugConfig,/applicationIdSuffix = "\.dev\.preview"/);
  assert.match(debugConfig,/buildConfigField\("String", "API_ORIGIN", quotedBuildConfig\(it\)\)/);
});
test('production and preview Server transport use exact routes and bounded budgets',()=>{
  const routes=fs.readFileSync(kotlin+'/core/network/BackendRoutes.kt','utf8');
  const api=fs.readFileSync(kotlin+'/core/network/ChatApi.kt','utf8');
  const receipt=fs.readFileSync(kotlin+'/core/network/GatewayAttemptAudit.kt','utf8');
  assert.match(routes,/PRODUCTION = "https:\/\/aksara-native-gateway\.netlify\.app"/);
  assert.match(routes,/STREAM = "\/\.netlify\/functions\/aksara-native-stream"/);
  assert.match(routes,/if\(!debug\|\|origin!=configured\)return false/);
  assert.match(routes,/origin==PRODUCTION&&configured==PRODUCTION -> NETLIFY_SERVER_STREAM/);
  assert.match(routes,/server&&netlifyPreviewOrigin\(origin,configured,debug\) -> NETLIFY_PREVIEW_STREAM/);
  assert.match(api,/CALL_TIMEOUT_SECONDS = 170L/);
  assert.match(api,/SERVER_CALL_TIMEOUT_SECONDS = 1820L/);
  assert.match(api,/if\(BackendRoutes\.isServerStream\(BackendRoutes\.streamPath\(origin\)\)\)\s*call\.timeout\(\)\.timeout\(SERVER_CALL_TIMEOUT_SECONDS,TimeUnit\.SECONDS\)/);
  assert.match(api,/if \(streamPath==BackendRoutes\.STREAM && res.code in listOf\(404, 405, 501\)\)/);
  assert.match(api,/BackendRoutes\.streamRuntime\(streamPath\)/);
  assert.match(receipt,/frame\.optString\("runtime"\)!=expectedRuntime/);
  assert.match(api,/if\(BackendRoutes\.isServerStream\(BackendRoutes\.streamPath\(origin\)\)\)\s*\(SERVER_CALL_TIMEOUT_SECONDS\+20L\)\*1000L else COLLECTION_TIMEOUT_MS/);
  assert.match(receipt,/if\(expectedRuntime=="netlify-server"\|\|expectedRuntime=="netlify-server-preview"\)1_800_000\.0 else 60_000\.0/);
});
