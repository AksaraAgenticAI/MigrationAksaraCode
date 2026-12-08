---
name: forge-runtime-security
description: Cortex, gateway, security and resilience for Aksara engineering. Load when the Forge router selects this domain.
---
# Cortex, gateway, security and resilience

Domains: cortex, gateway, security, reliability, supply-chain.

## Procedure
Trace trust boundaries, permissions, MCP approvals, API contracts, native ABI, process ownership, termination, persistence and cache. Test failure paths in mocks/sandbox, malformed inputs, timeouts and restart recovery. Reuse SBOM and gateway regression. Threat model least privilege, data flow and secrets; no unauthorized live testing.

## Existing references
- [docs/CI-PIPELINE-AUDIT.md](../../../docs/CI-PIPELINE-AUDIT.md)
- [docs/P0-FOUNDATION-AUDIT.md](../../../docs/P0-FOUNDATION-AUDIT.md)
- [docs/android-rebuild/cortex-runtime-continuity.md](../../../docs/android-rebuild/cortex-runtime-continuity.md)
- [.github/workflows/android-sbom.yml](../../../.github/workflows/android-sbom.yml)

## Required output
Baseline and impacted interfaces; findings with evidence levels; root cause or explicit unknown; risk-based test commands/results; unresolved limitations and next action. Follow the Forge Constitution and evidence policy. Do not weaken existing tests or claim unexecuted checks.
