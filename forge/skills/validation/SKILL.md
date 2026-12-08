---
name: forge-validation
description: Testing, performance, CI and observability for Aksara engineering. Load when the Forge router selects this domain.
---
# Testing, performance, CI and observability

Domains: testing, performance, ci, observatory, immune-system.

## Procedure
Map changed behavior to existing tests. Add negative cases, properties, state transitions, differential and mutation tests as appropriate; run real tests and record commands. Measure before optimizing; compare pinned environment and samples. Preserve required CI, release pipeline and cache. Record regression fixture after failures. Never label source check as runtime evidence.

## Existing references
- [.github/workflows/android-source-check.yml](../../../.github/workflows/android-source-check.yml)
- [android-native/ci/performance-contracts.py](../../../android-native/ci/performance-contracts.py)
- [docs/android-rebuild/TESTING.md](../../../docs/android-rebuild/TESTING.md)

## Required output
Baseline and impacted interfaces; findings with evidence levels; root cause or explicit unknown; risk-based test commands/results; unresolved limitations and next action. Follow the Forge Constitution and evidence policy. Do not weaken existing tests or claim unexecuted checks.
