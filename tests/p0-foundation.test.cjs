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
    'android-native/tools/official-skills-sources.json',
    '.github/workflows/aksara-cortex-preview.yml',
  ]) {
    assert.ok(workflow.includes(input), `missing cache input: ${input}`);
  }
  assert.match(workflow, /restore-keys:\s*\|\s*cortex-workstation-arm64-v2-\$\{\{ hashFiles\(/);
});

test('a restored Workstation cache is verified before reuse', () => {
  const workflow = read('.github/workflows/aksara-cortex-preview.yml');
  assert.match(workflow, /CACHE_MATCHED_KEY:\s*\$\{\{ steps\.workstation-cache\.outputs\.cache-matched-key \}\}/);
  assert.match(workflow, /\[\[ -n "\$CACHE_MATCHED_KEY" \]\]/);
  assert.match(workflow, /sha256sum --strict -c WORKSTATION-SHA256SUMS/);
  assert.match(workflow, /grep -qx WORKSTATION_LOCAL_OK final-archive-smoke\.txt/);
  assert.match(workflow, /grep -qx WORKSTATION_LOCAL_OK offline-repair-smoke\.txt/);
  assert.match(workflow, /test ! -s dpkg-audit\.txt/);
});

test('preview build modes remain mutually exclusive and isolated from normal SDK target', () => {
  const gradle = read('android-native/app/build.gradle.kts');
  assert.match(gradle, /require\(!enableCortexPreview \|\| !enableLinuxPreview\)/);
  assert.match(gradle, /require\(!enableLinuxModernProbe \|\| enableLinuxPreview\)/);
  assert.match(gradle, /enableLinuxPreview -> 28/);
  assert.match(gradle, /enableLinuxModernProbe -> 36/);
  assert.match(gradle, /else -> 35/);
});
