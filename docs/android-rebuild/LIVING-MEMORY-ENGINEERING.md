# Aksara Living Memory — draft engineering batch

Base: c78257b768c39a77bf5f9c64e65900fb6601ac5f (merged #201/#202). Preserve the owner-controlled Manage Memory UI, edit/delete paths, verified transaction, encrypted storage, fast natural learning, provider/persona/session ownership, and existing E5/SQLite/graph infrastructure.

## First implementation batch
- Queue successfully captured ordinary sources for a second local enrichment pass using the existing pending-source ledger in the same canonical commit. Explicit save/management and native execution paths remain unchanged. No extra cloud call for this new path.
- Use source-bound evidence and normalized subjects in the existing deferred prompt. Enrichment of an already captured source is additive; it cannot replace or remove an existing note. Keep existing revision protections and owner-edit queue clearing.
- Drain additional pending batches only while actual progress is made. Existing resource checks, cancellation, archive snapshot and transaction boundaries remain in force.
- Use eligible complete user/assistant archive pairs for direct evidence recall if derived indices are not ready or miss an attribute. Keep existing context budgets, revision/privacy gates and provenance. No new index or store.
- Add JVM regression fixtures for queue idempotence, grounded additive enrichment, owner revision protection, direct recall, context budgets and memory-off behavior.

## Explicit limitations / remaining validation
- No local generative runtime/model means generative Dreaming remains unavailable; E5/direct archive recall is not a generative consolidator. No new model requirement or automatic cloud archive upload.
- This is additive progressive learning, not unrestricted rewriting, semantic deduplication of arbitrary notes or cross-message coreference. Further work requires evidence and owner-control review.
- Manual edit/delete implementation intentionally untouched. Physical parity and Saving Response/CPU/RAM/battery measurements remain pending. CI must validate compilation, existing suites and the new fixtures before readiness.
- Draft only, no merge or deployment.

## E5-first decision (second batch)
- Idle Dreaming now prepares the existing E5-derived archive and canonical note vectors before optional generative enrichment, including when no source is pending and no local LLM is installed. Reuse the normal archive fingerprint, mutex, resource governor, existing runtime and encrypted index.
- Resume canonical indexing in bounded slices only after measurable progress; new chat cancellation remains the existing lifecycle. The optional idle archive preparation has a soft coroutine timeout (native embedding calls may not stop until returning).
- E5-matched canonical subjects can retrieve exact eligible owner-source pairs by existing fact provenance. Similarity is a retrieval hint, not truth, entity resolution or permission to merge/delete facts.
- Reset the in-memory canonical index bookkeeping after physical derived-index clear. No change to owner edit/delete implementation or transactions.
- Tests cover E5-only idle indexing, idempotence, resource pause, clear/reindex, note-to-source association and forgotten-source exclusion. CI and physical verification pending. This is semantic organization through the existing vector neighborhood and provenance, not automatic generative rewriting or complete cross-turn entity resolution.

## Consolidated E5 association and resource pass
- Build disposable, bounded E5 note neighborhoods locally in idle slices. They are candidate relationships (similarity 0.84 as a provisional tuning value, not a measured accuracy claim); expand recall only with independent subject overlap. No canonical rewriting, entity merging or destructive paraphrase suppression. The per-note fanout bounds retrieval work, not owner storage.
- Delivery removes provably equivalent subject/category/value formatting duplicates, retains conflicting values and distinct subjects; ambiguous semantic near-duplicates remain separate. Full profile recall is preserved. E5 cannot establish truth or resolve arbitrary pronouns by itself.
- Reuse exact user source IDs from E5, graph and direct recalls for provenance; avoid deriving facts from assistant responses or transport markers. Resumable idle archive indexing avoids repeated clearing on an unchanged archive. Resource admission, cancellation and existing derived-index mutex retained.
- Add fixtures for paused/resumed archive indexing, semantic neighbors, conflicting claims, duplicate transport and unchanged canonical records. Real E5 semantic quality, battery/CPU/RAM and end-to-end latency need device evidence. No full cross-turn entity resolution or unrestricted semantic deduplication claim.

## Final source-level verification batch
- Retrieve adjacent complete original exchanges only within an explicitly known session, after higher-ranked evidence, with the existing budget and provenance. This provides source context for pronouns and updates without guessing or mutating identity. It is not a general coreference solver. Unknown session boundaries do not allow expansion.
- A stronger controlled-vector fixture proves an E5 neighborhood can add a relevant subject that was below the direct query threshold, while a similarly embedded unrelated subject is excluded.
- Register all Living Memory behavioral fixtures in the existing Forge product evidence manifest; no second benchmark harness or fabricated device results. Tests use deterministic fake embeddings, not a measurement of actual E5 accuracy. Static trace sections separate owner synthesis from E5 idle work for later latency and resource measurement.
- Existing transaction, manual memory management, storage, routing and UI code remain protected. Physical device and actual CI evidence remain required.
