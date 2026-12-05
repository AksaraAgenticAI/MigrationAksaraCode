# P2 Native Runtime and Knowledge Graph Implementation

**Status:** Implementation branch; validation is pending GitHub Actions.
**Baseline:** PR #96 local runtime contracts.
**Target:** Android arm64-v8a, CPU-only, no model weights bundled.

## Implemented in this branch

### llama.cpp

- Pinned source: `ggml-org/llama.cpp@171527522610996f5f0acf12334e185156ca8f44`, verified as tag `b12774`.
- CMake integration lives in `engine:local-inference`; Gradle's Android library native build produces the Aksara JNI bridge.
- Cross-build is restricted to `arm64-v8a`.
- CPU portable flags: `GGML_NATIVE=OFF`, `GGML_OPENMP=OFF`, `GGML_LLAMAFILE=OFF`, `LLAMA_OPENSSL=OFF`, `GGML_BACKEND_DL=OFF`.
- Build pins the same NDK 29.0.13113456 used by the app and enables `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`; CI verifies every native `PT_LOAD` segment is aligned to at least 16 KB.
- GPU/NPU and optional execution providers remain disabled.
- A native smoke executable initializes llama.cpp, prints its system information, and shuts down without opening a model. CI runs this executable on the host and separately compiles its Android ARM64 counterpart in the Release variant, strips debug sections and records final native binary sizes.
- The Kotlin native wrapper is a capability probe only. No model loading, generation, downloading or automatic background work is enabled.

### sherpa-onnx and ONNX Runtime compatibility

- Pinned source: `k2-fsa/sherpa-onnx@38016c6e0622e90bf417c35e8b47e0eb805af417` (v2.0.3).
- Aksara currently uses `com.microsoft.onnxruntime:onnxruntime-android:1.31.1`.
- sherpa-onnx's Android script accepts external ONNX Runtime library and include directories. The build script extracts the exact 1.31.1 AAR, compares byte-for-byte downloads from two independent Maven Central mirrors and records the computed SHA-256, and passes its `libonnxruntime.so` and headers into the sherpa build.
- CI requires the sherpa build's copied `libonnxruntime.so` to be byte-identical to the AAR's copy, checks the JNI library's AArch64 ELF and `DT_NEEDED` entry, and verifies the C API version symbol.
- An Aksara JNI probe calls `SherpaOnnxGetOnnxruntimeVersionStr()`.
- The build does not package a second ONNX Runtime version and does not download the sherpa script's default 1.28.2 runtime.
- TTS build support is enabled; speaker diarization, RKNN, QNN, GPU and NPU are disabled. No speech model is included or downloaded.

### Knowledge Graph

A new `engine:knowledge-graph` Android library module provides:

- Explicit node and edge models with stable IDs, provenance reference and confidence/weight.
- App-private SQLite persistence, indexed by node type/normalized label and edge endpoints/relation.
- Parameterized SQL, transactions, foreign-key constraints and bounded result sizes.
- Deterministic in-memory implementation for unit tests.
- Bounded breadth-first traversal (maximum depth 4, maximum 200 results) with optional relation filters.
- No automatic prompt ingestion, network access, vector database, embeddings, model calls or logging of graph content.

The graph is a relational fact/relationship layer. It does not replace or duplicate the P1 E5-Small vector retrieval path. Any future graph-to-vector integration must use the existing approved P1 storage boundary.

## Native source license and SBOM gate

The new native CI workflow checks out the immutable upstream revisions and their submodules, then runs:

- ScanCode license/copyright/package inventory for llama.cpp, sherpa-onnx, all CMake-fetched sherpa dependency source trees, and the extracted ONNX Runtime AAR.
- Syft CycloneDX SBOM generation for each source/package tree, including a separate artifact for sherpa's transitive build dependencies.
- ARM64 CMake builds, JNI symbol checks, ELF architecture checks, dependency inspection and SHA-256 artifact manifests.

A green scan is necessary but not a legal conclusion. The generated reports must be reviewed for vendored/submodule license obligations, NOTICE files, patent notices, model licenses and redistribution restrictions before any native binary is shipped in the application.

## Explicitly excluded

- GGUF model weights and speech model weights.
- Model download manager or marketplace.
- GPU, NPU, Vulkan, QNN and RKNN execution.
- App UI or provider-routing changes.
- Any modification to Linux/Kali, Cortex, OpenCode, Hermes, gateway routing or existing `engine:voice`.
- APK packaging or release verification in this phase.

## Acceptance gates

- [ ] PR #96 Android Source Checks and Dependency SBOM both green.
- [ ] P2 native ARM64 workflow all jobs green.
- [ ] Review ScanCode inventories and CycloneDX SBOMs, including all vendored/submodule dependencies.
- [ ] Verify sherpa ONNX Runtime AAR checksum and exact binary identity in build artifacts.
- [ ] Verify llama host smoke executes and Android ARM64 JNI/smoke artifacts pass ELF/symbol checks.
- [ ] Verify Knowledge Graph module compiles and all JVM contract tests pass.
- [ ] Owner review of native dependency admission before adding either runtime to the application dependency graph.
- [ ] Device-level ARM64 smoke and model-specific RAM/performance tests before enabling inference or speech models.

## Final APK policy

No APK is built for each phase. One final APK build, payload inventory, duplicate native library check, APK zip alignment and release verification occur only after all P2 integration and dependency approvals are complete; native ELF 16 KB alignment is already checked in this phase.
