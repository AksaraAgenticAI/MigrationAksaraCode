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


## Further research — owner-approved mandatory improvements (2026-12-15)
Owner approved all twelve scope items at 04:13 UTC on 2026-12-15. These findings are now mandatory scope refinements; implementation is not authorized by this planning approval alone. Source review is against main 5bc70eec48a750d6d34669998ef1ad5ddc180d88; device performance not measured.

1. Two-speed consolidation (ChatGPT Dreaming 2026; LycheeMemory V2 preprint): reuse ChatContextMaintenance and existing archive, process useful facts immediately where practical and consolidate semantic segments later. Persist a minimal resumable checkpoint/source IDs if needed, process idempotently, prioritize owner corrections/deletions, resume on relaunch; do not require an extra inference call per turn. Android scheduling is best effort and cannot be assumed to run during explicit force-stop. See https://openai.com/index/chatgpt-memory-dreaming/ ; https://arxiv.org/abs/2608.12990 ; https://developer.android.com/develop/background-work/background-tasks/persistent.
2. Semantic lifecycle (Mem0, A-MEM): map add/update/no-op/retire/explicit-delete decisions onto existing canonical records and revisions, merge paraphrases without conflating entities or changing preferences. Preserve user evidence, timestamps, and distinguish a new real-world state from a correction of an erroneous fact. Reuse existing graph only if beneficial; no separate engine. See https://arxiv.org/abs/2504.19413 ; https://proceedings.neurips.cc/paper_files/paper/2025/hash/19909c36f51abc4856b4560aff3d36d6-Abstract-Conference.html ; https://arxiv.org/abs/2501.13956.
3. Capacity and destructive invalidation audit: NativeMemoryDefaults.MAX_NOTE_CHARS is 32,000; mergeCandidate returns unchanged notes at capacity and NativeMemoryIntegrity.consolidate truncates at that limit. AksaraContinuousLearning.stampFactChanges resets summary, summarizedThrough, thoughtLedger, adaptiveDrafts and reflection on any changed memoryNotes; investigate selective invalidation instead. The 40-item cap in canRepresentNotes applies to skills, not general owner facts. Propose a measured growth strategy and compatibility migration only if needed, not unbounded prompt injection or silent truncation.
4. Retrieval audit: ContextPolicy.semanticFactTopics reuses factTopics regex extraction over matched archive turns, potentially losing semantically retrieved evidence; selectMemory ordinarily takes 3 facts and 5 preferences with 2,800-character combined budget, and preference ranking can admit zero-relevance rows. Reuse the existing pinned multilingual E5-Small (384 dimensions, max sequence 256), UnifiedContextEngine, VectorIndexStore and SqliteKnowledgeGraphStore. Evaluate direct canonical memory indexing using the existing index, semantic + lexical + time/entity ranking, dynamic token budget and relevant archive evidence; no duplicated vectors or embedding models. Evaluate incremental updates with canonical revisions, retaining safe full-rebuild fallback and deletion consistency: ChatDerivedContextCoordinator.scheduleClear currently clears vector and graph stores on memory changes.
5. Reliability and personalization: shared serialized transaction, publish after durable commit, reconcile read-back ambiguities and interrupted jobs, use source IDs/revisions to prevent duplicate writes and forgotten-fact resurrection. Distinguish personal facts, project decisions and episodic context from learned agent skills. Evaluate implicit personalization and unnecessary personalization without requiring rigid capture keywords. See https://arxiv.org/abs/2608.21381.
6. Forge evidence: LongMemEval's 500 questions cover extraction, multi-session, temporal, updates and abstention; add Malay/English mixed natural paraphrases, cross-persona, interrupted write, large history, deletion, preference following and retrieval relevance cases. Compare baseline and revised system with fixed model and dataset; report recall/precision, false facts, update accuracy, source recall, p50/p95 latency, tokens, RAM, energy where measurable; no imported vendor benchmark numbers as Aksara results. See https://arxiv.org/abs/2410.10813. 


## Final owner-locked implementation scope — 12 workstreams

All twelve are mandatory acceptance workstreams within the same PR, not twelve independent engines. Audit and reuse first; add only verified missing functionality. Where workstreams overlap, implement once in the existing responsible component and verify across affected workstreams.

