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
