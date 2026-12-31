---
name: replica-backend
description: Connect an approved module to existing Aksara services and consent boundaries.
---

# Connect an approved module to existing Aksara services and consent boundaries.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Inventory local operations first. For each network action identify the existing client, data sent, configuration owner, service limits and user-visible failure. Keep service secrets server-side. Reuse current ILMU and fallback routing for supported AI tasks.
2. Separate reader discovery from opening a record. Enforce context eligibility and per-turn disclosure before sharing. Do not replay a disclosed record with a different provider. Check cancellation, timeout, offline and duplicate writes.
3. Produce an interface table and tests for allowed and denied requests. Identify any gateway rollout dependency separately.
