# Engineering Handover — PR #352 (Muse → Codex)

Date: 2027-01-01. Owner instruction: Codex takes over all remaining
implementation, recovery and verification for PR #352. Muse stops
implementation after this handover and continues only as independent
auditor (defects, security, architecture) unless the owner changes that role.

PR: https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/352
Base `main`: `5cdd3401ec6993c3894630f718f80d020f1857d9` (VERIFIED, unmoved).
Remote head before this handover commit:
`23cf0477b293bbab1f8f1894f8b7b277ad6f9774` — open, draft, unmerged,
140 files, 74 commits, +1183/−8521 (VERIFIED via GitHub connector).
Keep draft. No merge, no production deployment, no secrets modification,
no permission escalation without explicit owner approval.

Labels: **VERIFIED** = evidence in hand. **ASSUMPTION/UNVERIFIED** =
inference not yet proven. **NOT IMPLEMENTED** = not done.

## Local commits (traceable) vs remote snapshots

Local branch `engineering/modernization-system-recovery`, 25 commits over
base. Remote was pushed via GitHub connector snapshots, so remote history
is squashed/grouped differently; tree content (except the 4 workflow
files) matches local HEAD `3dd36470f` plus this handover doc.

```
47fe97bbc docs: stage 0 baseline and security protocol
9acc7712b feat(explore): remove failed Video, Office, Learning and World
f0f049990 fix(brain): stop advertising removed Explore workspaces (rev 60)
5c686590e fix(security): keep credentials out of Cortex shell, gate diagnostics
43752a67d docs(engineering): roles and review/evidence/upstream skills
4a1d31f63 feat(core): unified header, Open Source Journal, shared scroll edge
ecb1a34e3 fix(security): close SEC-01 to SEC-07 verified gaps (incl. 4 workflow files, local-only)
24a639c31 test: align contracts with removed workspaces and programme ledger
fb1341c9a test(gateway): authenticate detailed health diagnostics fixture
25814a15d fix(brain): remove retired workspaces from overview (rev 61)
48f33e39d fix(ui): return to origin, unify Core/Explore/Cortex scroll edge
35f93d311 docs(forge): route skills, verify retired workspaces absent from APK
05bb9c3da docs: honest Stage 0-9 status, owner decisions, blocked workflows
43ab761f4 test: schedule security regressions inside p0-foundation suite
2f2d02128 test(gateway): authenticate health, expect 22 Explore readers
e082720a6 fix: independent review P2 (benchmark auth-off, mint lock, panel edge)
35e3d03b8 feat(appearance): retire Colors swatches, force Stream global (Stage 4)
e7e62a0b7 feat(header): Persona absolute Unified Header; Code/IME exceptions (Stage 5)
b6aa89b66 feat(core): Journal licence/URL refresh, Malay subtitle, View Repo (Stage 6)
7e8236ca1 test: align appearance/Stream/A-06 assertions with owner decisions
1c7043bc5 fix: Stage 4-6 independent review (device test, Journal cancel/cooldown)
f4f98f72f fix(ci): regenerate corrupt NewPipe 0007, remove Stream Theme UI, fold Stage 4-5 tests
6e6adca1b fix(ci): prepare all upstreams in native-engines (workflow, LOCAL-ONLY)
f6359cb1a fix(stream): stored theme cannot override global day/night
3dd36470f fix(stream): restore Toast import used by caption settings
```

Remote snapshot mapping for the last group: `f4f98f72f`+`f6359cb1a`+
`3dd36470f` content pushed as `7b726c4b32eb`, then deletions of
`tests/aksara-stage4-appearance.test.cjs` (`93c81354fa47`) and
`tests/aksara-stage5-header.test.cjs` (`23cf0477b293`). Earlier snapshots:
`47d99f69`, `e9b16069` (Stage 4-6), `d39aa9c7` (pre-Stage 4-6).

Worktree at handover: clean. Nothing uncommitted. The only local-only
content is the 4 workflow files (below); commit `6e6adca1b` is
workflow-only and therefore also local-only in effect.

## Completed / verified

