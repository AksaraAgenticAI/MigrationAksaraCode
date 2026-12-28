# P2 Local Intelligence Integration Contract

> **Historical record.** Forge and its tests still read this file, so it stays here, but it is not updated. The plan was carried out: `engine:local-inference` (llama.cpp), `engine:speech-local` (Sherpa ONNX) and `engine:knowledge-graph` are part of the application, and Hermes is gone. The dependency and licence gate is still good practice. The source code and [Features](FEATURES.md) decide what is true.

**Status:** Initial engineering contract; no runtime dependency has been added.
**Baseline:** `main` after the P0 Foundation and P1 Core Intelligence merges.
**Scope:** Local inference and local speech runtime boundaries for the P2 roadmap.

## Goals

Deliver local intelligence as independently testable Android modules without changing existing Linux, Cortex, OpenCode, Hermes, gateway, or current voice execution behavior.

The first P2 integration tracks are:

1. **Local LLM runtime:** llama.cpp, initially CPU-first and ARM64-only.
2. **Local speech runtime:** sherpa-onnx, initially CPU-first and ARM64-only.
3. **Knowledge Graph:** a separate persistence/retrieval layer that reuses approved P1 storage contracts rather than creating a second vector database.
4. **Ecosystem integrations:** Skill Marketplace, MCP connectors, Project Workbench, multimodal and observability, each behind explicit interfaces and feature gates.

## Current repository facts

- Android host: `android-native/app`.
- Existing libraries: `engine:runtime`, `engine:voice`, `engine:avatar`, and `engine:chess`.
- The app already packages E5-Small ONNX assets and runs real ONNX inference in Android Source Checks. This is the P1 embedding path, not a local generative LLM.
- The app uses Android NDK ndk-build for the Termux native integration. The discontinued Studio local diffusion CMake/JNI path was removed in Master Repair; the independent local-inference and speech-local CMake projects remain unchanged.
- Existing `engine:voice` is not to be modified as part of the first sherpa-onnx integration. Add a separate module and adapter boundary.

## Proposed module boundaries

### A. `engine:local-inference`

Owns:
- llama.cpp JNI/C++ build and Kotlin adapter.
- Runtime capability reporting (ABI, available memory, supported backend).
- Model file validation and explicit app-private model selection.
- Inference lifecycle, cancellation, bounded context and memory controls.
- Unit tests for configuration, lifecycle and error mapping.

Does not own:
- Chat UI, provider routing, memory persistence, MCP execution, or model marketplace UI.
- Bundled model weights in the APK.
- Automatic model downloads or background model execution without user action.

Initial build contract:
- Android ABI: `arm64-v8a` only for the first native integration.
- Portable NDK cross-build; `GGML_NATIVE=OFF`.
- CPU baseline first; `GGML_OPENMP=OFF`, `GGML_LLAMAFILE=OFF`, and `LLAMA_OPENSSL=OFF` unless a later reviewed requirement justifies them.
- Optional CPU acceleration must be runtime-detected and have a portable fallback. Do not globally raise the ARM instruction baseline.
- Model files remain separately licensed artifacts. Each model requires its own provenance, SHA-256, usage/license review and size/RAM compatibility record.

### B. `engine:speech-local`

Owns:
- sherpa-onnx JNI/native build and Kotlin adapter.
- Explicit offline ASR/TTS/VAD capability interfaces.
- Audio stream lifecycle, cancellation and bounded buffer handling.
- Tests for permission-independent configuration and deterministic audio fixtures.

Does not own:
- Existing remote voice/provider behavior.
- Existing `engine:voice` implementation or its UI.
- Bundled speech models until their individual license, provenance, size and redistribution terms are reviewed.

Initial build contract:
- Android ABI: `arm64-v8a` only for the first native integration.
- CPU-only baseline; no GPU/NPU backend in the first slice.
- Prefer building pinned upstream source over importing opaque prebuilt shared libraries.
- sherpa-onnx's ONNX Runtime linkage must be checked against the app's existing ONNX Runtime version before any dependency or binary is admitted. Avoid shipping duplicate or ABI-incompatible ONNX Runtime libraries.

## Dependency and licensing gate

No upstream source, Maven artifact, binary, model, or transitive dependency may be merged into the application until its PR includes:

