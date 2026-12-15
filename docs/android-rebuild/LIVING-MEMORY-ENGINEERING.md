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
