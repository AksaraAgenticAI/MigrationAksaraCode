#!/usr/bin/env node
'use strict';
/**
 * Which application checks a change needs. Reads changed paths from stdin, one per line, and prints GITHUB_OUTPUT lines:
 *   build     compile, unit tests and packaging: everything except prose
 *   emulator  the instrumented suites: whatever can change what the running application does
 *   upgrade   the build N to N+1 check: identity, packaging, signing or stored state
 * A path nobody classified still builds. Prose never runs any of them.
 */
const prose = /^([^/]+|(docs|forge|gateway)\/.+)\.md$/;
// Scripts and packages for the Ubuntu workstation. The x86_64 emulator cannot run them.
const workstationOnly = /^android-native\/app\/src\/cortex\/assets\//;

const emulator = [
  /^android-native\/app\/src\/(main|debug|cortex|localGenerative|androidTest)\//,
  /^android-native\/engine\/[^/]+\/src\/main\//,
  /^android-native\/(.+\/)?[^/]+\.(gradle\.kts|pro)$/,
  /^android-native\/(gradle\/|gradle\.properties$|gradlew)/,
  /^android-native\/visual-tests\//,
  /^contracts\//,
  /^forge\//,
  /^\.github\/workflows\/android-source-check\.yml$/,
  /^\.github\/actions\/android-build-setup\//,
  /^scripts\/ci-scope\.cjs$/,
];
const upgrade = [
  /^android-native\/(app\/)?[^/]+\.gradle\.kts$/,
  /^android-native\/(gradle\/|gradle\.properties$)/,
  /^android-native\/app\/src\/[^/]+\/AndroidManifest\.xml$/,
  /^android-native\/app\/src\/main\/java\/.*\/core\/(storage|embedding)\//,
  /^android-native\/app\/src\/main\/java\/.*(Vault|Store|Journal|ContextSharing)[^/]*\.kt$/,
  /^android-native\/app\/src\/deviceTest\/.*\/UpgradeContinuityTest\.kt$/,
  /^android-native\/ci\/(validate_upgrade|sign_release_apk)\.py$/,
  /^forge\/visual-ci\.sh$/,
  /^\.github\/workflows\/android-source-check\.yml$/,
  /^\.github\/actions\/android-build-setup\//,
  /^scripts\/ci-scope\.cjs$/,
];

function scope(paths) {
  const code = paths.filter(path => path && !prose.test(path));
  const any = patterns => code.some(path => !workstationOnly.test(path) && patterns.some(pattern => pattern.test(path)));
  return { build: code.length > 0, emulator: any(emulator), upgrade: any(upgrade) };
}
module.exports = { scope };

if (require.main === module) {
  const paths = require('node:fs').readFileSync(0, 'utf8').split('\n').map(line => line.trim());
  for (const [name, needed] of Object.entries(scope(paths))) console.log(`${name}=${needed}`);
}
