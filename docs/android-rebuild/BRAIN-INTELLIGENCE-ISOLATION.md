# Brain Intelligence — Isolation Contract V1

Status: Draft implementation boundary for the dedicated Brain Intelligence workstream.

## Objective

Improve the intelligence already present in Aksara by making its existing cognitive, context, memory, knowledge, skill, evidence and evaluation capabilities cooperate through their current owners. This work must not introduce a second brain, duplicate an existing engine, or change unrelated runtime behavior.

This document is deliberately isolated from PR #104 (Shared Brain V12 and Local Journey knowledge refresh). PR #104 remains the owner of shared product knowledge, Local Journey assets and voice prompt parity.

## Verified existing owners

| Capability | Existing owner of record | Boundary |
|---|---|---|
| Chat identity, request reasoning mode and provider-side intelligence | Web Brain modules and gateway request contract | Android transports the selected mode and bounded context; it must not create a competing chat system prompt or provider router. |
| Native cognitive planning | NativeCognitivePlan | Keep its bounded strategy and effort contract. Extend only through its existing API when a concrete gap and tests are demonstrated. |
| Conversation context and local semantic retrieval | UnifiedContextEngine and ContextPolicy | Keep retrieval request-bounded. Do not persist a second copy of message content. |
| Canonical memory | Encrypted SessionStore archive and existing memory stores | The encrypted archive remains the source of truth. |
| Derived semantic index | VectorIndex with E5-Small and the existing Knowledge Graph store | Derived/rebuildable only. Never promote an index into a canonical archive. Respect the user's memory setting and privacy exclusions. |
| Procedural skills | NativeSkillRegistryV9, NativeExternalSkills, gateway skill validator and existing learning ledger | Reuse the fixed catalogue, existing ledger, validation, quarantine, manual approval and rollback. No second registry or automatic permission grant. |
| Native typed execution | Existing NativeRuntimePlanner, NativeToolRouter and Native Bridge contracts | Brain Intelligence may select or explain an already-supported capability; it must not add arbitrary shell execution or bypass explicit approval. |
| Evidence and evaluation | Existing evidence, benchmark and maturity contracts | Report measured observations only. Never fabricate an IQ, accuracy, lifetime usage or hidden reasoning trace. |
| Voice capability | Existing generated voice assets and Gemini Live session contract | Voice must not claim access to tools, memory or runtime surfaces not supplied to that live session. |

## Hard isolation rules

1. No new provider router, model registry, chat identity engine, context manager, memory database, embedding store, knowledge graph, skill catalogue, task engine or tool executor.
2. No edits to provider ordering, fallback, credentials, quotas, endpoint selection or the eight-provider chat roster.
3. No changes to Gemini Live transport, audio routing, Aoede voice, voice prompts or session lifecycle in this workstream.
4. No changes to Linux, Cortex, OpenCode, Hermes, MCP execution, Native Bridge execution, app navigation, UI, Settings, Today, games or literary screens.
5. No schema migration, new persistent store, new permission, new secret, new paid service or forced memory enablement.
6. No extra provider inference calls. Cross-provider review remains subject to the existing explicit eligibility and privacy policy.
7. No arbitrary self-editing, model training, autonomous skill promotion, shell execution or task-engine behavior.
8. No weakening of private-input filtering, memory owner settings, encryption, bounded context, output limits or explicit approval.
9. Do not rewrite or rename existing engines merely to make the architecture look cleaner. A refactor requires separate evidence, ownership and review.

## Dedicated implementation sequence

### Gate 0 — Baseline and ownership proof

- Record the exact base commit and open PRs before editing.
- Inventory imports and call sites for every existing owner listed above.
- Compare the proposed changed-file list against PR #104 and all active work.
- If an existing component already owns the behavior, reuse it; do not add a parallel implementation.
- This PR begins as a documentation-only isolation contract. No production runtime file is changed by this baseline.

### Gate 1 — Intelligence behavior verification

Add focused tests around existing contracts before changing behavior:

- Cognitive plan: direct, repair, continuity and analysis selection; simple prompts remain low-effort; explicit output format wins.
- Context: bounded history, correction/chronology preservation, no cross-session leakage and no private-content retrieval.
- Memory: encrypted archive remains canonical; derived E5/graph indexes rebuild; memory disabled clears/avoids derived retrieval.
- Skills: fixed IDs only, bounded selection, unknown IDs rejected, selection never grants execution permission.
- Evidence: source and claim limitations remain explicit; no unsupported factual-confidence claim.
- Evaluation: missing samples are UNMEASURED, not zero or fabricated scores.
- Voice: no unsupported claim of access to MCP, Documents, Linux, Native Bridge or research tools.

### Gate 2 — Smallest justified integration

Only after Gate 1 identifies a reproducible gap may a later implementation commit alter an existing owner. The change must:
- modify the single existing owner of that behavior;
- preserve public interfaces unless a separately reviewed contract change is necessary;
- add a regression test that fails on the old behavior and passes on the new behavior;
- avoid new storage, provider calls, permissions and execution paths;
- include before/after evidence and a rollback path.

If no concrete gap is demonstrated, do not add runtime code.

## Change allowlist for this baseline

- docs/android-rebuild/BRAIN-INTELLIGENCE-ISOLATION.md

Any additional file requires a written reason in the PR and an explicit overlap check against the open Shared Brain V12 PR and other active branches.

## Required validation before merge

- Review the diff and confirm only the allowlisted document changed.
- Confirm no runtime source, build configuration, workflow, dependency, generated asset or lockfile changed.
- Run Markdown/link checks available in CI.
- Confirm PR #104 remains untouched and independently reviewable.
- Keep this PR Draft until the subsequent implementation scope has its own failing regression test, passing CI and reviewed evidence.

## Explicit non-claims

This contract does not claim that Aksara has human-level reasoning, autonomous learning, factual entailment, fully independent multi-provider arbitration, complete device QA or production-ready offline generation. It defines safe ownership and evidence gates for improving the existing system.
