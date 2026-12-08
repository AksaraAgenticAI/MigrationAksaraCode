---
name: forge-root-audit
description: Root audit and code intelligence for Aksara engineering. Load when the Forge router selects this domain.
---
# Root audit and code intelligence

Domains: repository, architecture, code, historical-debt, integration, entropy, formal.

## Procedure
Trace entrypoints, ownership, state, call/data flow, dependency edges, history and fallback reachability. Use git log/blame, Android Lint and existing tests. AST/semantic index, clone detection and formal models are candidates after compatibility review. Model critical invariants; do not claim proof unless checked. Rank size/hotspots as candidates, not bugs.

## Existing references
- [AGENTS.md](../../../AGENTS.md)
- [android-native/settings.gradle.kts](../../../android-native/settings.gradle.kts)
- [docs/android-rebuild/master-root-repair.md](../../../docs/android-rebuild/master-root-repair.md)

## Required output
Baseline and impacted interfaces; findings with evidence levels; root cause or explicit unknown; risk-based test commands/results; unresolved limitations and next action. Follow the Forge Constitution and evidence policy. Do not weaken existing tests or claim unexecuted checks.
