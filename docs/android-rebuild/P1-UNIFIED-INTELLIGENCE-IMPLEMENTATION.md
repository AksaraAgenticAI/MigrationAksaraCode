# P1 Unified Intelligence — Implementation Contract

> **Historical record.** Forge and its tests still read this file, so it stays here, but it is not updated. The work was merged long ago. The parts that remain are described in [Session storage and recall](../SESSION_STORAGE_AND_EPISODIC_RECALL.md) and [Shared Brain and gateway access](../UNIFIED_BRAIN_AND_GATEWAY_AUTH.md). The source code and [Features](../FEATURES.md) decide what is true.

Status: ENGINEERING IMPLEMENTATION COMPLETE · AUTOMATED VALIDATION PENDING · DEVICE ACCEPTANCE DEFERRED
Branch: `feature/p1-unified-intelligence-2026-12-05`
Base: `main` after P0 merge `6db1a0df2f9849951668cb6853fa83e6c0c8dbb7`.

## Locked scope

P1 contains five modular workstreams:

1. ONNX embeddings.
2. SQLite vector index.
3. MCP integration.
4. Context Intelligence.
5. Model Capability Profiler.

Architecture target: **Adaptive AI**. Reuse the existing shared memory, provider routing and execution contracts. No duplicate inference engine, no parallel canonical memory store, no unnecessary UI changes.

## Existing implementation to preserve and extend

- `ContextPolicy`: bounded request-local history selection, Malay/English concept aliases, correction and follow-up preservation.
- `NativeEpisodicMemory`: retrieval from the existing encrypted conversation archive; local excerpts are excluded from cloud history.
- `NativeSemanticRetrieval`: current opt-in remote semantic ranking of approved skill topics. This is not a local ONNX embedding runtime and must not be silently replaced or widened to private data.
- `SessionContextStore` and `SessionStore`: Android Keystore AES-GCM encrypted canonical memory and conversation storage. Preserve their existing file formats and downgrade compatibility.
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
- Add a bounded Streamable HTTP MCP client and encrypted owner-managed server registry.
- Support registration/persistence, protocol negotiation, paginated tools/list and user-approved tools/call.
- Enforce HTTPS in production, public-address DNS resolution, redirect blocking, response bounds, cancellation, session validation, SSE response parsing and fail-closed argument schemas.
- No arbitrary shell, filesystem, credential access or automatic execution. Tool calls require explicit user approval and use an allowlist.
- No new paid service or secrets.

### P1.4 — Context Intelligence
- Extend, do not replace, `ContextPolicy` and `NativeEpisodicMemory`.
- Combine recent turns, corrections, encrypted episodic recall and local vector retrieval under one bounded context budget.
- Keep source attribution and distinguish recalled history from current runtime facts.
- Preserve cloud-history redaction and the existing memory opt-in/owner preference.

### P1.5 — Model Capability Profiler
- Separate advertised capabilities from empirically observed capabilities.
- Persist bounded, privacy-safe success/failure observations with provider/model attribution only when the selected identity is actually known; report latency, fallback, and actually observed tools/evidence. Unattributed failures remain stored but are not misassigned to a model.
- Use confidence/sample thresholds; modalities and context limits remain unknown until directly verified.
- Expose high-confidence empirical hints to Adaptive Routing through a read-only contract; never mutate routing or trigger provider calls. Do not bypass quota/authentication rules, force paid providers, or switch providers mid-stream.

## Current implementation status

