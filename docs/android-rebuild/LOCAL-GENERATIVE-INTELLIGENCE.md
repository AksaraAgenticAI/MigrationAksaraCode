# Local Generative Intelligence — phase 5

Baseline: Intelligence Deepening PR #138 merged as fe587a1. Reuse engine:local-inference and its existing immutable llama.cpp pin 171527522610996f5f0acf12334e185156ca8f44 (b12774); do not import the historical separate Neural app or duplicate E5/graph, memory, routing, or Cortex. Existing JNI exposes system info only, current app has no local-inference dependency. Previous Neural Qwen3 0.6B Q8_0 and Q4_K_M host results are historical candidate evidence, not current approval or benchmark.

## First implementation slice

Native CPU-only generation core: serialized owner, RAII model/context/sampler lifetime, cancellable model load and CPU decode, explicit 512–2048 context, 1–4 threads, bounded prompt/output, real tokenizer/prefill/sample/decode, no implicit KV persistence, no network. Input must already be formatted for the chosen model; no arbitrary template fallback. Native boundary assumes caller's model integrity and RAM admission. No application route is enabled. Host smoke tests unloaded/invalid/cancelled paths; optional CLI accepts an externally verified absolute GGUF path and formatted prompt for two actual inference passes. Default CI downloads source only, not weights. Existing P2 native workflow now runs llama ARM64 checks for this phase and builds/inspects the generation smoke executable, including 16 KiB alignment. Other P2 jobs unchanged.

## Remaining gates

1. Verify pinned native compilation and audit dependency/license/SBOM closure.
2. App-private model selection, immutable model manifests, streaming hash/GGUF validation and RAM/thermal budget. No automatic model downloads or APK weights; owner approval of model artifact required.
3. Kotlin/JNI load/generate/unload, cancellable UTF-8 streaming and lifecycle tests. No fake answer on failure.
4. Actual model chat template and Malay/English quality fixtures with host real generation, context rejection, cancellation and reload evidence.
5. Integrate into existing Main Chat lifecycle, canonical context and scheduler with explicit local-only execution and no silent cloud fallback. Preserve visual design, BYOK/Adaptive and Cortex. No standalone chatbot or Ubuntu dependency.
6. ARM64 native packaging/license/16 KiB validation, real device memory/thermal/latency/airplane-mode checks and final Forge verification. Device acceptance is separate.

Implementation is not an active offline chat feature yet; no real weight-based generation or device proof in this first commit.

## Second slice: verified model admission and JNI lifecycle

Single-file app-private GGUF header/version, bounded streaming SHA-256 and canonical path verification; reject split files and symlink aliases. File integrity is not publisher approval or full parser validation. RAM admission uses a conservative heuristic with an explicit reserve; fail closed on unavailable/severe thermal status, memory pressure or insufficient capacity. Kotlin process-wide owner serializes native calls, ticketed cancellation is signaled before releasing a joined worker, no detached jobs; JNI returns bounded raw UTF-8 bytes and token counts, validates request identity, exports all seven symbols for ARM64 CI. No Android app packaging or actual model catalog yet. Streaming callback and real model tests remain separate. Private model directory must be immutable during verification/load; import workflow and architecture-specific memory admission still need integration.

## Third slice: token streaming

Stable private native JNI names with internal wrappers, real per-token byte callback on inference worker, strict incremental UTF-8 decoder preserving split code points, terminal stream/final text agreement and bounded fresh thread cap. Malformed/truncated UTF-8 fails rather than fabricating text. Default interface remains compatible with existing fake tests; CPU engine overrides streaming. No production chat integration or weight-based evidence yet.

## Fourth slice: model import and Android resource adapter

Explicit stream import uses owner-supplied pinned revision, source, license, size and SHA-256, stages in private no-backup storage, verifies exact byte count/digest/header, atomically publishes a content-addressed GGUF and never silently overwrites a damaged model. No download or model selection. Android memory/thermal/CPU snapshots are implemented without Cortex. Still require approved model-specific memory estimates, packaging and Main Chat integration. The single private-root writer contract must be preserved by future management UI; manifest provenance fields alone are not approval or redistribution clearance.

