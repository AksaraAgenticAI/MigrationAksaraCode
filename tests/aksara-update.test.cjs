const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const read = (file) => fs.readFileSync(path.join(root, file), 'utf8');
const app = 'android-native/app/src/main/java/my/aksara/nativeapp/';
const identity = JSON.parse(read('contracts/aksara-release.json'));
const workflow = read('.github/workflows/aksara-cortex-preview.yml');

test('the release identity has one source', () => {
  assert.equal(identity.product, 'Aksara');
  assert.equal(identity.applicationId, 'io.renaissance');
  assert.match(identity.certificateSha256, /^[a-f0-9]{64}$/);
  // The current name appears in the contract alone, so changing it there changes it everywhere.
  const files = execFileSync('git', ['grep', '-lwI', identity.releaseName, '--', 'android-native', 'scripts', '.github', 'contracts', 'gateway'],
    { cwd: root, encoding: 'utf8' }).trim().split('\n');
  assert.deepEqual(files, ['contracts/aksara-release.json']);
  const gradle = read('android-native/app/build.gradle.kts');
  assert.match(gradle, /contracts\/aksara-release\.json/);
  assert.match(gradle, /productionApplicationId = releaseIdentity\.getValue\("applicationId"\)/);
  // The project's internal name is never compiled into the application.
  assert.doesNotMatch(gradle, /developmentProject/);
  assert.match(read('android-native/ci/sign_release_apk.py'), /contracts\/aksara-release\.json/);
  // About does not repeat the name: the Update page beside it shows it.
  assert.doesNotMatch(read(app + 'feature/chat/AksaraAboutContent.kt'), /ReleaseIdentity/);
  assert.match(read(app + 'feature/update/UpdatePage.kt'), /Hero\(ReleaseIdentity\.name,currentRelease\(\)/);
});

test('one Global Settings Update page, between Privacy and About', () => {
  const settings = read(app + 'feature/chat/AksaraSettings.kt');
  const cortex = read('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexDialogs.kt');
  assert.doesNotMatch(cortex,/AksaraSettingsRow\("Update"/);
  for (const source of [settings]) {
    assert.match(source, /AksaraSettingsRow\(uiLabel\("Privacy","Privasi"\)[^\n]*\n\s*AksaraSettingsRow\("Update","download",\{[^\n]*\n\s*AksaraSettingsRow\(uiLabel\("About","Tentang"\),"info"[^\n]*\n\s*AksaraSettingsRow\(uiLabel\("Report a Problem","Laporkan Masalah"\)/);
    assert.equal(source.split('AksaraSettingsRow("Update"').length, 2);
    assert.match(source, /my\.aksara\.nativeapp\.feature\.update\.UpdatePage\(onClose=/);
    // No badge or trailing label.
    assert.doesNotMatch(source, /AksaraSettingsRow\("Update"[^\n]*value=/);
  }
});

test('the page keeps the feature names in English and the build number as its only technical detail', () => {
  const page = read(app + 'feature/update/UpdatePage.kt');
  assert.match(page, /AksaraDialogHeader\("Update",onClose\)/);
  assert.match(page, /UpdateAction\("Download & Install",/);
  // The headings are shown in the order they are made: What's New, then Fix.
  assert.match(page, /for\(\(heading,lines\) in releaseNoteSections\(release\.notes\)\)\{\s*AksaraText\(heading,/);
  const sections = read(app + 'feature/update/UpdateRelease.kt').split('fun releaseNoteSections')[1];
  assert.match(sections, /add\("What's New" to news\)[\s\S]*add\("Fix" to fixes/);
  assert.doesNotMatch(page, /sha256|versionCode|versionName|\.commit\b|certificateSha/i);
  // The build number is the one exception: releases share a name. It is read back from the workflow's formula.
  assert.match(page, /withBuild\(uiLabel\("Current release",[^\n]*ReleaseIdentity\.build\)/);
  assert.match(page, /withBuild\(uiLabel\("Available release",[^\n]*release\.build\)/);
  assert.match(workflow, /code=\$\(\(10000 \+ GITHUB_RUN_NUMBER \* 100 \+ GITHUB_RUN_ATTEMPT\)\)/);
  assert.match(read(app + 'feature/update/UpdateRelease.kt'), /\(versionCode-10_000\)\/100/);
  // Emulator pictures use fixtures that exist only in the test sources.
  assert.doesNotMatch(page, /fixture/i);
  const order = ['Current release', 'Available release', 'releaseNoteSections('].map((text) => page.indexOf(text));
  assert.ok(order[0] > 0 && order[1] < order[2]);
});

test('updates start by hand, install in the page, and leave a needed confirmation to Android', () => {
  const folder = path.join(root, app, 'feature/update');
  const source = fs.readdirSync(folder).map((file) => fs.readFileSync(path.join(folder, file), 'utf8')).join('\n');
  // Approved hardening: every attempt uses ordinary Android confirmation.
  assert.match(source, /setRequireUserAction\(PackageInstaller\.SessionParams\.USER_ACTION_REQUIRED\)/);
  assert.doesNotMatch(source, /USER_ACTION_NOT_REQUIRED|QUIETLY_REFUSED/);
  assert.match(source, /STATUS_PENDING_USER_ACTION/);
  assert.match(source, /state\.awaitingUser\)UpdateAction\(uiLabel\("Open Android's confirmation"/);
  assert.doesNotMatch(source, /WorkManager|AlarmManager|JobScheduler|Runtime\.getRuntime|ProcessBuilder|ACTION_DELETE|ACTION_UNINSTALL|\.uninstall\(|com\.google\.android/);
  const manifest = read('android-native/app/src/main/AndroidManifest.xml');
  assert.match(manifest, /REQUEST_INSTALL_PACKAGES/);
  assert.doesNotMatch(manifest, /UPDATE_PACKAGES_WITHOUT_USER_ACTION/);
  assert.match(manifest, /\.feature\.update\.UpdateReceiver" android:exported="false"/);
  assert.match(manifest, /\.feature\.update\.UpdateDownloadService" android:exported="false" android:foregroundServiceType="dataSync"/);
  // Only the page and the notification's Cancel act on the updater; opening the app does nothing.
  const callers = execFileSync('git', ['grep', '-lE', 'UpdateCenter\\.(check|downloadAndInstall)', '--', 'android-native/app/src/main', 'android-native/app/src/cortex'],
    { cwd: root, encoding: 'utf8' }).trim().split('\n');
  assert.deepEqual(callers, [app + 'feature/update/UpdatePage.kt']);
});

test('a release is a prerelease unless the owner chooses Stable', () => {
  assert.match(workflow, /channel:\n[^\n]*\n\s+type: choice\n\s+default: Prerelease\n/);
  assert.match(workflow, /channel=\(--prerelease --latest=false\)\n\s+if \[\[ "\$RELEASE_CHANNEL" == Stable \]\]; then channel=\(--prerelease=false --latest\); fi/);
  assert.match(workflow, /--draft=false "\$\{channel\[@\]\}"/);
  assert.match(workflow, /--draft --prerelease --latest=false/);
  // Owner text reaches a shell only as an environment variable.
  for (const line of workflow.split('\n').filter((l) => l.includes('inputs.release_notes'))) assert.match(line, /^\s+RELEASE_NOTES: \$\{\{ inputs\.release_notes \}\}$/);
  const publish = workflow.slice(workflow.indexOf('for file in "${apks[@]}"'));
  assert.ok(publish.split('\n')[0].includes(identity.metadataAsset));
  assert.ok(workflow.includes(`apks=(${identity.apkAsset})`));
  assert.ok(workflow.indexOf('release_metadata.py create') < workflow.indexOf('gh release create'));
});