- **Stage 1 removal (VERIFIED in code):** Video/OpenReel, Office/GenOffice,
  Learning/OpenMAIC, World/God's Eye removed completely — `feature/explore`,
  Dashboard cards 16→12, Explore readers 26→22, tutorial/notices/registry,
  World assets, `EXPLORE-PORTS.txt`, drawables, fixtures, direct dependency
  `media3-transformer`. All 56 approved remote deletions complete.
  Concat/Editor, Typewriter and functional Explore apps preserved. Old user
  data left inert; no destructive migration. APK absence check
  `verify_retired_assets_apk.py` added (NOT IMPLEMENTED: run against a real
  APK from this PR — no verified APK yet).
- **Stage 5/7 (VERIFIED in code):** Unified Header 72dp, Bisik 64dp centre,
  Dashboard left, Settings right, redundant Core/Explore titles removed,
  return-to-origin Core/Explore, shared scroll edge (Dashboard parameters
  topSoft 14/bottomSoft 18/dissolve 52) for Core, Explore Aksara/Cortex,
  Cortex agent/SSH panels; separate scroll states; header/nav fixed;
  Cortex terminal scrolling untouched.
- **Stage 4/6 (VERIFIED in code):** see owner decisions below.
- **Security code fixes (VERIFIED in code, unit/source tests):** A-02
  provider credentials out of interactive Cortex shell (scoped agent
  processes only); A-06/SEC-07 synthetic probe opt-in
  (`AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE=true`) + verified installation,
  benchmark verified-installation, per-installation throttle, tiered
  health; SEC-02 client 401 mint+retry once (mint outside lock); SEC-03
  JitPack group filter (**see CI risk below — filter may be too narrow**);
  SEC-05 report-issue auth + per-installation rate limit; SEC-06
  `validateDistributionUrl=true`.
- **Stage 2 (PARTIAL):** 10 engineering roles, 3 skills
  (`aksara-independent-review`, `aksara-ci-evidence`,
  `aksara-upstream-adoption`) with Forge routes; Replica (MIT, pin
  `77c9436f`) adaptation retained, prompt retargeted to Editor/Concat, no
  production APK dependency. Client auto-discovery UNVERIFIED.
- **Brain revision 62 (VERIFIED synced):** `contracts/aksara-brain.json`
  rev 62; generated copies (Android asset, gateway generated JSON,
  retrieval) in sync (`sync-aksara-brain.cjs --check` passes). Retired
  workspaces only in `retired-features`; 22 readers; Colors/Stream wording
  accurate as of this handover. Gateway deployment of rev 62 NOT
  IMPLEMENTED (production step, owner approval). Note: rev-62 text was
  edited without a revision bump while unshipped; bump if rev 62 ever ships
  before further text changes.
- **Tests (VERIFIED locally):** root Node 649 tests — 642 pass, 0 fail,
  7 skipped (after folding Stage 4/5 tests into scheduled suites; count
  unchanged). Global UI audit 510 Kotlin files, 0 violations. Forge audit
  passes. Gateway local run without Netlify dependencies shows baseline-
  identical failures; CI is the authoritative gateway gate.
- **Upstream patch validation (VERIFIED 2027-01-01):** every integrated
  upstream patch series applies cleanly in order against its exact pinned
  commit in an isolated checkout: newpipe `da0f329a` 7/7 (after 0007
  regeneration), warden `cbdff3c7` 8/8, mochy `2f5b168e` 10/10, browser
  `48b027b6` 4/4, concat `08b59d72` 6/6 (first fetch failed on network,
  retry OK). No upstream scripts executed.

## Owner decisions — Stage 4-6 (2027-01-01, locked, implemented in code)

1. **1B** Customize→Colors free icon/font swatches removed; automatic
   global ink only. **2B** Stored swatch values/flags cleared once by
   idempotent migration `automatic_ink_v1` (theme/language/wallpaper/
   sound/haptics preserved; backup allowlist and integrated snapshot no
   longer carry swatches).
