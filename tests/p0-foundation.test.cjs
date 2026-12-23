const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const read = (file) => fs.readFileSync(path.join(root, file), 'utf8');

test('Workstation cache is tied to all relevant source inputs and unique per run', () => {
  const workflow = read('.github/workflows/aksara-cortex-preview.yml');
  assert.match(workflow, /cortex-workstation-arm64-v2-\$\{\{ hashFiles\(/);
  assert.match(workflow, /\$\{\{ github\.run_id \}\}-\$\{\{ github\.run_attempt \}\}/);
  for (const input of [
    'android-native/scripts/**',
    'android-native/tools/cortex-gh-safeexec/**',
    'android-native/app/src/cortex/assets/cortex-foundation/**',
    'android-native/ci/workstation_cache_recipe.py',
  ]) {
    assert.ok(workflow.includes(input), `missing cache input: ${input}`);
  }
  assert.match(workflow, /restore-keys:\s*\|\s*cortex-workstation-arm64-v2-\$\{\{ hashFiles\(/);
  const recipe = read('android-native/ci/workstation_cache_recipe.py');
  assert.match(workflow, /steps\.workstation-recipe\.outputs\.recipe/);
  assert.match(workflow, /steps\.workstation-recipe\.outputs\.legacy_key/);
  assert.match(recipe, /git", "diff", "--quiet", BASE, "HEAD"/);
  assert.match(recipe, /same_inputs and recipe/);
  assert.match(recipe, /Prepare ARM64 host tooling on cache miss/);
  assert.match(recipe, /Save verified workstation immediately/);
});

test('a restored Workstation cache or matching artifact is verified before reuse', () => {
  const workflow = read('.github/workflows/aksara-cortex-preview.yml');
  const recovery = read('android-native/ci/workstation_cache_recovery.py');
  assert.match(workflow, /CACHE_MATCHED_KEY:\s*\$\{\{ steps\.workstation-cache\.outputs\.cache-matched-key \}\}/);
  assert.match(workflow, /CACHE_RESTORE_OUTCOME:\s*\$\{\{ steps\.workstation-cache\.outcome \}\}/);
  assert.match(workflow, /python3 android-native\/ci\/workstation_cache_recovery\.py/);
  assert.match(workflow, /if: steps\.workstation-verify\.outputs\.valid != 'true'/);
  assert.match(workflow, /python3 -m unittest discover -s android-native\/ci -p test_workstation_cache_recovery\.py/);
  assert.match(recovery, /if restore_ok and verify_payload\(folder\):/);
  assert.match(recovery, /if set\(expected\) != FILES:/);
  assert.match(recovery, /digest\(item\) != sha/);
  assert.match(recovery, /"final-archive-smoke\.txt", "offline-repair-smoke\.txt"/);
  assert.match(recovery, /"WORKSTATION_LOCAL_OK" not in/);
  assert.match(recovery, /\(folder \/ "dpkg-audit\.txt"\)\.stat\(\)\.st_size/);
  assert.match(recovery, /if not matching_source\(sha, current_recipe\):/);
  assert.match(recovery, /if verify_payload\(candidate, expected_source=sha\):/);
});

test('preview build modes remain mutually exclusive and isolated from normal SDK target', () => {
  const gradle = read('android-native/app/build.gradle.kts');
  assert.match(gradle, /require\(!enableCortexPreview \|\| !enableLinuxPreview\)/);
  assert.match(gradle, /require\(!enableLinuxModernProbe \|\| enableLinuxPreview\)/);
  assert.match(gradle, /enableLinuxPreview -> 28/);
  assert.match(gradle, /enableLinuxModernProbe -> 36/);
  assert.match(gradle, /else -> 35/);
});

test('every external GitHub Actions workflow dependency is pinned to a full commit SHA', () => {
  const workflows = path.join(root, '.github/workflows');
  for (const name of fs.readdirSync(workflows).filter((entry) => entry.endsWith('.yml') || entry.endsWith('.yaml'))) {
    const content = fs.readFileSync(path.join(workflows, name), 'utf8');
    for (const match of content.matchAll(/uses:\s*([^\s#]+)/g)) {
      const ref = match[1];
      if (ref.startsWith('./')) continue;
      assert.match(ref, /@[a-f0-9]{40}$/, `${name} contains an unpinned action: ${ref}`);
    }
  }
});

test('provider icons are deterministic local assets and never call a remote favicon service', () => {
  const script = read('tools/bundle_provider_favicons.py');
  assert.doesNotMatch(script, /urllib|urlopen|google\.com\/s2\/favicons|https?:\/\//i);
  assert.match(script, /PROVIDER-ICON-PROVENANCE\.json/);
  assert.match(script, /generated locally/);
});


test('third-party notice assets preserve Apache-2.0 and Google service-term boundaries', () => {
  const license = read('android-native/app/src/main/assets/licenses/Apache-2.0.txt');
  const appNotices = read('android-native/app/src/main/assets/THIRD_PARTY_NOTICES.md');
  const repoNotices = read('THIRD_PARTY_NOTICES.md');
  const privacyUi = read('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraPrivacyDataControl.kt');
  assert.match(license, /Apache License\s+Version 2\.0/);
  assert.match(license, /4\. Redistribution/);
  assert.match(appNotices, /Apache License 2\.0/);
  assert.match(appNotices, /developers\.google\.com\/ml-kit\/terms/);
  assert.match(repoNotices, /terminal-emulator/);
  assert.match(repoNotices, /play-services-mlkit-text-recognition/);
  assert.match(repoNotices, /Android Software Development Kit License Agreement/);
  assert.doesNotMatch(repoNotices, /relicense.*MIT/i);
  assert.match(privacyUi, /ML Kit OCR/);
  assert.match(privacyUi, /metrik prestasi\/penggunaan/);
  assert.match(privacyUi, /imej dan hasil OCR tidak dihantar ke Google/);
});

test('production releases stay unminified and no workflow opts in', () => {
  const gradle = read('android-native/app/build.gradle.kts');
  assert.match(gradle, /val minifyRelease = providers\.gradleProperty\("aksaraMinify"\)\.orNull == "true"/);
  assert.doesNotMatch(read('android-native/gradle.properties'), /aksaraMinify/);
  assert.match(gradle, /isMinifyEnabled = minifyRelease\s+isShrinkResources = minifyRelease/);
  for (const name of fs.readdirSync(path.join(root, '.github/workflows'))) {
    assert.doesNotMatch(read('.github/workflows/' + name), /aksaraMinify/, name);
  }
});

test('a check whose output is copied through a pipe still fails its step', () => {
  for (const name of fs.readdirSync(path.join(root, '.github/workflows'))) {
    // GitHub's default shell has no pipefail, so "check | tee file" reports the result of tee.
    for (const step of read('.github/workflows/' + name).split(/\n +- (?=name:|run:|uses:|id:)/)) {
      if (/\| tee /.test(step)) assert.match(step, /set -euo pipefail/, name + ': ' + step.split('\n')[0]);
    }
  }
});