| Workstream | Implemented on this branch | Remaining before P1 can be called complete |
|---|---|---|
| ONNX embeddings | Lazy CPU-first ONNX runtime; E5-Small model/tokenizer bundled as generated APK assets and hash-pinned; APK entry hashes checked; app-private verified copy; ARM64 Rust JNI tokenizer with 16 KB alignment; output tensor shape policy and query/passage prefix tests; host CI performs real ONNX inference with the same ONNX Runtime version as Android | Android ARM64 execution, native tokenizer parity and peak RAM/thermal/latency acceptance remain device-only |
| SQLite vector index | Rebuildable SQLite index with opaque SHA-256 source IDs, AES-GCM encrypted float payloads via Android Keystore, bounded cosine top-k, model-version invalidation and memory-OFF clearing; AES-GCM envelope/tamper tests and fake-index orchestration tests | Actual Android SQLite/Keystore persistence, corruption/recovery and app lifecycle acceptance require Android runtime/device validation |
| MCP | App-facing MCP integration service manages encrypted AES-GCM server registrations, live client lifecycle and approved calls; Streamable HTTP JSON-RPC initialize, paginated tools/list, tools/call; explicit allowlist and approval; fail-closed schema validation; safe DNS/SSRF policy; no redirects; bounded SSE parsing, cancellation, response/session bounds; MockWebServer end-to-end fixture tests | CI must confirm protocol and security fixtures pass; no UI/marketplace added in this P1 scope |
| Context Intelligence | Coordinator is wired into ChatViewModel request lifecycle; uses bounded history plus top-k local retrieval, keeps user/assistant pairs, tags recalled archive excerpts as historical, enforces one combined character budget, filters private/local-only/incomplete turns, and clears derived vectors when memory is OFF; fake-index integration tests cover rebuild, privacy and provenance | Real encrypted archive restore/deletion and Android lifecycle behavior remain device/runtime acceptance |
| Model Capability Profiler | Encrypted message records persist bounded failure class; profiles report success/failure counts, latency, fallback, observed tools/evidence and confidence; high-confidence read-only routing hints exposed through P3Intelligence; tests cover failure weighting and confidence thresholds | No modality/context-limit claim is made without direct evidence; CI must confirm profiler tests pass |

The E5 runtime is lazy and resource-gated. The APK carries approximately 252 MB of model/tokenizer source assets before APK compression; first use only copies and verifies those bundled assets into app-private storage. CI verifies both APK asset hashes and performs real host CPU ONNX inference with multilingual fixtures, while Android ARM64 peak-memory/thermal behavior remains device-only. MCP server registrations and bearer tokens are encrypted at rest; this P1 scope adds no registration UI or marketplace. No provider is probed automatically and no paid calls are triggered.

## Dependency and license inventory

- The resolved Android CycloneDX SBOM inventories 213 components: six Aksara-owned modules and 207 external components.
- Full Android dependency license texts are packaged in `android-native/app/src/main/assets/licenses/THIRD-PARTY-LICENSES.txt`.
- The locked Rust dependency graph contains 80 crates. Full Rust license texts are packaged in `android-native/app/src/main/assets/licenses/THIRD-PARTY-RUST-LICENSES.html`, generated with pinned cargo-about 0.9.3 from Cargo.lock.
- Aksara-owned Android modules ship the repository MIT license at `licenses/AKSARA-MIT.txt`. The Termux terminal-emulator and terminal-view 0.118.0 components are attributed to the upstream Apache-2.0 library exception, with the source and full Apache text included.
- Eleven Google ML Kit / Android SDK dependency entries declare upstream terms that are not embedded in CycloneDX. Their official URLs and affected package versions are shipped in the app's license source notices; current upstream terms still require qualified legal review before distribution.
- The SBOM workflow regenerates both license bundles from resolved dependency metadata, commits them to this PR branch, and byte-compares the packaged copies against the generated reports.

## Acceptance gates

- Unit tests cover tokenizer inputs, ONNX output shapes, vector math and authenticated encryption; CI runs real E5 CPU inference and verifies APK asset hashes.
- Context orchestration tests cover rebuild eligibility, memory-OFF clearing, privacy filters, source attribution and combined context budget.
- MCP MockWebServer tests cover initialize, SSE, tool discovery/call, schema, allowlist and approval; pure tests cover DNS/SSRF policy, redirect-safe origin policy, registry codec and AES-GCM token confidentiality/tamper rejection.
- Profiler tests cover success/failure weighting, latency/fallback, observed tool/evidence metadata and confidence-gated read-only routing hints.
- Android source checks, Kotlin/JVM regression suites, native ELF 16 KB alignment, APK zipalign, APK inventory and dependency/Rust SBOM/license checks must pass on the current PR head.
- Device-only acceptance: actual Android Keystore + SQLite lifecycle, ARM64 ONNX/JNI parity, installation/offline behavior, peak RAM, latency, battery and thermal behavior. No physical phone test is part of this PR.

## Explicit exclusions

- No UI redesign or new dashboard as part of P1.
- No changes to stable Linux, Cortex, OpenCode or Hermes execution engines.
- No replacement of the existing encrypted memory archive.
- No new task engine, autonomous shell execution, model training or unbounded agent loop.
- P2 local inference, local model catalog, Skill Marketplace, MCP marketplace/connectors UI, Project Workbench, multimodal expansion and observability remain P2.
- No Google Play/public-release readiness claim.
