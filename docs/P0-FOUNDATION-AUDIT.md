# P0 Foundation Audit

> **Historical record.** Forge and its tests still read this file, so it stays here, but it is not updated. The foundation work is finished. The build versions, the modules `engine/avatar` and `engine/chess`, the Kali workflow, ML Kit and the generated provider monograms named below no longer exist. The source code and [Features](FEATURES.md) decide what is true.

**Review date:** 2026-12-05  
**Reviewed ref:** `main` (live repository state at review time)  
**Implementation branch:** `audit/p0-foundation-2026-12-05`

This document records the P0 internal-engineering foundation review and the changes made on the implementation branch. The four technical workstreams requested for P0 closure are implemented and CI-verified. Distribution-level license clearance and physical-device acceptance remain explicit post-P0 release gates; this closure is not Google Play or public-release readiness.

## Executive result

| Area | Result | Notes |
|---|---|---|
| Repository licensing | **MIT selected and added** | Root `LICENSE` applies to original Aksara project code; third-party components retain their own licenses and notices. |
| Architecture/dependency map | **Documented** | Android host, engine modules, Native Intelligence boundaries, Cortex/Workstation payload and preview build split are mapped below. |
| Native Intelligence contracts | **Reviewed** | Existing local episodic archive and remote opt-in semantic retrieval are distinct. No new memory database or model runtime was added. |
| SBOM and third-party notices | **Technical work complete** | CycloneDX SBOM and license index generated; unresolved terms/notice cases documented; Apache and third-party notices are packaged and verified in the CI-built APK. Legal/privacy clearance remains a distribution gate. |
| CI cache integrity | **Improved** | Workstation cache is now source-input keyed, per-run immutable, reusable through a restore prefix, and validated before use. |
| Preview/release separation | **Reviewed** | Gradle enforces Cortex/Linux preview mutual exclusion and keeps the legacy Linux SDK 28 configuration separate from the normal SDK 35 build. |
| Repository protection | **Owner-confirmed** | Owner confirms `main` branch protection is configured. GitHub integration cannot independently read the branch-protection endpoint. |

## Architecture map

### Android application

- `android-native/app`: primary Android host, Compose UI, application features, networking, storage and integration layer.
- `android-native/engine/runtime`: Android library module containing the isolated runtime support; current module dependencies include bundled SQLite, Rhino and coroutines.
- `android-native/engine/voice`: voice engine library; current module dependencies include OkHttp and coroutines.
- `android-native/engine/avatar`: avatar rendering/assets; the current GLB asset is fetched from a pinned upstream commit and checked against a SHA-256 digest.
- `android-native/engine/chess`: Java library module with its own Commons Lang dependency and JVM tests.
- `gateway/`: standalone gateway runtime and regression tests, separate from the Android host. The repository README identifies it as the home of the standalone gateway.
- `android-native/app/src/cortex` and `src/noCortex`: mutually selected source sets for Cortex preview and non-Cortex builds. Cortex-generated assets and JNI libraries are added only for the Cortex preview build.

### Native Intelligence boundary

The current implementation is an integration layer, not yet the full proposed future architecture named “Adaptive AI”.

- `NativeToolRouter` classifies explicit, bounded native requests into a finite tool enum. It rejects long or multiline text from its explicit shortcut path.
- `AksaraNativeSystemBridge` executes those requests, reports tool status, uses resource-aware parallelism and limits safe read retries. A failed or partial observation is not represented as verified external truth.
- `NativeEpisodicMemory` retrieves from the existing encrypted conversation archive. It excludes local-only observations from cloud history and labels recalled excerpts as historical, not current runtime state.
- `NativeSemanticRetrieval` is a separate, explicit remote semantic-ranking path. It bounds query length, filters sensitive patterns, sends the query plus approved skill topics to the configured backend, and accepts only returned topics that were in the submitted allow-list. This is **not** evidence of on-device ONNX embeddings.
- Official skills are generated from a pinned source manifest. The APK QA workflow verifies each bundled skill's recorded byte count, SHA-256 and included `LICENSE-0.txt` evidence.

**Boundary rule:** future memory, embeddings, MCP and local inference work must extend these existing contracts rather than silently creating parallel stores, hidden cloud disclosure paths or a second execution engine.

## Dependency and build map

The application build currently declares (among others):

- Android Gradle Plugin 8.9.2; Kotlin 2.1.21; Gradle wrapper 8.13.
- Jetpack Compose BOM 2025.06.01, Activity Compose 1.10.1, Lifecycle 2.9.1 and WorkManager 2.10.1.
- Coroutines 1.10.2, OkHttp 4.12.0, Haze 1.5.4, Termux terminal-view 0.118.0 and Commons Compress 1.27.1.
- MapLibre Android OpenGL 13.7.1, Markwon 4.6.2 and ML Kit text recognition 16.0.1.
- Engine modules are declared as project dependencies; runtime, voice, avatar and chess have their own build files and dependency declarations.

