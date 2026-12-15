# Memory Summary regression audit (draft)

Status: investigation only. No production-code change is proposed. Do not merge or mark ready until the cause is reproduced, the owner approves the correction and verification passes.

## Owner-reported evidence
- Earlier physical build retained memory even after force closing the chat/app.
- Current screenshot shows an ordinary introduction and food preference, normal assistant responses, and Memory Summary "Active · 0 memory entries".
- Exact installed APK commit, provider, storage logs and timing of the screenshots are not established. Do not assume database deletion or extractor failure.

## Source evidence (2026-12-14 changes)
- Baseline candidate before PR #198: 444af9e24ba3972e6293060c188227bde47359b3. Current main: 5bc70eec48a750d6d34669998ef1ad5ddc180d88. The exact last-known-good physical build must still be identified.
- eb6b544e313a55a615e855a0756499cadaa379b2 changed ChatViewModel.captureOwnerMemory and ChatContextMaintenance.synthesizeOwnerFact from persistContext() to persistVerifiedMemory(next), including ordinary automatic captures, not only explicit save acknowledgements.
- ChatSessionPersistence.persistVerifiedMemory now requires current-context equality before and after encrypted save, plus exact memoryNotes and factStamps read-back equality. A failure can roll back in-memory state and skip UI publication after a disk write has already completed. Whether this occurs on the failing device is unverified.
- 414e6ca8397ed7d07a4f6ace21383ac41114f6e2 changed verified-persistence callback binding and JSON fence parsing.
- e336df8cea955ab9dc991a2ae85929a9ac5443b6 added provider interpretation for explicit memory management. Do not conflate that flow with ordinary automatic capture.
- Direct comparison of baseline/current AksaraMemoryProfile shows the same ordinary owner attribute, first-person, preference and compound identity patterns, and synthesis owner-mention checks. Their limitations predate the suspect commit; changing them alone does not establish the cause of this regression.
- SessionContextStore still uses Android-owned encrypted context-v1.enc with AtomicFile. Current LearningLedger encodes and decodes fact stamps; exact round-trip equivalence and cancellation races require tests.

## Required differential investigation
1. Identify exact known-good and failing APK SHAs; reproduce both with identical synthetic prompts, memory enabled, same provider and local model configuration.
2. Trace source user message through capture eligibility, extraction/synthesis, stamped context, encrypted save/read-back, error/rollback, StateFlow publication, Memory Summary count, restart/load and retrieval. Capture non-sensitive diagnostics, never plaintext owner memory.
3. Compare ordinary capture, explicit save/edit/delete, and optional synthesis; distinguish empty extraction, failed commit verification, concurrent changes, cancelled request, stale UI and load failure. Exercise force-stop/reopen and New Chat.
4. Test exact normalized round-trip of notes and fact stamps, read-back mismatch after successful save, concurrent session mutation, memory off, cancellation and corruption without overwriting existing memory.
5. Restore last-known-good behavior using the smallest evidence-supported correction. No new field whitelist, sentence-specific patch, cloud dependency, parallel store, blanket history backfill, or UI redesign; preserve existing permission/privacy and deletion semantics.
6. Add end-to-end regression tests for ordinary natural capture, committed receipt accuracy, updates/deletion, persistence/restart, provider parity and UI count. CI green alone does not prove physical behavior.

## Current conclusion
The verified persistence change is a concrete regression candidate, not a proven device root cause. The previous speculative parser patch on this draft branch is withdrawn. Android physical reproduction, actual cause and corrective implementation remain pending.


## Additional physical evidence — Sara Tell Me (2026-12-15)
Owner reports Sara Tell Me works while ordinary Main Chat failed. Screenshot displays Active · 3 memory entries under Minat dan Pilihan. This establishes successful visible publication through Tell Me and rules out a universal inability of Memory Summary to display entries. It does not establish restart durability, Main Chat capture for every input, or the exact failure mechanism.
- Current ChatViewModel.saveSaraDiscovery (lines 377–399) acquires contextMutex inside NonCancellable, computes next, calls contextStore.save(next), assigns savedContext=next only after save and publishes memoryNotes/learning.
- Current captureOwnerMemory (lines 1754–1790) assigns savedContext=next before calling persistence.persistVerifiedMemory(next), whose stricter pre/post equality and read-back checks were added in eb6b544. Exceptions can revert in-memory state and skip publication.
- Both paths use the same contextStore and stamped canonical context. Their transaction ordering, cancellation and verification differ. Tell Me passing is a differential control; it is not proof that verified persistence fails on the device. Ordinary capture may also fail before persistence (eligibility/extraction).
- Prioritize differential tests: use an unambiguous existing supported ordinary capture sentence and an equivalent Tell Me answer on the same APK; trace eligibility, candidate, transaction/read-back, publication and restart for each. Check whether both produce entries visible from the same Memory Summary. Preserve Tell Me behavior; do not add another store or alter Sara UI. No production change authorized at this audit stage.


