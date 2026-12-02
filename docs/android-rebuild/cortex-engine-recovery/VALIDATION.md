# Cortex build and regression evidence

Final runtime code snapshot: `5abd86fba64414a571ca097fe2b20762f5287eb5`, branch `fix/cortex-engine-recovery`, draft [PR #4](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/4) targeting `development`. Later evidence commits only update this report directory. No merge, production release or backend deployment was performed.

## Cortex APK QA #46 — build PASS

[Run 46245768662](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46245768662) completed successfully using the Cortex workflow. [CI-RUN.json](CI-RUN.json) identifies the exact source, workflow, event and timestamps. [Artifact 15303304023](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46245768662/artifacts/15303304023) contains the APK, Stockfish corresponding source, checksums, signing/manifest metadata, source commit and module test XML. Retention expires 2027-02-27T09:06:40Z.

| Executed check | Actual result |
|---|---|
| Original QA #42 | FAIL: `:app:compileDebugKotlin` at `2965372`; actual failing log inspected. |
| P0 baseline | PASS: [run 46238935194](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46238935194), `5425a65`. All six PR #3 files audited. |
| Continued host workflow checks | **87 passed**, zero failures/skips. Includes real host process/file fixtures and source contracts, not ARM64 runtime execution. |
| App/shared-module JVM tests | **397 enumerated: 396 passed, 1 skipped, 0 failures/errors**. Downloaded XML independently counted: app 349, runtime 3, voice 23, chess 22 including one skip. |
| New Cortex JVM coverage | Probe/aliases 2, stream/argv/completion/cancellation 9, checkpoint/context invalidation 3, journal 1. |
| Pinned Hermes upstream host tests | **48 passed**, no failures; five suites listed below, exact revision `8fc0374447313e276f6b9a2764bfc750190c966a`. |
| Pinned bridge contract | PASS using actual upstream `GatewayChatView`, emitter and `runtime_command` with a fake RPC; no gateway/provider launched. Reproducible script linked below. |
| Bootstrap/recovery fixtures | PASS: real nonzero products exit retained; retry/launcher repair preserves earlier checkpoints and memory. |
| Preservation/sync contracts | PASS: knowledge sync, performance/preservation contracts, Android/Web voice sync. No physical performance claim. |
| APK provenance/content/signature | PASS: ZIP digest/CRC, delivery hashes, v2 signature, committed asset bytes, Python syntax, ARM64 payload and preserved initialization wording. [APK-VERIFICATION.json](APK-VERIFICATION.json). |
| Optional existing external gateway readiness | **FAIL (continue-on-error)**: deployed unrelated backend reports `adaptive-mesh-v1-v5`, expected `context-routing-v5.7`. This is not a Cortex compilation failure; no out-of-scope backend change/deployment was performed. |
| Android/provider acceptance | **46 BLOCKED; 0 PASS**. Owner confirmed no device connection is available. [ACCEPTANCE.md](ACCEPTANCE.md), [acceptance.json](acceptance.json). |

The skipped JVM case is `UciEngineTest.realStockfishSearchCancelAndRestart`; it is not Stockfish device execution evidence. Avatar test tasks report `NO-SOURCE`; no invented test count is assigned. Embedded Python host fixture suites (13 verification, 10 binary transactions, 6 workload guards, 7 process capture, 8 Hermes control) are included in the 87 workflow checks, not extra acceptance cases. [HOST-RESULTS.json](HOST-RESULTS.json) records the distinction.

## Delivered APK and upgrade compatibility

- APK: `Aksara-AI-Beta-Cortex-Engine.apk`, **188,570,213 bytes**.
- APK SHA-256: `1318761adccbfd49d44045e4111c39ec1dbf9e34f85fb47b47c22a24e208cef2`.
- Artifact ZIP SHA-256: `715f0a5f707b59cc07d356106a1a40d5a5b42e2876904d4a0b6eca7c6304d14f`.
- Actual application ID: `my.aksara.nativeapp.preview.p700.c5abd86fb`, versionCode **5**, min SDK **31**, target/compile SDK **35**, **arm64-v8a** only.
- Signature: APK Signature Scheme v2 verified, one **Android Debug** signer.
- Public certificate SHA-256: `75ff9b037e2921c6bbab420b49429da5dbb75a2173891ac4daaf997de43228e7`.
- Stockfish corresponding-source archive SHA-256: `b0e851ae24b951d461ca69971e6b008d280e19053dc76d0c31399916f2f9f894`.

Independent inspection verified the ELF64 AArch64 runner/PTY/hook (`e_machine=183`), exact committed foundation script bytes, required bootstrap/development overlay/license assets, no PRoot or accidental Python bytecode caches, initialization wording (including its original line break) in DEX, and bootstrap bytes matching the previously inspected attested Ubuntu payload. [BOOTSTRAP-OS.json](BOOTSTRAP-OS.json) records Ubuntu 26.04.1 LTS. These checks verify build contents, not actual Android execution.

This is the existing workflow's **SHA-scoped QA fallback**, a **separate sandbox**, not an in-place stable Cortex upgrade. It cannot inherit another package's Ubuntu/packages/projects/provider configuration/memory. Keep existing installations intact. A stable same-package upgrade requires the original `my.aksara.nativeapp.cortex` identity, its existing signing certificate/secrets and increasing versionCode as documented in [cortex-signing.md](../cortex-signing.md). No new stable key, rootfs reinstall, credential migration or data deletion was performed. Device upgrade preservation remains BLOCKED.

Local verified delivery: `/workspace/delivery/qa46/` includes the APK, hashes, public metadata/signature, source commit, XML, independent verification JSON and corresponding-source archive. The preceding QA #45 build (`ece4629`, run 46240235537) passed before continuation; it is superseded by QA #46 and is not evidence for the new runtime changes.

## Reproducing checks

From the repository root:

```sh
PYTHONDONTWRITEBYTECODE=1 node --test tests/aksara-android-journey-v2.test.cjs \
  tests/cortex-obsidian-ui.test.cjs tests/cortex-resilience.test.cjs \
  tests/cortex-liquid-glass-v40.test.cjs tests/cortex-agentic-v60.test.cjs \
  tests/cortex-workstation.test.cjs android-native/game-tests/*.test.cjs
python3 android-native/ci/test-cortex-bootstrap.py
python3 android-native/tools/sync_local_knowledge.py --check
python3 android-native/ci/performance-contracts.py
node scripts/sync-android-voice-brain.cjs --check
```

With the exact pinned Hermes source checkout and its host test dependencies:

```sh
pytest -q tests/hermes_cli/test_source_completion_stamp.py \
  tests/hermes_cli/test_stream_json.py tests/hermes_cli/test_chat_query_file.py \
  tests/hermes_cli/test_cli_queue_gateway_fifo.py tests/gateway/test_canonical_wire_contract.py
python3 /path/to/MigrationAksaraCode/docs/android-rebuild/cortex-engine-recovery/pinned-hermes-bridge-contract.py /path/to/pinned-hermes
```

The [bridge contract probe](pinned-hermes-bridge-contract.py) uses a fake RPC against the actual upstream view class. Host setup initially lacked pydantic, pytest-asyncio, prompt_toolkit and requests; those dependency failures were resolved before the final 48-test run. They are not Android runtime defects or passing tests. No provider credentials/inference were used.

Use JDK 17, SDK/platform 35, build-tools 35.0.0 and checksum-pinned Gradle 8.13. Follow `.github/workflows/aksara-cortex-preview.yml` to prepare the attested runtime, preserve/build Stockfish and its corresponding-source archive and keep the existing signing policy:

```sh
bash android-native/scripts/prepare-cortex-preview.sh
cd android-native
gradle --no-daemon -PenableCortexPreview=true -PaksaraNativeCore=true \
  -PaksaraPreviewSuffix=.preview.p700.c5abd86fb \
  assembleDebug :app:testDebugUnitTest :engine:runtime:testDebugUnitTest \
  :engine:voice:testDebugUnitTest :engine:avatar:testDebugUnitTest :engine:chess:test
```

For equivalent provenance set `AKSARA_PREVIEW_HEAD_SHA` to the exact source SHA. Runtime preparation requires gh with attestation support. The cloud host needed a task-owned JDK/SDK and its existing trusted CA for proxy transport; TLS verification remained enabled. CI uses the normal pinned verification path and a clean committed checkout.

## Completion boundary

P0 and the implemented workstation changes are compiled, regression tested and packaged. [REPORT.md](REPORT.md) contains the architecture/dependency map, all 40 domain dispositions, root causes, implemented changes, restrictions, limitations and reproducible device workload procedures. [MODIFIED-FILES.txt](MODIFIED-FILES.txt) lists changed components. Native functionality changes remain within Cortex; unrelated shared modules were regression tested.

**The full 40-domain mission is not functionally complete.** All 46 real Android/provider cases remain BLOCKED, including actual installation/runtime products, inference, TUI/IME, cancellation, concurrent gateway work, background/upgrade behavior and sustained workloads. The exact owner's Hermes Runtime Products exit-1 cause and OpenCode no-response cause cannot be claimed resolved without runtime evidence. Universal rollback, full upstream native-UI parity, optional Hermes browser/computer-use compatibility and a full distribution-license audit remain open. Accepted detached gateway work with unknown outcome may outlive a supervised project lock; check its session before another writer starts. No compilation, fixture or banner is treated as full workstation acceptance.