## Fifth slice: model-native chat formatting and real model fixture

Use the loaded model's own llama.cpp-supported chat template; fail closed on missing or unsupported template. Preserve raw prompt mode only for explicit callers. Existing historically verified Qwen3 0.6B Q8_0 immutable revision/hash is a synthetic CI fixture, not a production selection or distributed asset. Host evaluation verifies nonempty actual generation, token bounds, streamed/final byte equality, callback cancellation, recovery and reload. Scoped llama source ScanCode/Syft audit uses the existing audit script without running unrelated sherpa jobs. Final license review and measured quality/device gates remain separate.

## Sixth slice: Main Chat private route

Default build excludes the native inference module. Opt-in -PaksaraLocalGenerative=true uses a separate compile-time adapter for the existing module, not a second chat or memory store. Explicit /local text is dispatched before cloud/personal transport, summary, reflection or MCP; unavailable runtime/model is a local error, never automatic cloud fallback. Original local messages and interrupted turns are excluded from later cloud history. Reuse ContextPolicy selection, existing scheduler, stream coordinator, request lifecycle and encrypted SessionStore. Native worker emits deltas to the owning coroutine; resident weights released after each explicit turn. Activation API is process-local and requires an approved manifest/stream; no UI, production model or auto-download added. Actual device integration, model picker/activation surface and model-specific quality/latency acceptance are still open. CI compiles both default and opt-in adapter.

## Seventh slice: legacy and cancellation boundaries

Explicit local turns (including orphaned/partial turns) are stripped from legacy Main Chat and Voice history and final cloud serialization as well as the existing native cloud filter. A cancelled renderer consumer drains accepted queued deltas on the owning coroutine before final persistence; no detached native work. Added direct serialization regressions. No claim of production activation or model quality until new CI/real-model evidence is reviewed.

## Checkpoint 4: download and activation backend, artifact review

Owner approved runtime embedded in APK and on-demand GGUF download through Adaptive AI; UI design is explicitly deferred. Production model selection remains unlocked. LocalModelCatalog starts empty, only reviewed immutable Hugging Face entries are eligible. LocalModelDownload restricts HTTPS redirects, exact manifest size and bounded transfer timeouts; no credentials or arbitrary URL entry. Existing atomic private store reports transfer progress and verifies digest before publishing. LocalModelManager persists explicit selection (ID/revision/digest/context) across restart, separates installation and activation, and prevents selected-model removal. Activation reloads and revalidates SHA-256 on every local turn. No UI, no automatic download, no production default-on change. A future approved catalog and UI are necessary for user access.

Verified green head f43965e: Android Source Checks 48201325535, Native ARM64 48201325487, SBOM 48201325475. Native artifact 16237281388 ZIP SHA256 3f545a15eb4741ef78aedb0789f0f4bd02d044ab83f4dd525f02c0078d2c5f83; CRC and all seven internal hashes verified. ARM64 JNI 8,176,576 bytes, SHA256 ebef9d83110c0d4519f77bb70ff36f22a3edbbaa508058b86a0f6761f81cc4c9; dynamic dependencies only libandroid, liblog, libm, libdl, libc. Host fixture produced two real 10-token outputs (25 input tokens, 33 output bytes); streaming/cancellation/recovery/reload passed. Not quality or device performance evidence. Source artifact 16236698827 ZIP SHA256 3bff1bb2041366f3f37527b815b8a07d9b4388b72d5114d59e26eae9cd57beb8 verified; ScanCode 5219 entries (4721 files, 498 directories), zero scan errors; Syft 321 components. Broad source scope includes UI, vocabulary assets and unused backends with unrelated license expressions (e.g. SYCL, OpenVINO, upstream UI lockfiles). Do not treat whole-tree SBOM as shipped-binary closure. Exact root MIT license at pinned revision is included in optional library assets; additional compiled-source/header license attribution review remains required. New CI verifies actual default and opt-in APK payload separately: no GGUF or smoke executables, ARM64 JNI only, 16 KiB alignment, all seven JNI symbol names and exact root notice. This is debug packaging evidence, not release APK/device acceptance. Latest CI pending.
