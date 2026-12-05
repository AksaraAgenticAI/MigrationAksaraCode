# P1 Unified Intelligence — Implementation Contract

Status: ENGINEERING HARDENING IN PROGRESS · DEVICE ACCEPTANCE DEFERRED
Branch: `feature/p1-unified-intelligence-2026-12-05`
Base: `main` after P0 merge `6db1a0df2f9849951668cb6853fa83e6c0c8dbb7`.

## Locked scope

P1 contains five modular workstreams:

1. ONNX embeddings.
2. SQLite vector index.
3. MCP integration.
4. Context Intelligence.
5. Model Capability Profiler.

Architecture target: **10 AI · 1 Otak**. Reuse the existing shared memory, provider routing and execution contracts. No duplicate inference engine, no parallel canonical memory store, no unnecessary UI changes.

## Existing implementation to preserve and extend

- `ContextPolicy`: bounded request-local history selection, Malay/English concept aliases, correction and follow-up preservation.
- `NativeEpisodicMemory`: retrieval from the existing encrypted conversation archive; local excerpts are excluded from cloud history.
- `NativeSemanticRetrieval`: current opt-in remote semantic ranking of approved skill topics. This is not a local ONNX embedding runtime and must not be silently replaced or widened to private data.
- `SessionContextStore` and `SessionStore`: Android Keystore AES-GCM encrypted canonical memory and conversation storage. Preserve their existing file formats and downgrade compatibility.
- `P3Intelligence`: current provider-advertised capability manifest parsing. It is not yet an empirical model capability profiler.
- `ChatApi` and existing OkHttp client: shared transport foundation. Preserve current endpoint routing, bounded requests, cancellation and no-redirect policy.

## Implementation sequence

### P1.1 — ONNX embedding runtime
- Selected model: `intfloat/multilingual-e5-small` (MIT), multilingual retrieval model with 384-dimensional embeddings.
- Selected upstream ONNX artifact: `onnx/model_O4.onnx` at immutable revision `ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3`, SHA-256 `4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0` (upstream listing: 235 MB).
- Paired tokenizer: upstream `onnx/tokenizer.json` at the same revision, SHA-256 `0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39` (upstream listing: 17.1 MB).
- Tokenizer adapter uses a project-built Hugging Face Rust `tokenizers` 0.22.1 JNI library, with `jni` 0.21.1. It reads only the verified local JSON file; no Hub resolver or remote tokenization is used.
- The tokenizer JNI library is built for Android ARM64 with NDK 29 and an explicit `-Wl,-z,max-page-size=16384` linker argument. The obsolete prebuilt DJL Android tokenizer was rejected because its published binary is not 16 KB page aligned.
- Apply E5's required `query: ` and `passage: ` prefixes according to embedding purpose.
- Bundle the pinned model/tokenizer in generated APK assets at build time; verify both SHA-256 values before packaging and again while copying to app-private storage on first use. No device-side network download is permitted.
- Lazy-load runtime/tokenizer only when semantic retrieval is requested; never load or download them during app startup.
- Keep execution bounded by 256 tokens, CPU thread count and a 256 MiB ONNX file ceiling. Require at least 768 MiB available system memory before initializing the model; peak RAM and ARM64 execution still require device measurement.
- No model training and no fabricated embedding output. Missing/corrupt model assets must degrade to the existing retrieval path.

### P1.2 — SQLite vector index
- Use one versioned SQLite index as a rebuildable derived index, not a second canonical memory store.
- The existing encrypted conversation/memory archive remains authoritative.
- Store no plaintext private message content in the vector index. Encrypt embedding payloads at rest with an Android Keystore key; use opaque source IDs and schema/model-version metadata.
- Support transactional upsert, deletion, model-version invalidation, bounded top-k cosine search and full index rebuild from eligible existing records.
- Respect memory settings and existing privacy filters. Never index private, excluded, incomplete or recalled-local-only content.

### P1.3 — MCP integration
- Add a bounded MCP client using the existing transport stack where possible.
- Support explicit server registration, protocol negotiation, tools/list and user-approved tools/call.
- Validate endpoint scheme/host, response sizes, timeouts, JSON-RPC IDs and tool schemas.
- No arbitrary shell, filesystem, credential access or automatic execution. Tool calls require explicit user approval and use an allowlist.
- No new paid service or secrets.