This is a direct-declaration map. The `android-sbom.yml` workflow successfully generated a CycloneDX 1.6 SBOM for the Android runtime dependency graph (212 components in the inspected artifact) and uploaded it with a license index. The 6 entries initially reported without license metadata are Aksara-owned Gradle modules, not third-party dependencies; the index generator now maps those modules to the repository MIT license. The inspected external dependency set had license metadata for all 206 entries. The SBOM embeds license text for most, but 13 external components have no embedded text: 7 ML Kit Terms of Service entries, 4 Android SDK License entries and 2 Termux `Other` entries. These require manual upstream notice/terms review. This Android Maven SBOM does not inventory every native library, rootfs package, model, font, image, archive or bundled tool.

## Security, provenance and licensing findings

### Project license decision

The repository root now includes the MIT License for original Aksara project code and documentation authored for this project, unless a file or directory carries a separate license or notice. Third-party dependencies, models, fonts, images, binaries, bundled tools and upstream skills are **not relicensed by this root MIT file**; each remains governed by its upstream license and applicable attribution, source-distribution and notice obligations. The root license is not a blanket legal clearance for every artifact in the repository. The copyright notice currently identifies the repository-owning organization, `AksaraAgenticAI`.

### Confirmed safeguards

- Android manifest declares `allowBackup=false` and `usesCleartextTraffic=false`.
- FileProvider is non-exported and grants URI permissions explicitly.
- Gradle wrapper distribution has a checked-in SHA-256.
- The Cortex CI bootstrap pins and verifies the Gradle distribution and Kotlin compiler JAR; the Kotlin POM is verified against its expected digest when available.
- Workstation payload has a checksum manifest and offline smoke markers. Cortex packaging verifies the payload digest and pinned wheel, pnpm and GitHub CLI artifacts.
- Avatar GLB is fetched from a pinned upstream commit and rejected if its SHA-256 differs.
- Official skill packaging pins upstream commit IDs and verifies per-skill license evidence in the APK.

### Distribution gates that remain open

The four P0 technical workstreams are complete on this branch:

1. **SBOM and third-party notices:** CycloneDX 1.6 SBOM and license index generated successfully; the 13 external components without embedded license text are enumerated and classified in `THIRD_PARTY_NOTICES.md`; Apache-2.0 and third-party notice assets are verified inside the CI-built APK.
2. **Immutable SHA pins:** external GitHub Actions use full 40-character commit SHAs. The P0 regression test scans every workflow and passed.
3. **Provider asset pinning:** dynamic favicon downloads were removed. Nine deterministic local monogram assets are generated with a SHA-256 provenance manifest; the regression test passed.
4. **Binary inventory:** exact APK entry hashes and classifications are generated in Android compile CI. The Kali QA workflow additionally inventories the rootfs archive, dpkg ownership and copyright-document hashes. Inventory output is bound to the source commit and included in delivery checksums. This is reproducible inventory evidence, not automatic legal clearance.

The remaining items below are intentionally retained as distribution/legal and owner-device gates. They do not block internal P0 engineering closure or P1/P2 implementation.

## Release payload inventory automation

The P0 branch now includes `android-native/ci/inventory_release_payload.py`. The script hashes every file entry in the exact APK, classifies native libraries, fonts, images, model-like files, archives, notices and bundled scripts, and emits JSON/CSV inventories bound to the full source commit. For the Kali ARM64 rootfs archive it also records installed dpkg package/version/source fields, links file ownership through dpkg `.list` metadata where present, and hashes package copyright documents.

The APK inventory runs in Android PR compile CI. The Cortex packaging workflow attaches the inventory to its QA delivery and includes both inventory files in `SHA256SUMS`. The on-demand Kali workflow inventories both the APK and the actual rootfs bundle before publishing the QA release. Three Python tests cover APK classification/hashes, rootfs package/copyright linkage and archive path-traversal rejection.

**Important limitation:** this is reproducible inventory evidence, not automatic legal clearance. The generated report explicitly labels unmapped license/source entries for manual review. Rootfs package manifests and copyright documents still need package-level license/source-offer review; model/font/image/native-binary provenance must be matched to authoritative upstream evidence before stable/public distribution. Cortex's compressed Ubuntu bootstrap is integrity-pinned and its package manifest is already attached, but its complete per-file rootfs expansion is not yet included in this inventory tool.

