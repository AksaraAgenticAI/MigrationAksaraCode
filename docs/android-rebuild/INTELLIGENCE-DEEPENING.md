# Intelligence Deepening

Baseline: merged Architecture & Core Refactoring PR #137, 01a82f6. Reuse the canonical encrypted archive, local E5, vector/graph stores, context policy, learning ledger and existing provider scheduler. No second runtime, UI redesign or Workstation cache change.

## First slice: exact retained-history recall

Explicit all-session first/last requests resolve locally before personal inference, respect memory/readability guards and exclude the in-flight turn. Earliest/latest refer to timestamps in retained local records (not deleted or never recorded messages). Unqualified first/last remains active-session recall. Recall output is excluded from future cloud history. Episodic topic recall preserves original adjacency and cloud recall excludes detected private pairs; private local recall stays local. Tests cover scope, deleted/missing messages, pending exclusion, orphan pairing and cloud privacy.

## Remaining evaluation scope

Audit semantic/graph candidate identity, retrieval quality and budget, history search coverage, learning promotion/review, provider routing and evidence provenance. Use controlled regression fixtures and actual CI evidence before claiming improved intelligence. Physical ARM64 validation and provider quality evaluation require their separate evidence. P32 rootfs reproducibility remains outside this phase.
