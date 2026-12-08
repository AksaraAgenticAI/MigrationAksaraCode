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
