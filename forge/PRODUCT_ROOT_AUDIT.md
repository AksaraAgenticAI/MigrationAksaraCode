# Aksara product roadmap and full root audit

Owner direction, 9 December 2026 MYT: lock the agreed post-Forge roadmap and begin. This record is the initial product audit, not a new Forge subsystem or a claim of full completion.

## Locked order
1. Aksara Forge foundation (merged PR #135).
2. Full Root Audit (active).
3. Architecture & Core Refactoring.
4. Intelligence Deepening.
5. Local Generative Intelligence.
6. Performance Engineering.
7. Production Readiness.

Audit first, evidence first, changes second. Preserve canonical ownership, existing behavior, global design, privacy and release/cache contracts. No parallel brain, new runtime, UI change, dependency removal, provider spend or merge is authorized by this record. Architecture repairs must be justified by verified findings; later roadmap items require their own scoped work.

## Baseline and method
Product source pinned to merge commit 5967b0038c9aac8bca9696f183e73880ad37b8d3 (PR #135). Read AGENTS.md, Forge README, Constitution, root-audit skill, ROOT_AUDIT.md and CLOSURE.md. Historical F01–F28 and final PR acceptance are input evidence, not current defect counts. The previous verified emulator capture, compiler IR, JVM graph and behavioral tests are baseline evidence for the PR checkout only. Use the existing Forge CI reports on this audit branch to refresh inventory, symbol/type and test-impact evidence; no checkout execution in this initial connector review.

## First source trace: ChatViewModel
Path: android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt; blob 65de3535e311daea868c2a7b9212b9b99ce976ba. Source retrieved in full, 1672 newline-separated lines including trailing newline. Related source: feature/chat/UnifiedContextEngine.kt and core/embedding/OnnxTextEmbeddingRuntime.kt under the same Java root.

| ID | Evidence / risk | Status and next verification |
|---|---|---|
| P01 | E2 structural observation: send spans lines 456–1373, owns request admission, attachments, runtime dispatch, stream, semantic recall, summary, reflection, cancellation and durable finalization. Historical Forge F23 supports hotspot prioritization, not defect proof. | Open: map subflows using IR + test impact; preserve request/assistant identity, ordering and partial response. Extract only independently testable ownership boundaries later. |
| P02 | E2 resource-lifecycle candidate: lines 87–105 and 217–240 own and lazily cache UnifiedContextEngine; no onCleared override or explicit unifiedContextEngine.close call identified in the retrieved ViewModel. UnifiedContextEngine implements Closeable and closes embeddingRuntime; OnnxTextEmbeddingRuntime lazily owns a native OrtSession and closes it in its synchronized close method (176 onward). | High priority investigation, not measured leak. Trace other ownership/release paths and ViewModel scope; test active/cancelled embedding and repeated recreation before proposing close strategy. Do not close during in-flight inference. |
| P03 | E2 positive architecture finding: canonical session archive is separate from derived vector/graph stores; derivedIndexMutex protects clear/rebuild/retrieve/index (96–105, 988–996, 1243–1246). Memory-off schedules deletion (299–311), startup retries when persisted off (159–165), deleteSession joins pending erasure and clears derived data before archive save (1461–1465). | Reconcile F09/F14; no duplicate brain proven. Test memory-off/re-enable, delete, cancellation, interrupted opt-out and cold restore. |
| P04 | E2 persistence/privacy candidate: deleteSession clears the saved session summary only when the removed IDs intersect currently displayed messages (1466–1489); restoreSession changes displayed session without immediately changing savedContext (340–349). | Trace sessionFirstId validation and all summary consumers before deciding whether deletion of a non-displayed summarized session retains stale derived context. Test session A summary, restore B, delete A, restart, inspect payload. No privacy leak claimed. |
| P05 | E2 performance candidate: optional summary timeout 4 seconds (1259) and reflection timeout 8 seconds (1281–1284) run after response processing, before finalization releases busy (1355–1367). | Trace done event UI timing and actual latency; measure rather than equate timeouts to delay. Preserve saved context, request ownership and error semantics. |
| P06 | E2 positive lifecycle finding: stop cancels requestJob (1657–1659); finally flushes pending stream (1319–1324) and persists archive/context under NonCancellable before releasing matching request owner (1355–1367). | Retain invariant during refactor. Test stop during streaming, persistence failure, old-generation completion, process death and resume; no runtime pass asserted. |
| P07 | E2 concurrency candidate: autonomous recovery reads archive before IO (195–200) while delete/erase can suspend on storage; archive mutation wait is before the snapshot, not an atomic guard around recovery. Current update maps existing IDs, which limits resurrection risk. | Trace archiveMutex and merge ordering (258–268), eraseEpoch, deletion and late completion; add deterministic interleaving tests before labeling defect. |

## Product audit coverage register
- Architecture and ChatViewModel: first source trace done; call graph, change history, tests and other owners open.
- Brain/context/session: first trace done; provider payload, private/public routes, learning, persistence and deletion invariants open.
- Adaptive AI: provider refresh, selection, health and failure/fallback chain; pending.
- Cortex: bootstrap, ELF loader, process lifecycle, storage and retained Kali boundary; pending.
- Local intelligence: E5/ONNX resource candidate recorded; offline retrieval, graph and native dependency/ABI reachability pending.
- Global UI: reconcile F03/F10/F15/F19; inspect shared backdrop, dialog entrypoints, theme and physical-device behavior; pending.
- Performance: startup, memory, CPU/battery and post-response latency; measurements pending.
- Security: access mode, permission, vault, MCP, gateway, encrypted stores and deletion; pending.
- Code quality: semantic duplicates, dead code, history and module boundaries; pending.
- CI/CD: source checks, Workstation/Cortex/release ownership, cache/provenance and existing regression gates; pending.

## Verification and handoff
Run existing Forge plan/audit/graph/history/observatory/symbol-index/test-map using a complete checkout; inspect artifact provenance and compiler scope. Use existing Android Source Checks and Dependency SBOM, with no bypass. This commit is documentation-only under forge/ so the existing Forge-changing PR evidence path can run; actual CI status and artifact availability must be checked, not assumed. Device screenshots require matching approved golden baseline; physical ARM64/sensor and live provider evaluation remain external. No tests run during this initial source review; no repair or runtime change. Next: analyze current artifact data and trace P02/P04/P07 plus provider refresh and session consumers, then expand the remaining product coverage. Full audit remains open.
