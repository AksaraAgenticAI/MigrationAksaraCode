const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const read = (file) => fs.readFileSync(path.join(root, file), 'utf8');

test('Workstation cache is tied to all relevant source inputs and unique per run', () => {
  const workflow = read('.github/workflows/aksara-cortex-preview.yml');
  assert.match(workflow, /cortex-workstation-arm64-v2-\$\{\{ steps\.workstation-recipe\.outputs\.inputs \}\}/);
  assert.match(workflow, /\$\{\{ github\.run_id \}\}-\$\{\{ github\.run_attempt \}\}/);
  assert.match(workflow, /restore-keys:\s*\|\s*cortex-workstation-arm64-v2-\$\{\{ steps\.workstation-recipe\.outputs\.inputs \}\}/);
  const recipe = read('android-native/ci/workstation_cache_recipe.py');
  // Every repository file the workstation build can read must be a cache input.
  const listed = spawnSync('python3', ['-c', 'import json, workstation_cache_recipe as r; print(json.dumps(r.INPUTS))'],
    { cwd: path.join(root, 'android-native/ci'), encoding: 'utf8' });
  assert.equal(listed.status, 0, listed.stderr);
  const inputs = JSON.parse(listed.stdout);
  for (const input of inputs) assert.ok(fs.existsSync(path.join(root, input)), input);
  const covered = (file) => inputs.some((input) => file === input || file.startsWith(input.replace(/\/?$/, '/')));
  const build = workflow.slice(workflow.indexOf('Prepare ARM64 host tooling on cache miss'), workflow.indexOf('Save verified workstation immediately'));
  const queue = [...build.matchAll(/android-native\/(?:scripts|tools)\/[\w./-]+/g)].map((m) => m[0]);
  assert.ok(queue.length > 0);
  for (const file of queue) assert.ok(covered(file), `not a cache input: ${file}`);
  // Inside the build script paths start at android-native/, or at the application for the scripts it installs in the image.
  const script = read('android-native/scripts/build-cortex-workstation.sh');
  const used = [...script.matchAll(/(?<![\w./-])(?:app\/src\/cortex\/assets\/cortex-foundation|scripts|tools)\/[\w./-]+/g)].map((m) => 'android-native/' + m[0]);
  assert.ok(used.filter((file) => file.includes('/cortex-foundation/')).length >= 8);
  for (const file of used) assert.ok(covered(file), `not a cache input: ${file}`);
  for (const input of inputs.filter((file) => file.includes('/cortex-foundation/'))) assert.ok(used.includes(input), `not in the image: ${input}`);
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

test('there is one application: no alternative runtime, build mode or target SDK', () => {
  const gradle = read('android-native/app/build.gradle.kts');
  assert.match(gradle, /^\s+targetSdk = 35$/m);
  assert.doesNotMatch(gradle, /enableCortexPreview|enableLinuxPreview|enableLinuxModernProbe|CORTEX_PREVIEW|proot/);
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

test('every provider has its own icon inside the application', () => {
  const { providers } = JSON.parse(read('contracts/aksara-providers.json'));
  const icons = read('android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraVectorIcons.kt');
  assert.ok(providers.length > 1);
  for (const { id } of providers) {
    const key = id.replaceAll('_', '-');
    // ILMU is drawn from path data in the registry; the others are drawables.
    const drawable = icons.match(new RegExp(`"${key}" to R\\.drawable\\.(\\w+)`))?.[1];
    if (!drawable) { assert.match(icons, new RegExp(`"${key}" to listOf\\("M`), id); continue; }
    assert.match(read(`android-native/app/src/main/res/drawable/${drawable}.xml`), /<path /, id);
  }
});

test('third-party notice assets preserve Apache-2.0 text and exclude proprietary Google SDKs', () => {
  const license = read('android-native/app/src/main/assets/licenses/Apache-2.0.txt');
  const appNotices = read('android-native/app/src/main/assets/THIRD_PARTY_NOTICES.md');
  const repoNotices = read('THIRD_PARTY_NOTICES.md');
  const privacyUi = read('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraPrivacyDataControl.kt');
  assert.match(license, /Apache License\s+Version 2\.0/);
  assert.match(license, /4\. Redistribution/);
  assert.match(appNotices, /Apache License 2\.0/);
  assert.match(appNotices, /GNU Affero General Public License/);
  assert.match(read('LICENSES/AGPL-3.0.txt'), /GNU AFFERO GENERAL PUBLIC LICENSE\s+Version 3/);
  assert.doesNotMatch(read('android-native/app/build.gradle.kts'), /com\.google\.(?:mlkit|ar|android\.gms)/);
  assert.match(repoNotices, /terminal-emulator/);
  assert.match(repoNotices, /tesseract4android/);
  assert.doesNotMatch(repoNotices, /relicense.*MIT/i);
  assert.match(privacyUi, /OCR \(Tesseract\)/);
  assert.match(privacyUi, /Tiada permintaan rangkaian/);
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

test('no workflow or CI script throws away the result of a check', () => {
  const check = /(gradlew|unittest|node --test|npm (run )?test|validate_\w+\.py|verify_\w+\.py|check_\w+\.py|am instrument|sign_release_apk\.py)/;
  const files = fs.readdirSync(path.join(root, '.github/workflows')).map(name => '.github/workflows/' + name)
    .concat(fs.readdirSync(path.join(root, 'forge')).filter(name => name.endsWith('.sh')).map(name => 'forge/' + name))
    .concat(fs.readdirSync(path.join(root, 'android-native/ci')).filter(name => name.endsWith('.sh')).map(name => 'android-native/ci/' + name));
  for (const name of files) {
    for (const line of read(name).replace(/\\\n\s*/g, ' ').split('\n')) {
      if (check.test(line)) assert.doesNotMatch(line, /\|\| *(true|:)(\s|$)|; *(true|exit 0|echo\b)/, name + ': ' + line.trim());
    }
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

test('the native engines are built once and shared, and a release takes only what main built', () => {
  const source = read('.github/workflows/android-source-check.yml');
  const release = read('.github/workflows/aksara-cortex-preview.yml');
  const setup = read('.github/actions/android-build-setup/action.yml');
  const engines = read('android-native/ci/native_engines.py');
  for (const workflow of [source, release]) assert.match(workflow, /uses: \.\/\.github\/workflows\/native-engines\.yml/);
  assert.equal(source.match(/needs: \[scope, native-engines\]/g).length, 2);
  assert.match(release, /needs: \[workstation, native-engines\]/);
  assert.match(setup, /native_engines\.py fetch concat-arm64-v8a concat-x86_64/);
  assert.match(release, /native_engines\.py fetch sherpa/);
  assert.doesNotMatch(source + release, /build_sherpa_onnx_android|engine-cache/);
  assert.match(engines, /on_main = os\.environ\.get\("GITHUB_REF"\) == "refs\/heads\/main"/);
  // One cache that every pull request can read; none of their own to push it out.
  assert.match(setup, /cache-read-only: \$\{\{ inputs\.write-cache != 'true' \|\| github\.ref != 'refs\/heads\/main' \}\}/);
});

test('three emulators together run every interaction suite exactly once', () => {
  const script = read('forge/visual-ci.sh');
  const choice = script.slice(script.indexOf('  suites=(VisualHostLifecycleTest'), script.indexOf('  for suite in "${suites[@]}"; do\n    wait_transport'));
  const run = (part) => spawnSync('bash', ['-euo', 'pipefail', '-c', `part=${part}\n${choice}\nprintf '%s\\n' "\${suites[@]}"`], { encoding: 'utf8' }).stdout.trim().split('\n');
  const all = run('suites');
  assert.ok(all.length >= 12);
  assert.deepEqual(['suites-1', 'suites-2', 'suites-3'].flatMap(run).sort(), [...all].sort());
});

// Security regressions (A-02/A-06/removal) live in this scheduled suite
// until workflow writes are permitted to schedule a dedicated file.
test("A-02 provider credentials never enter the interactive Cortex shell",()=>{
 const vm=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewViewModel.kt");
 assert.doesNotMatch(vm,/credential\(\)\?\.applyTo\(shellEnv\)/);
 assert.match(vm,/never enter the interactive shell/);
 for(const name of ["OPENROUTER_API_KEY","OPENAI_API_KEY","ANTHROPIC_API_KEY","GOOGLE_GENERATIVE_AI_API_KEY","MISTRAL_API_KEY","AKSARA_NATIVE_PROVIDER_ENV"])
  assert.ok(vm.includes('"'+name+'"'),name);
 assert.match(vm,/forEach\(shellEnv::remove\)/);
 const profiles=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexProfiles.kt");
 assert.doesNotMatch(profiles,/Programs in that shell can access/);
});

test("A-06 synthetic probe and benchmark require a verified installation",()=>{
 const chat=read("gateway/netlify/functions/aksara-native-chat.js");
 assert.match(chat,/manualProbeAllowed\(Credentials\.env\(\)\)&&verified/);
 assert.match(chat,/purpose==="benchmark"&&who\.mode!=="off"&&!who\.installation/);
 const health=read("gateway/netlify/functions/lib/native-health.js");
 assert.match(health,/AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE==="true"/);
 assert.doesNotMatch(health,/AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE!=="false"/);
 assert.match(chat,/const forceProbe=false/);
 assert.match(chat,/throttle\(healthIdentity\.key,"health"\)/);
 assert.match(chat,/providerCatalog:verified\?providerCatalog:\[\]/);
 assert.match(health,/freshProbeRows\(now\)\.find\(row=>row\.id===target\)/);
});

test("removed Explore workspaces are not advertised by Brain or readers",()=>{
 const brain=read("contracts/aksara-brain.json");
 for(const id of ["explore-video","explore-office","explore-learning","explore-world"])
  assert.ok(!brain.includes('"id": "'+id+'"'),id);
 const readers=JSON.parse(read("gateway/netlify/functions/lib/explore-readers.json"));
 for(const id of ["video","office","learning","world"])assert.equal(readers[id],undefined,id);
 assert.equal(Object.keys(readers).length,23);
});

test("JitPack admits the existing required modules individually and stays restricted",()=>{
 const gradle=read("android-native/settings.gradle.kts");
 const jitpack=gradle.slice(gradle.indexOf('url = uri("https://jitpack.io")'),gradle.indexOf('rootProject.name'));
 const required=[["com.github.racra","smooth-corner-rect-android-compose"],["com.github.TeamNewPipe","NewPipeExtractor"],["com.github.TeamNewPipe","NoNonsense-FilePicker"],["com.github.TeamNewPipe","nanojson"],["com.github.livefront","bridge"],["com.github.lisawray.groupie","groupie"],["com.github.lisawray.groupie","groupie-viewbinding"],["cz.adaptech.tesseract4android","tesseract4android"],["com.termux.termux-app","terminal-view"],["com.termux.termux-app","terminal-emulator"]];
 for(const [group,module] of required)assert.ok(jitpack.includes('includeModule("'+group+'","'+module+'")'),group+":"+module);
 assert.doesNotMatch(jitpack,/includeGroup\(|includeGroupByRegex\(/);
 assert.equal((jitpack.match(/includeModule\(/g)||[]).length,required.length);
});
test("installation recovery joins an existing mint instead of losing the first request to its cooldown",()=>{
 const token=read("android-native/app/src/main/java/my/aksara/nativeapp/core/network/InstallationToken.kt");
 assert.match(token,/fun refreshAsync\(\) \{ beginMint\(\) \}/);
 const joins=token.indexOf("inFlight?.let { return@synchronized it }"),cooldown=token.indexOf("now-lastAttempt in 0 until RETRY_AFTER_MS");
 assert.ok(joins>0&&cooldown>joins);
 assert.match(token,/beginMint\(\)\?\.get\(milliseconds,TimeUnit\.MILLISECONDS\)/);
 assert.match(token,/val fresh = awaitToken\(REFUSED_WAIT_MS\)/);
 assert.match(token,/response.code == 401 && repeatable/);
});
