# MigrationAksaraCode

Aksara AI Android · recovery and standalone migration.

Baseline: snapshot labelled `27aeb0be18e3f6fe0b9b3df1309308bb97fa230e` / PR #395. Original history and GitHub PRs are not included in this source snapshot. This is not the on-device LLM upgrade.

## Layout
- `android-native/`: original native Gradle project, modules, assets, tests and Linux tooling.
- `contracts/web/`: frozen voice prompt reference from the snapshot; no live web deployment.
- `scripts/`: voice contract check and synthetic deployed-gateway check.
- `tests/`: Android journey contract.
- `.github/workflows/`: source checks, manual ARM64 Kali QA build.

Netlify production and native gateway origins remain unchanged. No Netlify functions are deployed from this repository. The Android development feed points to this repository/main; legacy web/gateway feed remains separate and may be unavailable. The first Kali QA build must generate a new release payload and manifest, rather than depend on the old release. Cold caches may make the first build substantially slower. The original debug/preview signing identity is not included; this remains a QA build.

## Checks
```sh
python3 android-native/tools/sync_local_knowledge.py --check
python3 android-native/ci/performance-contracts.py
node scripts/sync-android-voice-brain.cjs --check
node --test tests/aksara-android-journey-v2.test.cjs android-native/game-tests/*.test.cjs
```
Run the **Aksara AI Beta Kali Linux ARM64** workflow manually on main to compile and publish matching APK/payload. Do not label the APK device-tested until physical device QA succeeds. Backend tests requiring the old server source are not part of this Android-only repository. Retain third-party notices, upstream licenses and corresponding source obligations; no new blanket project license is granted. Before redistribution, review all third-party materials and the Kali payload's source obligations.