2. **3B** Stream forced to inherit global appearance (overlay, legacy
   ThemeHelper, Compose Material, dialog/settings/service styles, router,
   day/night). **Stream Theme Settings UI removed** in regenerated patch
   0007: Compose Theme/Night rows, legacy `appearance_settings.xml`
   ListPreferences, searchable-settings entries, fragment listeners;
   `isLightThemeSelected` and `setDayNightMode` ignore stored values
   (callers verified: FilePickerActivityHelper, VideoDetailPlayerCrasher,
   MainActivity/RouterActivity/ErrorActivity/AksaraScreens). Residual
   dead code (UNVERIFIED compile impact, warnings expected): unused
   `THEME_OPTIONS`/`NIGHT_THEME_OPTIONS`, ViewModel theme flows, unused
   imports/params in AppearanceSettingsScreen/SearchableSettings/Theme.kt,
   dead `blackScheme`/`rememberSettingString`, `aksaraBlackScheme` overlay.
   `AppearanceSettingsScreenTest` (commonTest) still asserts Theme row —
   will fail if commonTest runs; patch or retarget it.
3. **4A** `Tone.GOLD` AI-scene kept as content colour, documented chrome
   exception in `docs/GLOBAL_UI_DESIGN_CONTRACT.md`.
4. **5A** Code right Settings remains Cortex Settings (contextual
   exception, documented; no new entry point). **6B** Persona absolute
   Unified Header (back left, Bisik centre, Settings right, no title).
   **7A** IME/short-window (<480dp, Chat) header-hide exception retained.
5. **8C** Journal Refresh manual only: GitHub API unauthenticated, verifies
   licence (SPDX family as reported) + canonical repository URL, ETag/304,
   sequential, timeouts, coroutine cancellation cancels OkHttp call,
   rate-limit cooldown (`Retry-After`/`X-RateLimit-Reset`, cap 1h) +
   60s minimum interval, attribution cache preserved on any failure,
   failure via Dynamic Island (`PageRefresh`), no statistics/auto-refresh.
   **9B** Malay subtitle "Atribusi ialah kewajipan. Penghargaan ialah
   pilihan."; English literal in English locale. **10A** Repository links
   "View Repo"; non-repository sources (CoinGecko, SC Malaysia) "Source/
   Sumber", now also listed in Journal.

Protections preserved throughout: Liquid Glass optical kernel/AGSL,
Fluidity, E5 (no downgrade/quantize), Unified/Dreaming Memory, Askesis,
Cortex, ILMU + automatic Free Fallback, functional Explore incl.
Concat/Typewriter, Bisik/Sara, global typography/navigation/response
length, no R8, no gold/arbitrary accent/independent theme, Light warm
cream default, Dark/Liquid Glass retained, UI freeze except corrective.

## CI status, failures, root causes

Dependency graph (VERIFIED from workflow YAML + step evidence):
`source-check` independent; `scope → native-engines → android-debug/
android-release → android-compile` (aggregator asserting debug+release
success; device/performance skipped when debug fails);
`resolved-dependency-sbom` separate workflow.

At head `e9b16069` (run 53064190539, SBOM run 53064190564):
scope + native-engines ×3 success; source-check, SBOM, android-debug,
android-release, android-compile failure; device/performance skipped.
On base `main` `5cdd3401`: source-check, android-debug, android-release
success — failures are PR regressions, not pre-existing (VERIFIED).
Full logs inaccessible via connector (annotations only); step-level
evidence via public Actions API by the CI investigator.

Root causes:
1. **source-check inventory (VERIFIED, reproduced locally):** new
   `tests/aksara-stage4-appearance.test.cjs` +
   `tests/aksara-stage5-header.test.cjs` were tracked but not scheduled in
   the remote workflow; inventory step asserts exact-once scheduling
   (tracked 64 vs scheduled 62). Fixed without workflow access by folding
   both suites verbatim (+4 new assertions) into already-scheduled
   `tests/global-ui-audit.test.cjs` and `tests/aksara-core-navigation.test.cjs`
   and deleting the two files (pushed, head `23cf0477`).
2. **NewPipe patch 0007 corrupt (VERIFIED):** hand-edited hunk counts;
   `git apply` failed "corrupt patch at line 11" against pinned upstream
   after 0001-0006, so `integrations/prepare.py` hard-fails, breaking
   every Gradle invocation that prepares checkouts (android-debug,
   android-release dry-run, SBOM CycloneDX). Fixed by regenerating 0007
   from the applied tree (proper index lines), including Stream Theme UI
   removal; independent review then caught a removed-but-used `Toast`
   import (fixed `3dd36470f`) and the stored-light day/night path (fixed
   `f6359cb1a`). Pushed in head `23cf0477`.