| ID | Workstream | Required outcome |
| --- | --- | --- |
| 01 | Memory Regression Recovery | Identify and reproduce the Main Chat regression against the last-good physical build; restore ordinary capture without damaging Tell Me. |
| 02 | Unified Memory Transaction | Automatic and manual inputs from both personas share one canonical Android-owned transaction, durable storage and publication pathway. |
| 03 | Semantic Automatic Capture | Fully automatic meaning-based extraction from ordinary conversation, including Malay/English, slang, typos, fragmented/multi-fact and multi-turn inputs; no required phrase, keyword, fixed topic or per-entry confirmation. |
| 04 | Memory Dreaming | Reuse existing maintenance infrastructure for automatic semantic-segment consolidation and resumable deferred processing; no second engine, no required extra call per message. |
| 05 | Temporal Intelligence | Extend existing revisions/provenance to distinguish historical truths, real-world changes, corrections and current facts. |
| 06 | Memory Lifecycle | Semantic ADD, UPDATE, MERGE, NOOP, RETIRE and owner-controlled DELETE; preserve source evidence and prevent resurrection of deleted knowledge. |
| 07 | Adaptive Retrieval | Reuse existing multilingual E5-Small, unified context engine, SQLite vector and graph infrastructure; evaluate semantic, lexical, entity, temporal and relevance ranking with adaptive context budgets. |
| 08 | Memory Capacity Refinement | Audit current 32,000-character notes cap and silent rejection/truncation paths; provide measured growth and compatible migration if needed, without indiscriminate prompt stuffing. |
| 09 | Personalization Intelligence | Apply relevant knowledge naturally, including preferences and project context; avoid irrelevant or fabricated personalization. |
| 10 | Resource Optimization | Minimize redundant inference, full-index rebuilds, destructive invalidation, token/RAM/latency and energy costs; benchmark before and after. |
| 11 | Memory Reliability | Verify durable commit, publication, cancellation, interruption, concurrency, restart, New Chat, provider and persona parity, memory-off and deletion consistency. |
| 12 | Forge Memory Benchmark | Reuse existing verification harness; add missing LongMemEval-inspired and personalization cases, bilingual paraphrases, false/missed fact metrics, retrieval relevance, updates, deletion and resource measurements; require actual physical evidence. |

### Execution governance
- Single draft PR #201; all earlier owner-locked constraints remain binding. No unrelated UI changes, Sara personality changes, duplicate stores, models, indexes or engines. Do not replace functioning components without evidence of necessity.
- Fully automatic capture is the central requirement: semantic understanding rather than restrictive sentence matching. Necessary privacy, deletion and truthful persistence protections remain, without imposing arbitrary admission rules.
- Complete the evidence-led regression investigation, inventory and responsibility mapping before changing production code. Consolidate overlapping work into cohesive implementation batches and verify once per meaningful change. Report evidence, failures and remaining physical tests. Do not merge or mark ready prematurely.
- Planning approved; implementation not started in this update. All benchmark outcomes and the exact regression root cause remain unverified.


## Owner-locked refinement — Adaptive Memory Capacity & Resource Governance (2026-12-15)
Approved at 04:17 UTC. Absorb into existing workstreams 07 (Adaptive Retrieval), 08 (Memory Capacity Refinement), and 10 (Resource Optimization), with procedural-memory lifecycle under 06. This is not a separate engine or thirteenth workstream.

Mandatory governing principles: Dynamic, Automatic, Adaptive, Scalable. Replace arbitrary fixed operational admission, capacity and retrieval limits with evidence-based resource governance; no user-required tuning or special memory syntax.

| Existing fixed value | Locked target |
| --- | --- |
| NativeMemoryDefaults.MAX_NOTE_CHARS = 32,000 | Scalable canonical record storage; no fixed aggregate character ceiling that silently rejects or truncates valid owner memory. Audit existing encrypted storage and migrate compatibly only if needed. |
| Ordinary fact selection = 3 | Dynamic semantic relevance selection, adapting to query complexity, available context and model capability. |
| Ordinary preference selection = 5 | Dynamic relevance selection; avoid unrelated preferences and arbitrary top-count starvation. |
| Combined memory context budget = 2,800 characters | Adaptive token budget based on active model capability/context window, reserved output and other input context, task relevance and resource/cost constraints. Reuse Model Capability Profiler. |
| Learning skill representation = 40 | Scalable procedural memory with consolidation, revisions, retirement and selective recall; distinguish skills from owner facts. |

Audit all affected capture, serialization, migration, consolidation, retrieval and UI-projection paths for hidden fixed truncation/rejection limits, not just these five constants. Preserve all existing valid memory during migration and storage pressure. Never equate scalable with unlimited RAM, disk, context window, or unbounded work: real device/model capacity, protocol constraints, privacy controls, deletion, integrity, cancellation and backpressure remain enforced. Handle resource scarcity with graceful degradation, resumable work and observable failure rather than silent data loss. No duplicate stores, indexes, model profilers or policy engines. Benchmark large memory collections, overflow of legacy limits, low-memory/storage conditions, simple versus complex requests, cross-provider token budgets and restart durability. Acceptance requires measured results, not just raising constants or green CI.