1. **Provider icons are now deterministic local assets.** `tools/bundle_provider_favicons.py` no longer makes network requests. It generates local monogram PNGs and a SHA-256 provenance manifest, avoiding third-party logo reproduction and build-time resource drift.
2. **Resolved Android Maven SBOM review is partially complete.** CI published and we inspected the exact resolved Android runtime dependency graph and license index. The inspected artifact contains 212 components (206 external), with declared license metadata for all 206 external components. The 13 entries without embedded license text have now been enumerated by exact Maven coordinate in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md): 7 ML Kit Terms of Service entries, 4 entries whose POM metadata points to the Android SDK License Agreement, and 2 Termux terminal libraries. The Termux maintainer confirms the two terminal libraries are Apache-2.0; the SBOM's `Other` label is therefore an unresolved metadata mapping, not their concluded license. ML Kit's service terms and metrics/privacy implications are documented. The four Google Maven AAR license mappings are confirmed from the resolved POM metadata and cross-checked against independent third-party notices. The SDK agreement URL is retained in the app notices; these are not MIT/Apache OSS components. Native libraries, rootfs packages, models, fonts, images, archives and bundled tools still require separate provenance/notice inventories.
3. **GitHub Actions are pinned.** External action references in repository workflows now use full immutable commit SHAs, with human-readable release versions retained as comments. The P0 regression test rejects future unpinned workflow actions.
4. **Branch protection is owner-confirmed but not independently API-verified here.** Owner reports the `main` rule is applied to one branch. Verify the exact required status-check names and merge restrictions on PR #94.
5. **Device acceptance remains separate.** A successful cloud build does not establish physical-device runtime, thermal, memory, permission or stable-signing acceptance.

## CI cache correction

The previous Workstation cache key used a weekly prefix and a limited input list. It only considered an exact cache hit reusable, and an invalid exact cache could not be overwritten because GitHub Actions caches are immutable.

The Cortex workflow now:
- includes the Workstation scripts, Cortex foundation assets, safe-exec tools, pinned official-skill source manifest and workflow definition in the input hash;
- creates a unique cache key per workflow run and attempt;
- restores older entries only through a prefix matching the exact source-input hash;
- validates the restored candidate with the checksum manifest and required offline smoke markers before reuse;
- rebuilds when the candidate is missing or invalid, then saves under the current run's unique key.

This removes the stale immutable exact-key dead end while retaining reuse for identical source inputs. It does not replace payload verification at the APK packaging boundary.

## Preview and release configuration

The current Gradle configuration explicitly enforces:

- Cortex preview and legacy Linux preview cannot be enabled together.
- The modern Linux compatibility probe can only be enabled alongside the isolated Linux preview.
- Normal application builds target SDK 35.
- Legacy Linux preview targets SDK 28 and is documented as sideload-only, not a production/Play configuration.
- Modern Linux compatibility probe targets SDK 36 and remains a probe, not a supported Linux delivery.
- Cortex QA builds use a SHA-scoped package suffix unless persistent signing is configured and verified.
- The Cortex workflow produces a run-bound QA artifact. A successful QA artifact is not automatically a public stable release.

## P0 exit criteria

- [x] Record and implement the owner's MIT license decision for original Aksara project code, while preserving third-party license boundaries.
- [x] Map current Android modules, Native Intelligence contracts and preview boundaries.
- [x] Record verified artifact provenance and unresolved binary/notice gaps.
- [x] Correct source-input cache keying and invalid-cache recovery strategy.
- [x] Add regression tests for cache integrity and preview separation.
- [x] Owner confirms branch protection is applied to `main` (required-check enforcement still needs live PR verification).
- [x] Run and inspect the aggregate CycloneDX SBOM/license index artifact; identify all 13 external components whose license text is not embedded.
- [x] Document ML Kit service terms and privacy/metrics implications.
- [x] Verify the Termux terminal-view and terminal-emulator modules are Apache-2.0 using upstream maintainer confirmation.
- [x] Verify the four Google Maven AAR/POM license mappings against resolved metadata and independent third-party notice inventories.
- [x] Add Apache-2.0 text and third-party notices to Android app assets; CI now verifies their presence in the built APK.
- [x] Add reproducible per-file SHA-256 inventory generation for APKs and the Kali rootfs, with dpkg package/source and copyright-document linkage where available.
- [ ] **Distribution license gate:** complete manual source/license/redistribution review for native libraries, rootfs packages, models, fonts, images, archives and bundled tools; expand the Cortex Ubuntu rootfs inventory beyond its current package manifest and payload checksum. This is intentionally deferred from internal P0 closure.
- [ ] **Distribution privacy/legal gate:** confirm published privacy-policy disclosures for ML Kit metrics and SDK network behavior, and obtain qualified legal review of Google terms before public distribution.
- [x] Pin external GitHub Actions in repository workflows to immutable commit SHAs.
- [x] Replace dynamic favicon downloads with deterministic local monogram assets and SHA-256 provenance.
- [ ] **Owner-device release gate:** complete physical-device acceptance and stable-signing review before stable distribution.
