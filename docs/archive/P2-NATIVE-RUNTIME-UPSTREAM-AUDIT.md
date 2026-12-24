# P2.2 Native Runtime Upstream Audit

**Status:** Preliminary source and integration audit. No runtime dependency is approved or added by this change.
**Audit date:** 2026-12-05
**Target:** Android arm64-v8a, CPU-first, separately packaged native modules.

## Executive decision

- **llama.cpp:** viable candidate for the local generative inference runtime. Use a full immutable upstream commit, not a floating branch or a release asset of unknown provenance.
- **sherpa-onnx:** viable candidate for offline ASR/TTS/VAD, but its ONNX Runtime packaging is a material integration risk because Aksara currently declares ONNX Runtime Android 1.31.1.
- **Neither dependency is approved for merge yet.** This document records candidate revisions and the remaining blocking evidence. Owner approval is required after the complete dependency/license/SBOM review.

## Candidate source pins

| Component | Candidate revision | Upstream license | Current decision |
|---|---|---|---|
| llama.cpp | `ggml-org/llama.cpp@171527522610996f5f0acf12334e185156ca8f44` (b12774 release commit) | MIT at repository root | Candidate only |
| sherpa-onnx | `k2-fsa/sherpa-onnx@38016c6e0622e90bf417c35e8b47e0eb805af417` (v2.0.3) | Apache-2.0 at repository root | Candidate only |

The llama.cpp pin is an immutable upstream snapshot associated with the b12774 pre-release series; it is not represented as a stable release. The sherpa-onnx pin is the verified v2.0.3 release commit. These pins are for reproducible review; they do not constitute an approval of every vendored component or build artifact.

## llama.cpp findings

- Upstream root license: MIT. Preserve the copyright and permission notice in distributed source/binary notices.
- Upstream Android documentation supports the `arm64-v8a` NDK target.
- The documented portable Android CPU build uses `GGML_NATIVE=OFF`, `GGML_OPENMP=OFF`, `GGML_LLAMAFILE=OFF`, and `LLAMA_OPENSSL=OFF`.
- Do not apply a global `-march` baseline. Use upstream runtime CPU feature detection and only enable optional architecture-specific kernels after verifying their runtime dispatch and fallback.
- Keep the initial native target CPU-only. Do not introduce Vulkan, OpenCL, QNN, RPC, OpenMP or llamafile as part of the first integration.
- The Android module must own JNI loading and native lifecycle. No model weights are bundled in the APK.
- Every GGUF model is a separate artifact review: provenance, SHA-256, model license, redistribution permission, context size and RAM budget.

### Remaining llama.cpp blockers

- [ ] Generate a complete license inventory for the pinned source tree, including vendored and optional components actually compiled.
- [ ] Produce an SBOM and source provenance record for the pinned commit.
- [ ] Validate NDK/CMake version compatibility against this repository's CI toolchain.
- [ ] Build ARM64 in CI and inspect exported symbols, shared-library closure and binary size.
- [ ] Run native smoke tests without model weights.
- [ ] Owner approval before adding the source or compiled library to the app.

## sherpa-onnx findings

- Upstream root license: Apache-2.0. Preserve LICENSE and NOTICE/attribution obligations where applicable.
- Upstream Android documentation supports an `arm64-v8a` build and documents both `libsherpa-onnx-jni.so` and `libonnxruntime.so` output.
- The upstream Android build can package its own ONNX Runtime shared library. This must not be blindly combined with Aksara's existing ONNX Runtime dependency.
- The Aksara app currently declares `com.microsoft.onnxruntime:onnxruntime-android:1.31.1` in `android-native/app/build.gradle.kts`.
- sherpa-onnx release history previously recorded ONNX Runtime updates to 1.28.2 in v1.13.8. This is historical evidence only; the exact ONNX Runtime version used by v2.0.3 must be extracted from the pinned source/build configuration or the native library's exported version function before integration.
- The sherpa C API exposes `SherpaOnnxGetOnnxruntimeVersionStr()`, which can be used in a native compatibility smoke test.
- Prefer a source build with a single, explicitly selected ONNX Runtime provider/version. Do not ship two copies of ONNX Runtime or assume binary compatibility across versions.
- Speech models are separate artifacts with independent licenses, provenance, checksums and redistribution conditions.