Planning locked; no production-code implementation authorized by this update.


### Owner clarification — Aksara and Sara parity (04:20 UTC, 2026-12-15)
Dynamic, Automatic, Adaptive and Scalable governance applies equally and end-to-end to Aksara Main Chat and Sara, including Sara Tell Me manual input and ordinary conversational automatic input. Every locked workstream and replacement of arbitrary fixed memory limits applies to both personas through the SAME canonical memory, transaction, consolidation, lifecycle, retrieval and resource-governance implementation. No persona-specific memory caps, duplicated stores or separate policy engines; model-specific context budgets may adapt to actual model capabilities, not arbitrary persona restrictions. Verify bidirectional capture and recall, update/delete visibility, restart durability and large-memory behavior across both personas. Preserve Sara's distinct personality, voice, mascot and existing UI; this is a shared memory architecture change only. Planning remains locked; no production code changes in this update.

## Implementation record (owner authorized 04:33 UTC)
- Shared save-before-publish transaction used by Main Chat, Tell Me, voice and semantic capture; encrypted record verification checks memory projection and revisions, not post-write equality of unrelated session state.
- Removed legacy aggregate notes and 40-skill truncation/rejection from inspected storage, editor, ledger and consolidation paths. Actual disk availability checked; retained existing encrypted file format. Larger datasets still need measured Android performance; whole-file serialization remains.
- Multi-fact semantic proposal and conversational fast fallback, optional existing ChatGPT Plus/BYOK route reuse when matching delivered provider; no new provider or store. Adaptive cloud semantic parity, multi-turn deferred dreaming, temporal history, semantic deduplication and full benchmarks remain incomplete. Relevant selection no longer has ordinary 3/5 counts; actual transport ceiling and available personal context used for injection. CI and physical tests pending.

## Follow-on implementation — provenance and lifecycle
- Current semantic fact retrieval uses canonical source-message IDs in addition to lexical fallback; no fixed eight-topic cap. Preserve summary/maintenance work on pure additions, invalidate it on replacements/removals. Extend existing fact revisions with source references and reported-change/correction metadata, not duplicated old plaintext values. Forget discards previous references. Added regression cases. Historical answer synthesis, deferred semantic batches, provider parity and full lifecycle still require completion.

## Deferred memory checkpoint
- Existing encrypted learning ledger now records pending source IDs for unresolved eligible automatic capture, not duplicate text. Valid per-source proposals remove their checkpoint in the same memory commit; missing/deleted archive rows are pruned. Optional local batch inference on idle/relaunch fits the installed model context, is cancelled for a new chat, and validates each result against its source and deletion/revision metadata. No automatic cloud export of archived sources. Memory OFF and manual edits clear pending source IDs to prevent resurrection. Tests cover response source binding and duplicate IDs. Full semantic capture without a local model on all Adaptive routes and benchmark execution remain outstanding.

## Provider and semantic lifecycle refinement
- Ordinary unresolved capture can reuse the delivered Adaptive provider through the existing single-provider native synthesis request, with no history/notes/fallback. Local inference is optional; same-route ChatGPT/BYOK remains supported. Semantic proposals support normalized topics grounded by exact source evidence and explicit updates; negative preferences no longer fail the general semantic admission check. Deferred revisions apply their blocked topics before merging so old facts cannot be removed by a blocked replacement. Source tests added. Provider identity, gateway behavior, accuracy and real performance still require verification; no claim of arbitrary semantic equivalence or physical success.

## Canonical semantic retrieval and resource work
- Reuse the existing encrypted SQLite vector table and installed E5 runtime for canonical fact/preference rows under a derived namespace, independent of conversational regex extraction and archive matches. Incremental upsert resumes missing rows under foreground work budget; removals delete obsolete rows, replacements/deletions still clear derived indexes. No additional embedding runtime or canonical store. Selection budget depends on actual row sizes; vector scan retains a heap-bounded priority queue. Pure fact additions no longer force archive rebuild. Relevant skill/fact/preference categories share the available injection budget without a fixed two-skill count. ChatGPT Plus no longer truncates the already selected notes at 3500 characters. Forge fixtures added for capacity, retrieval and deletion, plus direct index tests. Local-model transport budget, full provider context capability metadata and empirical benchmark metrics still require verification.
