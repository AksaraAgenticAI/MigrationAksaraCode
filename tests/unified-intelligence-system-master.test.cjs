const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const workflow = fs.readFileSync('.github/workflows/android-source-check.yml', 'utf8');
const emulator = fs.readFileSync('forge/visual-ci.sh', 'utf8');
const ledger = fs.readFileSync('docs/android-rebuild/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md', 'utf8');

test('the consolidated Master branch opts into the full Forge and offline instrumentation gates', () => {
  assert.match(workflow, /github\.head_ref == 'forge\/unified-intelligence-system-master'/);
  for (const report of ['audit', 'graph', 'history', 'observatory', 'model-check']) {
    assert.match(workflow, new RegExp(`node forge/forge\\.cjs ${report}`));
  }
  assert.match(emulator, /for suite in VisualHostLifecycleTest NativeSessionPersistenceTest UnifiedNotificationEngineTest SaraMascotVisualTest/);
  assert.match(emulator, /sara-light\.png/);
  assert.match(emulator, /sara-dark\.png/);
});

test('the Master evidence ledger contains each of the 35 locked domains exactly once', () => {
  const rows = [...ledger.matchAll(/^\|\s*(\d{1,2})\s*\|\s*([^|]+)\|/gm)]
    .map(([, number, domain]) => [Number(number), domain.trim()])
    .filter(([number]) => number >= 1 && number <= 35);
  assert.deepEqual(rows.map(([number]) => number), Array.from({ length: 35 }, (_, index) => index + 1));
  assert.equal(new Set(rows.map(([, domain]) => domain)).size, 35);
});