3. **SEC-03 JitPack filter possibly too narrow (ASSUMPTION/UNVERIFIED,
   strong evidence):** `settings.gradle.kts` allows JitPack only for
   `com.github.racra`, but resolved inventory
   (`docs/licenses/android-libraries.tsv`) includes JitPack-only
   `com.github.TeamNewPipe:NewPipeExtractor` (+ NoNonsense-FilePicker,
   nanojson) and `com.github.livefront:bridge`, used via
   `integrations/newpipe/overlay/app/build.gradle.kts`. If prepare now
   succeeds, dependency resolution may fail next. Recommended fix:
   add `includeGroup("com.github.TeamNewPipe")` and
   `includeGroup("com.github.livefront")` (verify
   `com.github.ajalt.colormath`, `com.github.lisawray.groupie` resolve
   from Maven Central; add only if needed). Do not revert to unrestricted
   JitPack. This was NOT implemented by Muse (handover stop).
4. **SBOM licence bundle `cmp` (ASSUMPTION):** after resolution succeeds,
   SBOM may fail comparing generated licence bundles because
   `media3-transformer` was removed; the bot commit step (local-only
   workflow) regenerates them. Unknown until CI runs past resolution.
5. Kotlin/unit-test errors may be hidden behind the above (UNVERIFIED).
   Android compile, unit/device tests, APK artifact: NOT VERIFIED at any
   PR head. No verified APK exists for physical-device testing yet.

CI at final pre-handover head `23cf0477` was in progress when this doc was
written (scope/native success; source-check, SBOM, android-debug/release
running). Codex: read exact-head check runs first; do not assume green.

## Local-only workflow changes (permission-restricted)

Writing `.github/workflows/*` via the GitHub integration returns 403
"Resource not accessible by integration" (VERIFIED repeatedly; not
bypassed). Four files differ locally vs base (+46/−9); exact diff in the
appendix. Remote branch still has base workflow versions. Consequences:
old workflows are functionally equivalent for prepare/test-scheduling
(`settings.gradle.kts` fallback auto-runs prepare.py), so they do not
cause current CI failures; but SEC-01 remains open remotely.

- `android-sbom.yml` SEC-01/04: split read-only SBOM job
  (`contents: read`, `persist-credentials: false`, explicit prepare) from
  `commit-license-bundles` (`contents: write`, same-repo PRs only, no repo
  code executed, allowlists 2 bundle files with symlink/<5MiB checks,
  head-SHA guard, `cmp` verify). **Highest security impact if not
  applied:** remotely, PR-controlled build code still runs in a job with a
  write token and persisted checkout credentials.
- `android-source-check.yml` SEC-04: `AKSARA_SKIP_PREPARE=1` + explicit
  `prepare.py` step in android-debug/release. Note: an earlier uncommitted
  line scheduling the deleted `aksara-security-regressions.test.cjs` was
  discarded as wrong (coverage lives in `p0-foundation.test.cjs`).
- `native-engines.yml` SEC-04: `AKSARA_SKIP_PREPARE=1` + explicit prepare.
  Local commit `6e6adca1b` fixes a latent bug in this patch: prepare must
  cover **all** upstreams (settings requires all five `.recipe` markers),
  not only `concat`. Unproven until a cache-miss Concat rebuild.
- `voice-model-evaluation.yml` SEC-06: pip `--only-binary=:all:
  --no-cache-dir --disable-pip-version-check` for exact pins. Still no
  `--require-hashes` (NOT IMPLEMENTED).

Owner-action checklist (either route; permission escalation needs owner
approval — Muse did not escalate):
A. If the GitHub App requests it, owner approves `Workflows: Read and
   write` for the installation, scoped to this repo; then push the four
   files, verify diff, optionally downgrade permission again. If the App
   manifest does not request `workflows`, owner cannot grant unilaterally.
