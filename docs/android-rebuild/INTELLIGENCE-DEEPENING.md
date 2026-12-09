# Intelligence Deepening

Baseline: merged Architecture & Core Refactoring PR #137, 01a82f6. Reuse the canonical encrypted archive, local E5, vector/graph stores, context policy, learning ledger and existing provider scheduler. No second runtime, UI redesign or Workstation cache change.

## First slice: exact retained-history recall

Explicit all-session first/last requests resolve locally before personal inference, respect memory/readability guards and exclude the in-flight turn. Earliest/latest refer to timestamps in retained local records (not deleted or never recorded messages). Unqualified first/last remains active-session recall. Recall output is excluded from future cloud history. Episodic topic recall preserves original adjacency and cloud recall excludes detected private pairs; private local recall stays local. Tests cover scope, deleted/missing messages, pending exclusion, orphan pairing and cloud privacy.

## Remaining evaluation scope

Audit semantic/graph candidate identity, retrieval quality and budget, history search coverage, learning promotion/review, provider routing and evidence provenance. Use controlled regression fixtures and actual CI evidence before claiming improved intelligence. Physical ARM64 validation and provider quality evaluation require their separate evidence. P32 rootfs reproducibility remains outside this phase.

## Implemented follow-up slices

- Semantic and graph candidates use original complete pairs; stale sources cannot reattach orphan answers. Graph concepts normalize case and rank corroborating concepts, with deterministic ties.
- Context reserves part of its character budget for earlier relevant corrections and preserves recent messages; existing bounds remain.
- Shared sensitive-input signal covers retrieval, routing, preferences and reflection; existing user-approved full-text context fallback semantics are unchanged. Public URLs remain supported. Detection is heuristic, not anonymization.
- Evidence graph edges must refer to an actual reported source URL; ambiguous source IDs are rejected and empty lexical overlap claims are downgraded to citations. This checks provenance consistency, not factual entailment.
- Explicit topic recall scans retained sessions locally with bounded top-three results and cancellation checks, instead of silently ignoring sessions older than 40 or messages older than 100 within each session.

## Evaluation and acceptance

The existing Forge product conformance case now includes labeled old-session and old-message retrieval, absent-topic rejection, current-session exclusion, exact archive recall, cancellation and cloud-private isolation. Existing JVM regression suites cover graph pair identity, ranking, context bounds, learning privacy and evidence consistency. CI results must certify these fixtures; no fabricated provider or intelligence score. Full model quality comparisons, real ARM64 retrieval latency, physical device behavior and live provider evidence remain separate gates. No new database, engine, provider, paid fallback, UI or Workstation changes.

## Final evidence gate

Head ed48900 passed Android Source Checks 48190896087 and Dependency SBOM 48190896121. Product evidence artifact 16232570123 SHA-256 24612e8433718926686319a28fa87ec042a3046ddbec1ac616e0be71c175af7e verified CRC and digest; all seven required cases passed on merge checkout 17a811d49b395076c5a5983767163506435e3aa9. Real host E5 CPU inference passed four fixtures, 384 dimensions and 256 max tokens; this is not an ARM64 latency or retrieval-quality benchmark. Emulator and compiler IR capture were skipped because Forge was unchanged. Final gate splits retained-history retrieval into its own required product test and adds three separate context-budget, routing/learning privacy and evidence-provenance receipts. Reuses the existing fail-closed product evidence parser and Forge IR/emulator path; no production or workflow changes. Final CI and artifact comparison required before closure.
