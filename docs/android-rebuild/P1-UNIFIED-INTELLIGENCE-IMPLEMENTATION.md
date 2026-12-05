# P1 Unified Intelligence — Implementation Contract

Status: FOUNDATION IMPLEMENTED · INTEGRATION AND VALIDATION OPEN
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
- Select a multilingual model suitable for Malay and English.
- Verify model, tokenizer, ONNX Runtime and transitive dependency licenses before packaging.
- Pin model/tokenizer revisions and SHA-256 provenance.
- Lazy-load the runtime only when semantic retrieval is requested; never load it during app startup.
- Keep model execution bounded by input length, sequence length, thread count and memory budget.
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
| ONNX embeddings | Lazy CPU-first ONNX runtime, SHA-256 model verification, bounded token input contract, mean pooling and L2 normalization | Reviewed multilingual model + tokenizer pair, tokenizer adapter, pinned artifact hashes/licenses, real model fixture and device memory/latency tests |
| SQLite vector index | Rebuildable encrypted vector store, opaque source IDs, model-version invalidation, bounded cosine top-k | Database instrumentation tests, corruption/recovery tests, production archive lifecycle wiring |
| MCP | Streamable HTTP JSON-RPC initialize, tools/list, tools/call, allowlist and per-call approval gate | Server registration/persistence, schema-level argument validation, SSE interoperability tests, cancellation/redirect/SSRF tests and a real test server |
| Context Intelligence | Coordinator combines bounded history with local vector retrieval and existing privacy checks | Wire coordinator into ChatViewModel/WebBrainBridge request lifecycle, preserve session boundaries and memory toggles, regression-test cloud redaction and source attribution |
| Model Capability Profiler | Empirical latency, first-token latency, fallback rate and sample-count profile from completed local chat records | Add failure observations, context/modality/tool evidence, confidence policy and read-only Adaptive Routing consumption |

The new runtime is deliberately not enabled by default: no model/tokenizer artifacts are packaged, so the current app continues to use its existing retrieval path. The context coordinator and MCP client are core modules, not yet surfaced as user-facing integrations. No provider is probed automatically and no paid calls are triggered.

## Acceptance gates

- Unit tests for tokenizer determinism, embedding dimensions/normalization, cosine ranking and empty/corrupt model handling.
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