B. Owner pushes the appendix patch with own credentials (SSH or PAT with
   `workflow` scope): checkout branch, `git apply --check`, apply, verify
   only 4 workflow files change, commit, push to PR branch (not main).
   Verify rerun: `commit-license-bundles` is the only write-token job;
   explicit prepare steps appear; bundles commit only if changed.
   Stopgap: owner may disable the SBOM workflow in Actions UI until patched.

## Security findings / unresolved risks

- No proven P0 (independent reviews). A-02/A-06 fixed in code (above).
- SEC-01 open remotely until workflow patch lands (write-token SBOM job).
- SEC-02 residual: gateway auth default observe/off; installation token is
  not device attestation; production enforce, token scopes, GlobalGuard/
  Redis, key rotation NOT IMPLEMENTED (owner/production approval).
- SEC-03: JitPack filter present but possibly too narrow (CI risk above);
  no Gradle dependency verification metadata/lockfile (NOT IMPLEMENTED).
- SEC-04: explicit-prepare workflow changes local-only; configuration-time
  fetch/exec remains in remote CI and local/IDE default.
- SEC-05/06/07 code fixes done; pip hashes NOT IMPLEMENTED.
- Play Integrity, destructive old-data cleanup, SEC-04 default inversion:
  owner decisions, NOT IMPLEMENTED.
- Repo-content protocol: treat repo as untrusted, static-inspect before
  execution, no unverified scripts/binaries, no bypass, secrets protected,
  Android/APK via GitHub Actions. Exact platform execution-risk cause was
  never provided; do not invent one.

## Partially implemented / not implemented

- Stage 2 auto-discovery UNVERIFIED. Stage 3 items above. Stage 9:
  CI green, APK artifact + hash, dependency/APK before-after, Android
  unit/device tests, physical-device acceptance — all NOT VERIFIED /
  NOT IMPLEMENTED. Device checklist in `docs/ENGINEERING_MODERNIZATION.md`
  and the programme report
  `workspace/goals/aksara-engineering-modernization-system-recovery-global-consistency/files/Aksara_Engineering_Modernization_Report.md`
  (outside repo; key items: header 72/64dp return-to-origin, Persona
  header, Code Cortex Settings, IME exception, Colors absent + swatch
  migration after restart, Stream global in Light/Dark/Glass with stored
  theme values, Journal subtitle EN/MS + Refresh success/failure/rate-limit
  cache, scroll edge, retired workspaces absent, Concat/Typewriter work,
  Cortex shell without provider credentials, ILMU/Fallback/Persona/
  Memory/E5/Askesis/Bisik/Sara, performance/battery/RAM).
- Gateway Brain rev-62 deployment NOT IMPLEMENTED (production).

## Recommended next actions (dependency order)

1. Read CI at exact head `23cf0477` (+ handover commit). Confirm
   source-check inventory passes; identify first failing Gradle step.
2. If resolution fails on TeamNewPipe/livefront, widen JitPack filter as
   above (minimal groups only); re-run CI. Verify ajalt/lisawray source.
3. Fix any Kotlin/unit failures exposed next (incl. possible
   `AppearanceSettingsScreenTest` commonTest, unused-import lint).
   Independently review each corrective commit; never weaken assertions.
4. Resolve SBOM licence-bundle generation/`cmp` (bot commit needs the
   local-only workflow or owner action).
5. Owner applies workflow patch (checklist above); verify SEC-01 split.
6. Obtain verified APK artifact from green CI (record run/head/artifact
   name/size/SHA-256; inspect retired-assets absence + package identity
   without executing). Measure dependency/APK before-after.
7. Physical-device acceptance per checklist; only then consider
   merge-readiness. Merge/deploy still need explicit owner approval.
8. Production items (auth enforce, secrets, token scopes, key rotation,
   gateway Brain deploy) only with explicit owner approval.

## Appendix — exact local-only workflow diff (base `5cdd3401` → local HEAD)