1. Exact upstream repository, immutable tag/commit and artifact hashes.
2. Top-level license and all relevant subproject/transitive licenses.
3. Required NOTICE, attribution, source-distribution and patent obligations.
4. Android ABI/API and NDK/CMake compatibility evidence.
5. Binary size, duplicate native library and 16 KB page-size compatibility checks where applicable.
6. Security/provenance review and SBOM/notice updates.
7. Explicit owner approval before the dependency is merged.

Initial upstream observations (not blanket clearance):
- llama.cpp's upstream root LICENSE is MIT. This does not automatically clear optional backends, vendored subprojects, model weights or model-specific terms.
- sherpa-onnx's upstream root LICENSE is Apache-2.0. Its Android build documentation describes native Android builds and packages ONNX Runtime alongside sherpa JNI; exact pinned source and dependency closure still require review.
- Model licenses are independent from runtime-library licenses.

## Integration sequence

### P2.1 - Local runtime contracts
- [x] Add isolated `engine:local-inference` and `engine:speech-local` Android library modules.
- [x] Define local inference and local speech interfaces, capability models and stable error types.
- [x] Add deterministic fake implementations and JVM contract tests for lifecycle, capability and error mapping.
- [x] Register both modules in Gradle and run their unit-test tasks in Android CI.
- [x] Change PR validation to Kotlin compilation and JVM tests without per-phase APK packaging.
- [x] Do not add native runtime dependencies or model weights in this slice.

### P2.2 - llama.cpp native runtime
- [x] Pin the verified b12774 upstream commit and portable CPU/ARM64 build flags.
- [x] Add the CMake/JNI bridge to the isolated local-inference module.
- [x] Add a host-executable smoke target and Android ARM64 JNI/smoke targets.
- [x] Add CI ELF, JNI symbol and dependency inspection.
- [ ] Complete ScanCode/Syft transitive source audit and review the generated artifacts.
- [ ] Obtain explicit owner approval before adding the module to the app dependency graph.
- [ ] Add model loading only after separate model approval and memory-budget tests.

### P2.3 - sherpa-onnx local speech
- [x] Pin v2.0.3.
- [x] Resolve ONNX Runtime compatibility by building against Aksara's exact ONNX Runtime Android 1.31.1 AAR and comparing the artifact across independent Maven mirrors.
- [x] Add a JNI version probe and ARM64 C API/JNI build checks.
- [ ] Complete ScanCode/Syft transitive source audit and review the generated artifacts.
- [ ] Pass ARM64 native build/linkage CI.
- [ ] Run an Android runtime fixture test on a supported ARM64 device before enabling ASR/TTS/VAD.
- [ ] Audit each proposed speech model independently.

### P2.4 - Knowledge Graph and ecosystem
- [x] Add the isolated knowledge-graph module, SQLite node/edge schema, bounded BFS traversal and deterministic JVM tests.
- [x] Keep graph persistence relational and separate from P1 vector storage; no second vector database is introduced.
- [ ] Connect graph facts to P1 retrieval through an explicit adapter after the P1 storage contract is reviewed.
- [ ] Keep MCP connector permissions explicit and least-privilege.
- [ ] Isolate marketplace/workbench integrations from execution engines.
- [ ] Add observability without logging prompts, secrets, audio or personal content by default.

## CI acceptance policy

- Every PR: lint, unit tests and compile/source checks relevant to changed modules.
- Native integration PRs: reproducible ARM64 build, ABI inspection, symbol/dependency inventory, native smoke tests and license/provenance checks.
- Cross-module integration PRs: targeted integration and regression tests.
- No APK release build or installation acceptance per phase.
- One final APK verification only after all P2 modules and full-system integration are complete.

## Protected paths

The first P2 slices must not modify:
- Existing Linux/Kali runtime and its workflows.
- Cortex/Workstation runtime and packaging.
- OpenCode integration.
- Hermes integration.
- Existing `engine:voice` behavior.
- Gateway provider routing, unless a separately reviewed interface change requires it.

Any proposed exception requires a separate, explicit review.

## Exit criteria for this contract

- [x] Current module and ONNX Runtime baseline recorded.
- [x] Separate local inference and local speech boundaries defined.
- [x] Dependency, licensing and model-artifact approval gates defined.
- [x] Protected components and paths recorded.
- [ ] Owner review of the proposed module boundaries.
- [ ] Separate upstream dependency audits completed before native dependencies are introduced.