### ONNX Runtime compatibility decision

The v2.0.3 Android build script defaults to ONNX Runtime 1.28.2, but it explicitly supports externally supplied `SHERPA_ONNXRUNTIME_LIB_DIR` and `SHERPA_ONNXRUNTIME_INCLUDE_DIR`. Aksara's existing `com.microsoft.onnxruntime:onnxruntime-android:1.31.1` AAR includes the Android shared library and headers. The selected build therefore supplies those exact AAR paths to sherpa-onnx instead of allowing its script to download the default 1.28.2 runtime.

The sherpa build output must contain a byte-identical copy of Aksara's `libonnxruntime.so`; CI verifies this with `cmp`. It also verifies that the sherpa JNI library has an AArch64 ELF header and a dynamic dependency on `libonnxruntime.so`, and that the C API version symbol is exported. This avoids packaging a second ONNX Runtime shared library version.

### Remaining sherpa-onnx acceptance checks

- [x] Resolve the version mismatch at build time by reusing the exact Aksara ONNX Runtime 1.31.1 AAR.
- [x] Add a JNI runtime-version probe using `SherpaOnnxGetOnnxruntimeVersionStr()`.
- [ ] Complete transitive license scan and CycloneDX SBOM for sherpa source, submodules and the ONNX Runtime AAR.
- [ ] Build ARM64 CPU-only JNI/C API libraries in CI and verify ABI/linkage.
- [ ] Run an Android runtime fixture test on a supported ARM64 device before enabling ASR/TTS/VAD.
- [ ] Audit each proposed speech model independently.
- [ ] Owner approval before shipping sherpa binaries or model assets.

## Native build and audit implementation

The P2 implementation branch adds:
- A pinned llama.cpp CMake integration for ARM64 Android, with CPU-only flags and a host-executable smoke target.
- A sherpa-onnx build script that consumes the exact ONNX Runtime 1.31.1 AAR already used by Aksara.
- A JNI probe for the ONNX Runtime version linked into sherpa.
- A native source audit workflow that generates ScanCode license/copyright inventories and CycloneDX SBOMs from pinned upstream source trees and the ONNX Runtime AAR.

These checks are not considered passed until the corresponding GitHub Actions jobs complete successfully and their artifacts are reviewed.

## Aksara-specific compatibility constraints

- Existing P1 E5-Small ONNX inference remains unchanged.
- Existing ONNX Runtime Android dependency is 1.31.1; sherpa integration must explicitly resolve the shared runtime strategy.
- Keep `engine:local-inference` and `engine:speech-local` isolated.
- Do not modify `engine:voice`, gateway routing, Linux/Kali, Cortex, OpenCode or Hermes.
- No model download, background inference, microphone capture or audio playback is introduced by the native runtime dependency PR.
- Keep CPU-first and `arm64-v8a` as the initial supported target; add other ABIs only through separately tested build matrices.

## Required acceptance evidence before dependency merge

1. Immutable source pin and verified upstream release/commit.
2. Complete transitive and vendored license report, including NOTICE/source obligations.
3. SBOM and source provenance.
4. Reproducible Android ARM64 native build.
5. Native library dependency/symbol inventory and ABI checks.
6. Unit/integration/native smoke test results.
7. Binary-size and 16 KB page-size compatibility evidence.
8. Explicit owner approval.

## References

- llama.cpp Android build: https://github.com/ggml-org/llama.cpp/blob/master/docs/build.md
- llama.cpp root license: https://github.com/ggml-org/llama.cpp/blob/171527522610996f5f0acf12334e185156ca8f44/LICENSE
- llama.cpp pinned commit: https://github.com/ggml-org/llama.cpp/commit/171527522610996f5f0acf12334e185156ca8f44
- sherpa-onnx Android build: https://k2-fsa.github.io/sherpa/onnx/android/build-sherpa-onnx.html
- sherpa-onnx v2.0.3 release: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3
- sherpa-onnx pinned commit: https://github.com/k2-fsa/sherpa-onnx/commit/38016c6e0622e90bf417c35e8b47e0eb805af417
- ONNX Runtime Android build: https://onnxruntime.ai/docs/build/android.html
- sherpa ONNX Runtime version API: https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/c-api/c-api.h
