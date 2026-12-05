# P0 Foundation Audit

**Review date:** 2026-12-05  
**Reviewed ref:** `main` (live repository state at review time)  
**Implementation branch:** `audit/p0-foundation-2026-12-05`

This document records the P0 foundation review and the changes made on the implementation branch. It is not a claim that every third-party component has received a complete legal or binary-level audit.

## Executive result

| Area | Result | Notes |
|---|---|---|
| Repository licensing | **MIT selected and added** | Root `LICENSE` applies to original Aksara project code; third-party components retain their own licenses and notices. |
| Architecture/dependency map | **Documented** | Android host, engine modules, Native Intelligence boundaries, Cortex/Workstation payload and preview build split are mapped below. |
| Native Intelligence contracts | **Reviewed** | Existing local episodic archive and remote opt-in semantic retrieval are distinct. No new memory database or model runtime was added. |
| Third-party provenance | **Partially verified** | Several important artifacts have pinned revisions/checksums; dynamic provider favicons and complete transitive dependency notices remain open. |
| CI cache integrity | **Improved** | Workstation cache is now source-input keyed, per-run immutable, reusable through a restore prefix, and validated before use. |
| Preview/release separation | **Reviewed** | Gradle enforces Cortex/Linux preview mutual exclusion and keeps the legacy Linux SDK 28 configuration separate from the normal SDK 35 build. |
| Repository protection | **Owner action required** | Branch protection/ruleset settings cannot be changed by this workflow. |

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

The current implementation is an integration layer, not yet the full proposed future architecture named “10 AI · 1 Otak”.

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

This is a direct-declaration map, not a full resolved transitive dependency inventory. A generated SBOM and Gradle dependency verification metadata remain recommended before a production distribution.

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

### Gaps that remain open

1. **Provider favicons are not reproducible assets yet.** `tools/bundle_provider_favicons.py` downloads icons from Google's favicon service at build time without a pinned content digest. It falls back to a transparent placeholder on failure. This is not an execution-critical binary, but it can make resource output vary between builds. Replace with reviewed, locally pinned assets and provenance records in a separate focused change.
3. **Complete binary and notice inventory remains incomplete.** The current CI verifies several high-impact artifacts, but this review did not independently extract and inspect every native library, rootfs package, model, font, image, archive and transitive Maven artifact. Do not describe this as a complete SBOM or legal clearance.
4. **GitHub Actions are referenced by version tags** such as `@v4`, not immutable commit SHAs. Dependabot tracks Actions, Gradle and gateway npm updates, but immutable SHA pinning and review of each upstream action remain hardening work.
5. **Repository ruleset is an owner-side task.** The existing CI audit records the need for required PR checks and blocked force-push/deletion. This implementation does not claim those settings are enabled.
6. **Device acceptance remains separate.** A successful cloud build does not establish physical-device runtime, thermal, memory, permission or stable-signing acceptance.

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
- [ ] Owner enables and verifies the `main` branch ruleset and required status checks.
- [ ] Generate and review a complete resolved-dependency SBOM and third-party notice bundle.
- [ ] Pin GitHub Actions to reviewed immutable commit SHAs.
- [ ] Replace dynamic favicon downloads with pinned, reviewed assets.
- [ ] Complete physical-device acceptance and signing review before stable distribution.
