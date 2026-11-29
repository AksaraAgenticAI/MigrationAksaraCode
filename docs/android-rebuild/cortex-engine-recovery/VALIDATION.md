# Build and regression evidence

Code snapshot: `ece462984e549f58a44518396f8b4a01294edceb`, branch `fix/cortex-engine-recovery`, draft [PR #4](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/4) targeting `development`. No merge or production release was performed. Later evidence-only commits do not change the APK source snapshot.

## Executed checks

| Check | Actual result / evidence |
|---|---|
| Original Cortex QA #42 | FAIL at `:app:compileDebugKotlin`, commit `2965372`; retrieved actual job log. |
| P0 baseline Cortex workflow | PASS, [run 46238935194](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46238935194), source `5425a65dd23152c7461a66780c917e13f0e73265`. |
| Host workflow source/process/installer tests | PASS: 82 tests, zero failures/skips. Exact workflow command below. Fixtures are explicitly not real agent installation. |
| Pinned upstream Hermes contracts | PASS: 21 tests across source completion stamp, stream JSON and query-file tests, revision `8fc0374447313e276f6b9a2764bfc750190c966a`. |
| Local JVM app/runtime/voice/chess tests | PASS: 395 enumerated, 394 passed, one existing skipped, zero failures/errors. App 347; runtime 3; voice 23; chess 22 including one skip. [HOST-RESULTS.json](HOST-RESULTS.json). |
| New Cortex JVM regressions | PASS: package format/aliases (2), stream/argv/completion/failure classification (8), recovery metadata (2), private journal (1). |
| Preservation/performance source contracts | PASS: local knowledge sync, performance/preservation checks, shared Web/Android Brain sync. No physical performance claim. |
| Pinned payload static inspection | PASS: runner/PTY/hook are ELF64 AArch64 (`e_machine=183`); root archive contains Ubuntu 26.04.1 LTS os-release. [PAYLOAD-ELF.json](PAYLOAD-ELF.json), [BOOTSTRAP-OS.json](BOOTSTRAP-OS.json). This is not execution evidence. |
| Android acceptance U/O/H/I | BLOCKED: all 46, no device/runtime/providers. [ACCEPTANCE.md](ACCEPTANCE.md), [acceptance.json](acceptance.json). |

Final CI/APK verification passed; exact evidence follows below.

## Reproducing host checks

From the repository root:

```sh
node --test tests/aksara-android-journey-v2.test.cjs \
  tests/cortex-obsidian-ui.test.cjs tests/cortex-resilience.test.cjs \
  tests/cortex-liquid-glass-v40.test.cjs tests/cortex-agentic-v60.test.cjs \
  tests/cortex-workstation.test.cjs android-native/game-tests/*.test.cjs
python3 android-native/ci/test-cortex-bootstrap.py
python3 android-native/tools/sync_local_knowledge.py --check
python3 android-native/ci/performance-contracts.py
node scripts/sync-android-voice-brain.cjs --check
```

The pinned Hermes tests were run from a separate upstream checkout using pytest with its required host test dependencies. Initial missing-dependency setup failures were resolved; they were not treated as runtime defects or as passing tests. No provider credentials/inference were used:

```sh
pytest -q tests/hermes_cli/test_source_completion_stamp.py \
  tests/hermes_cli/test_stream_json.py tests/hermes_cli/test_chat_query_file.py
```

Use JDK 17, Android SDK/platform 35, build-tools 35.0.0 and checksum-pinned Gradle 8.13. Prepare the attested runtime and preserve/build the existing Stockfish ARM64 library and corresponding-source archive as in `.github/workflows/aksara-cortex-preview.yml`. `prepare-cortex-preview.sh` requires a current gh CLI with attestation support. Follow the existing signing document for same-package upgrades; never replace or generate a stable signing key casually.

```sh
bash android-native/scripts/prepare-cortex-preview.sh
cd android-native
gradle --no-daemon -PenableCortexPreview=true -PaksaraNativeCore=true \
  -PaksaraPreviewSuffix=.preview.p700.cece46298 \
  assembleDebug :app:testDebugUnitTest :engine:runtime:testDebugUnitTest \
  :engine:voice:testDebugUnitTest :engine:avatar:testDebugUnitTest :engine:chess:test
```

For equivalent public provenance metadata, set `AKSARA_PREVIEW_HEAD_SHA` to the verified complete source SHA before building. CI adds mirror/compiler transport safeguards, original signing policy and APK inspection. A locally assembled debug APK is not a substitute for the stable signing identity. Manual feature-branch CI runs produce artifacts and do not create a QA release or merge.

The cloud host initially lacked Android tools/a complete JDK and had proxy/CA differences from GitHub Actions. Tools were installed in a task-owned toolchain; TLS verification was retained. The local upstream release was checked against its SHA-256 and verified with the official attestation bundle returned by GitHub's API when the blob URL transport returned 403. The normal CI attestation step remains unchanged. An exploratory local build overlapped source additions and saw stale compiled symbols; the stable subsequent JVM run passed. The final CI build starts from a clean committed checkout.

## Completion boundary

P0 compilation recovery and the listed implemented workstation improvements are reviewable and regression tested. All 40 domains have a recorded audit disposition, but full workstation acceptance is **incomplete**. Device execution/inference/UI/lifecycle/upgrade tests cannot run on this host. Universal independent transactional rollback, full native-UI parity for upstream capabilities, the full distribution-license audit and sustained device performance validation remain open. The reports identify these gaps rather than treating planning or a compiled APK as completion.

## Final Cortex APK QA #45 — PASS

[Run 46240235537](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46240235537) built source `ece462984e549f58a44518396f8b4a01294edceb` successfully. [CI-RUN.json](CI-RUN.json) records the exact workflow/event/source/timestamps. Source/process/installer tests: **82 passed**. App/shared-module JVM tests: **394 passed, 1 skipped, 0 failed/errors**, independently recounted from the downloaded XML. The skipped test is the existing `UciEngineTest.realStockfishSearchCancelAndRestart`; this is not real Stockfish device execution evidence. Avatar tests are `NO-SOURCE`; no invented test count is assigned.

[CI artifact 15301103047](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46240235537/artifacts/15301103047) contains the APK, Stockfish corresponding source, checksums, public signing/manifest metadata, source commit and per-module unit-test XML. Artifact retention expires 2027-02-27. The artifact was retrieved through the GitHub connector, then its complete ZIP SHA-256, file CRCs and all delivery checksums were checked independently. [APK-VERIFICATION.json](APK-VERIFICATION.json) records those results. No release was created by this feature-branch workflow.

- APK filename: `Aksara-AI-Beta-Cortex-Engine.apk`.
- APK size: **188,529,968 bytes**.
- APK SHA-256: `dc90d3e3a5895f178031510955fba573144ff6d13e6c472447efcf8d22a9ae5a`.
- Artifact ZIP SHA-256: `0911a7d0226a8313e0425a53874d0e6ef2ff3c01d4de534b5ed5cf940c3edd05`.
- Actual package: `my.aksara.nativeapp.preview.p700.cece46298`, versionCode **5**.
- Minimum SDK **31**, target/compile SDK **35**, native ABI **arm64-v8a** only.
- Signature: APK Signature Scheme v2 verification **PASS**; one Android Debug signer.
- Public signing certificate SHA-256: `104db970c9ce75962118353230ec039c0213c8c8156eb114e5c94cc55c08fed9`.

The final APK also passed independent inspection for ELF64 AArch64 runner/PTY/hook, exact committed foundation-script bytes, acceptance/diagnostic syntax, required bootstrap/development overlay/license assets, absence of PRoot and accidental Python bytecode caches, preserved initialization wording in DEX, and bootstrap bytes matching the statically inspected upstream payload. These are build/content checks, not Android execution tests.

### Actual upgrade compatibility

This artifact is the existing workflow's **SHA-scoped QA fallback**, not a stable same-package upgrade. Its separate package ID and Android Debug certificate create a separate sandbox. It does not migrate installed Ubuntu/packages/projects/providers/memory from another installed package. Keep an existing installation intact. In-place stable upgrades require the original `my.aksara.nativeapp.cortex` identity, existing signing secrets/certificate and increasing versionCode as documented in `../cortex-signing.md`; that configuration was not supplied by this build. No new stable key, rootfs reinstall, credential migration or data deletion was performed. Device upgrade preservation remains **BLOCKED**.

Local delivery workspace: `/workspace/delivery/final/` includes the APK, `SHA256SUMS`, `APK-SIGNATURE.txt`, `APK-METADATA.txt`, `SOURCE-COMMIT.txt`, unit-test results and `stockfish-19-corresponding-source.tar.gz`. The corresponding-source archive SHA-256 is `b0e851ae24b951d461ca69971e6b008d280e19053dc76d0c31399916f2f9f894`.

Modified paths are listed in [MODIFIED-FILES.txt](MODIFIED-FILES.txt). The executable code is limited to Cortex; shared runtime/voice/chess sources and unrelated product modules were not changed. The successful APK build does not close the 46 blocked acceptance cases or the remaining engineering gaps described in REPORT.md.

## Continuation candidate — local regression evidence

The continued work described in REPORT.md adds structured CLI verification/context receipts, verified OpenCode binary transactions, real-workload evidence guards, complete process capture, detached-descendant supervision and admission-specific Hermes cancellation. The owner explicitly confirmed that no device connection is available yet; all 46 device acceptance cases remain BLOCKED.

Local checks on this candidate: **87 host checks passed**, including embedded Python host fixture suites (13 verification, 10 binary transaction, 6 workload evidence, 7 process capture, 8 Hermes control tests; these are not extra device cases). Kotlin compilation and **349 app JVM tests passed**, including the new execution-context invalidation and cancellation evidence checks. Bootstrap installer fixtures, knowledge-index sync, performance/preservation contracts and Android/Web voice sync passed. Final CI, APK digest and signing evidence for this continuation are recorded separately once the new committed snapshot has built; QA #45 above remains evidence only for its older source snapshot.