## Owner-locked scope — Aksara Unified Memory Intelligence (2026-12-15)
The owner approved the proposed architecture and explicitly requires fully automatic natural-language memory, alongside manual input. Audit first; improve/reuse existing capabilities and add only verified missing capabilities. No duplicate or overlapping engines, stores, indexing, capture pipelines or UI.

### Mandatory architecture
- Two input modes, automatic and manual; both Main Chat and Sara can contribute and retrieve the same memory. Tell Me remains a manual entry path; explicit natural-language save/edit/delete and existing management UI also remain available.
- One Android-owned local-first canonical memory and shared transaction, independent of provider, session and persona. Shared extraction/normalization, consolidation, revision, persistence, retrieval and context selection; Memory Summary is a projection of actual committed knowledge, not a separate store.
- Audit AksaraMemoryProfile, AksaraContinuousLearning, NativeEpisodicMemory, NativeSemanticRetrieval, ContextPolicy, SessionContextStore, saveSaraDiscovery, captureOwnerMemory and existing semantic index/job infrastructure before introducing anything. Map each responsibility and eliminate proven redundant paths; preserve existing good behavior and data migration compatibility.
- Support ongoing extraction, deduplication, semantic consolidation, corrections, temporal awareness, relevant recall, context injection, and owner-controlled deletion. Durable deferred processing may reuse existing Android scheduling if needed; no requirement for an installed optional LLM, exact phrase or explicit save command for ordinary automatic capture. Evaluate available semantic inference routes under existing privacy settings; no silent export or provider switch. Bound resource usage without arbitrarily suppressing useful memories.

### Critical owner requirement: fully automatic, semantic-first
- Users speak naturally in Malay, English, mixed language, slang, typos, fragmented statements, multiple clauses and across turns. Extract meaning from context without mandatory keywords, sentence templates, exact matches, fixed topic lists, or per-entry confirmation. Regex may assist but must not be the sole admission gate.
- Automatically identify useful durable facts, interests, preferences, goals, projects, experiences, decisions and corrections; distinguish user statements from assistant inventions, quotations, hypothetical examples and fleeting context. Do not indiscriminately store every utterance as a durable fact. Uncertain information can remain contextual or pending for later consolidation rather than being silently discarded or asserted as fact.
- Avoid excessive hard-coded exclusions and restrictive thresholds; every necessary guard must have a documented purpose and evidence. Preserve memory-off, explicit deletion, local-only/privacy settings, credential protection, provenance and truthful write acknowledgements. Do not require the user to learn a special memory syntax.
- Manual input must not depend on automatic-capture heuristics; all accepted changes go through the same canonical transaction. No Sara-specific memory or provider-owned substitute.
- Do not claim a save until durable commit succeeds. A failed verification must not silently erase valid prior memory; investigate transaction ordering, concurrency, cancellation, read-back and state publication.

### Acceptance gates
1. Reproduce original regression and compare exact last-good/failing APKs; test known-supported ordinary capture alongside natural variants and Tell Me.
2. Demonstrate equivalent automatic capture from Main Chat and Sara, manual input from both, and cross-persona retrieval of committed facts.
3. Test natural paraphrases, code-switching, multi-fact inputs and corrections without special phrasing or confirmation. Include negative controls for fabricated, hypothetical and third-party claims.
4. Verify consolidation, deduplication, temporal updates, semantic recall, deletion without resurrection, restart/force-stop, New Chat, provider parity and memory-off/local-only controls.
5. Measure capture accuracy, missed useful facts, false memories, retrieval relevance, token/RAM/latency costs versus baseline; report real results, not just green CI. Reuse existing Forge harness and add missing cases. Physical Android validation remains required.
6. One draft PR, no unrelated UI or Sara personality changes, no new engine unless a proven capability gap cannot be filled by existing components. Audit → evidence-supported implementation → consolidated verification → report. Scope locked; production changes not yet made on this draft.
