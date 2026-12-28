---
name: forge-intelligence
description: AI, memory and agent evaluation for Aksara engineering. Load when the Forge router selects this domain.
---
# AI, memory and agent evaluation

Domains: intelligence, memory, agent-intelligence, agent-workflow.

## Procedure
Trace context assembly, retrieval, session boundaries, provider capability/routing, retries, streaming, tools and memory writes/deletes. Use deterministic fixtures for contracts and separate holdout datasets for model evaluations. Measure task success, recall@k, groundedness, latency, token cost, fallback and privacy; no paid/live provider calls without budget. Distinguish agent roles from actual independent execution. When a mode, provider, model, screen or setting changes, correct what the Shared Brain and `docs/FEATURES.md` say about it in the same pull request.

## Existing references
- [contracts/aksara-brain.json](../../../contracts/aksara-brain.json)
- [docs/UNIFIED_BRAIN_AND_GATEWAY_AUTH.md](../../../docs/UNIFIED_BRAIN_AND_GATEWAY_AUTH.md)
- [docs/SESSION_STORAGE_AND_EPISODIC_RECALL.md](../../../docs/SESSION_STORAGE_AND_EPISODIC_RECALL.md)
- [tests/aksara-knowledge-sync.test.cjs](../../../tests/aksara-knowledge-sync.test.cjs)
- [tests/main-chat-intelligence.test.cjs](../../../tests/main-chat-intelligence.test.cjs)

## Required output
Baseline and impacted interfaces; findings with evidence levels; root cause or explicit unknown; risk-based test commands/results; unresolved limitations and next action. Follow the Forge Constitution and evidence policy. Do not weaken existing tests or claim unexecuted checks.