### P1.4 — Context Intelligence
- Extend, do not replace, `ContextPolicy` and `NativeEpisodicMemory`.
- Combine recent turns, corrections, encrypted episodic recall and local vector retrieval under one bounded context budget.
- Keep source attribution and distinguish recalled history from current runtime facts.
- Preserve cloud-history redaction and the existing memory opt-in/owner preference.

### P1.5 — Model Capability Profiler
- Separate advertised capabilities from empirically observed capabilities.
- Record bounded, privacy-safe measurements for provider/model identity, supported modalities/tools, success/failure class, latency and context limits only when verified.
- Use confidence/sample thresholds; unknown remains unknown.
- Feed Adaptive Routing through a read-only profile contract first. Do not bypass quota/authentication rules, force paid providers, or switch providers mid-stream.

## Current implementation status

| Workstream | Implemented on this branch | Remaining before P1 can be called complete |
|---|---|---|
| ONNX embeddings | Lazy CPU-first ONNX runtime; E5-Small model/tokenizer bundled as generated APK assets and hash-pinned; app-private verified copy with SHA-256 and atomic publication; project-built ARM64 Hugging Face JNI tokenizer with 16 KB linker alignment; query/passage prefixes; bounded token input, mean pooling and L2 normalization | Add deterministic ONNX fixture/output-shape tests; ARM64 memory/latency/thermal acceptance remains device-only |
| SQLite vector index | Rebuildable encrypted vector store, opaque source IDs, model-version invalidation, bounded cosine top-k; wired to ChatViewModel session retrieval, archive rebuild and completed-turn incremental indexing; derived vectors cleared when memory is disabled | Database instrumentation tests, corruption/recovery tests and archive deletion/restore lifecycle regression tests |
| MCP | Streamable HTTP JSON-RPC initialize, tools/list, tools/call, allowlist and per-call approval gate; bounded JSON Schema argument validation; cancellation propagation; redirect blocking; bounded SSE event parsing | Server registration/persistence, protocol fixture server, SSRF edge-case tests and end-to-end approval tests |
| Context Intelligence | Coordinator is wired into ChatViewModel/WebBrainBridge request lifecycle; it combines bounded history with local semantic matches and paired assistant turns; archive remains canonical; local-only/private turns are filtered; memory OFF clears derived vectors | Session restore/deletion regression tests, cloud redaction/source-attribution tests and full-device behavior verification |
| Model Capability Profiler | Empirical latency, first-token latency, fallback rate and sample-count profile from completed local chat records | Add failure observations, context/modality/tool evidence, confidence policy and read-only Adaptive Routing consumption |

The E5 runtime is integrated but remains lazy and resource-gated. The APK carries approximately 252 MB of model/tokenizer source assets before APK compression; first use only copies and verifies those bundled assets into app-private storage. If storage or memory requirements are not met, the existing bounded context path remains in use. Actual ONNX inference, tokenizer parity and peak-memory/thermal behavior still require fixture and ARM64 device validation. The MCP client remains a core module without user-facing server registration. No provider is probed automatically and no paid calls are triggered.

## Acceptance gates

- Unit tests for tokenizer input contracts, embedding dimensions/normalization, cosine ranking and empty/corrupt model handling; native tokenizer parity fixture on ARM64.
- SQLite migration, encryption-at-rest, atomic upsert/delete, rebuild and model-version invalidation tests.
- MCP protocol, schema validation, timeout, oversized response, SSRF/redirect and approval-gate tests.
- Context budget, correction priority, memory-disabled, privacy redaction and source-attribution regression tests.
- Profiler tests distinguish configured/advertised from empirically verified capability and reject low-sample confidence.
- Android source checks, Kotlin/JVM tests, dependency/SBOM/license checks and regression suites pass per PR.
- No final APK installation or physical-device acceptance until all P2 work is complete; targeted tests remain required for database migration, memory persistence, native runtime and execution security.

## Explicit exclusions

- No UI redesign or new dashboard as part of P1.
- No changes to stable Linux, Cortex, OpenCode or Hermes execution engines.
- No replacement of the existing encrypted memory archive.
- No new task engine, autonomous shell execution, model training or unbounded agent loop.
- P2 local inference, local model catalog, Skill Marketplace, MCP marketplace/connectors UI, Project Workbench, multimodal expansion and observability remain P2.
- No Google Play/public-release readiness claim.