```diff
diff --git a/.github/workflows/android-sbom.yml b/.github/workflows/android-sbom.yml
index 2a25ffe8b..1d61a9abc 100644
--- a/.github/workflows/android-sbom.yml
+++ b/.github/workflows/android-sbom.yml
@@ -11,13 +11,19 @@ concurrency:
   group: android-sbom-${{ github.event.pull_request.number || github.ref }}
   cancel-in-progress: true
 jobs:
+  # SEC-01: PR code executes only in this read-only job. The write token lives
+  # in the separate commit job below, which runs no repository code.
   resolved-dependency-sbom:
     permissions:
-      contents: write
+      contents: read
     runs-on: ubuntu-24.04
     timeout-minutes: 45
+    env:
+      AKSARA_SKIP_PREPARE: '1'
     steps:
       - uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.2.2
+        with:
+          persist-credentials: false
       - uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4
         with:
           distribution: temurin
@@ -58,6 +64,8 @@ jobs:
       - name: Render Rust crate license metadata index
         working-directory: android-native
         run: python3 ci/render_sbom_license_index.py build/reports/cyclonedx/rust-bom.json build/reports/RUST-THIRD-PARTY-LICENSE-INDEX.md
+      - name: Prepare pinned integrated upstreams explicitly (SEC-04)
+        run: python3 android-native/integrations/prepare.py
       - name: Resolve Android runtime dependencies and generate CycloneDX SBOM
         working-directory: android-native
         run: ./gradlew --no-daemon --init-script ci/sbom.init.gradle cyclonedxBom
@@ -84,15 +92,35 @@ jobs:
             android-native/build/reports/RUST-THIRD-PARTY-LICENSE-INDEX.md
           if-no-files-found: error
           retention-days: 30
+  commit-license-bundles:
+    needs: resolved-dependency-sbom
+    if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository
+    permissions:
+      contents: write
+    runs-on: ubuntu-24.04
+    timeout-minutes: 10
+    steps:
+      - uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.2.2
+        with:
+          ref: ${{ github.event.pull_request.head.ref }}
+      - uses: actions/download-artifact@d3f86a106a0bac45b974a628896c90dbdf5c8093 # v4.3.0
+        with:
+          name: aksara-android-sbom-and-license-index
+          path: ${{ runner.temp }}/aksara-sbom-artifact
       - name: Commit generated license bundles to the PR branch
-        if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository
         env:
           PR_BRANCH: ${{ github.event.pull_request.head.ref }}
           PR_HEAD: ${{ github.event.pull_request.head.sha }}
         run: |
+          # Only the two allowlisted generated bundles may enter the branch;
+          # reject symlinks and implausibly large artifact files.
+          for f in "$RUNNER_TEMP/aksara-sbom-artifact/THIRD-PARTY-LICENSES.txt" "$RUNNER_TEMP/aksara-sbom-artifact/cyclonedx/rust-third-party-licenses.html"; do
+            test -f "$f" && test ! -L "$f"
+            test "$(stat -c%s "$f")" -lt 5242880
+          done
           mkdir -p "$RUNNER_TEMP/aksara-license-bundles"
-          cp android-native/build/reports/THIRD-PARTY-LICENSES.txt "$RUNNER_TEMP/aksara-license-bundles/"
-          cp android-native/build/reports/cyclonedx/rust-third-party-licenses.html "$RUNNER_TEMP/aksara-license-bundles/"
+          cp "$RUNNER_TEMP/aksara-sbom-artifact/THIRD-PARTY-LICENSES.txt" "$RUNNER_TEMP/aksara-license-bundles/"
+          cp "$RUNNER_TEMP/aksara-sbom-artifact/cyclonedx/rust-third-party-licenses.html" "$RUNNER_TEMP/aksara-license-bundles/"
           git fetch origin "$PR_BRANCH"
           # These bundles describe the commit this run started from. A newer push has its own run.
           if [ "$(git rev-parse "origin/$PR_BRANCH")" != "$PR_HEAD" ]; then
@@ -112,8 +140,7 @@ jobs:
           git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
           git commit -m "chore(licenses): package generated Android and Rust license bundles"
           git push origin "HEAD:refs/heads/$PR_BRANCH"
-      - name: Verify committed license bundles match resolved dependencies
-        working-directory: android-native
+      - name: Verify committed license bundles match generated artifact
         run: |
-          cmp build/reports/THIRD-PARTY-LICENSES.txt app/src/main/assets/licenses/THIRD-PARTY-LICENSES.txt
-          cmp build/reports/cyclonedx/rust-third-party-licenses.html app/src/main/assets/licenses/THIRD-PARTY-RUST-LICENSES.html
+          cmp "$RUNNER_TEMP/aksara-sbom-artifact/THIRD-PARTY-LICENSES.txt" android-native/app/src/main/assets/licenses/THIRD-PARTY-LICENSES.txt
+          cmp "$RUNNER_TEMP/aksara-sbom-artifact/cyclonedx/rust-third-party-licenses.html" android-native/app/src/main/assets/licenses/THIRD-PARTY-RUST-LICENSES.html
diff --git a/.github/workflows/android-source-check.yml b/.github/workflows/android-source-check.yml
index 454d4ce7e..c34d45add 100644
--- a/.github/workflows/android-source-check.yml
+++ b/.github/workflows/android-source-check.yml
@@ -220,6 +220,7 @@ jobs:
     env:
       # An unknown scope runs the check.
       EMULATOR: ${{ needs.scope.outputs.emulator != 'false' || startsWith(github.head_ref, 'repair/') }}
+      AKSARA_SKIP_PREPARE: '1'
     permissions:
       actions: read
       contents: read
@@ -233,6 +234,8 @@ jobs:
         with:
           github-token: ${{ github.token }}
           write-cache: 'true'
+      - name: Prepare pinned integrated upstreams explicitly (SEC-04)
+        run: python3 android-native/integrations/prepare.py
       - name: Validate locked Rust tokenizer crate
         working-directory: android-native/app/src/main/rust
         run: |
@@ -424,6 +427,7 @@ jobs:
     env:
       # An unknown scope runs the check.
       UPGRADE: ${{ github.event_name == 'pull_request' && needs.scope.outputs.upgrade != 'false' }}
+      AKSARA_SKIP_PREPARE: '1'
     permissions:
       actions: read
       contents: read
@@ -437,6 +441,8 @@ jobs:
         with:
           github-token: ${{ github.token }}
           write-cache: 'true'
+      - name: Prepare pinned integrated upstreams explicitly (SEC-04)
+        run: python3 android-native/integrations/prepare.py
       # The release workflow runs only after a merge. A task that no longer exists must fail here instead.
       - name: Resolve every task of the release workflow
         working-directory: android-native
diff --git a/.github/workflows/native-engines.yml b/.github/workflows/native-engines.yml
index 626de4193..98f11f3cc 100644
--- a/.github/workflows/native-engines.yml
+++ b/.github/workflows/native-engines.yml
@@ -18,6 +18,7 @@ jobs:
         engine: [concat-arm64-v8a, concat-x86_64, sherpa]
     env:
       ENGINE: ${{ matrix.engine }}
+      AKSARA_SKIP_PREPARE: '1'
     steps:
       - uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.2.2
       - name: Look for a build of the same inputs
@@ -31,6 +32,9 @@ jobs:
         with:
           github-token: ${{ github.token }}
           engines: 'false'
+      - name: Prepare pinned integrated upstreams explicitly (SEC-04)
+        if: steps.kept.outputs.found != 'true' && matrix.engine != 'sherpa'
+        run: python3 android-native/integrations/prepare.py
       - name: Build the engine from its pinned sources
         if: steps.kept.outputs.found != 'true'
         id: build
diff --git a/.github/workflows/voice-model-evaluation.yml b/.github/workflows/voice-model-evaluation.yml
index 52b11646b..eca39e5ad 100644
--- a/.github/workflows/voice-model-evaluation.yml
+++ b/.github/workflows/voice-model-evaluation.yml
@@ -28,7 +28,7 @@ jobs:
           sudo apt-get update -qq
           sudo apt-get install -y --no-install-recommends ffmpeg
           python -m venv "$RUNNER_TEMP/voice"
-          "$RUNNER_TEMP/voice/bin/pip" install 'sherpa-onnx==2.0.3' 'numpy==2.2.6'
+          "$RUNNER_TEMP/voice/bin/pip" install --disable-pip-version-check --no-cache-dir --only-binary=:all: 'sherpa-onnx==2.0.3' 'numpy==2.2.6'
           model=$(python android-native/ci/prepare_bundled_speech.py model-only "$RUNNER_TEMP/model")
           cd "$RUNNER_TEMP"
           curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07/test_wavs/en.wav -o en-raw.wav
```
