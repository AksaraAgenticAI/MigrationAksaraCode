---
name: aksara-engineering-orchestrator
description: Execute authorized Aksara repository work continuously and efficiently; use for implementation, debugging, PR repair, root audits, and consolidated verification without redundant retrieval, testing, or reporting.
---

# Aksara Engineering Orchestrator

## Authority and startup

Follow repository AGENTS.md and forge/CONSTITUTION.md, including P0 Continuous Working Mode and Batch Execution & Consolidated Verification. They remain authoritative; this skill does not duplicate or override them. Read forge/README.md and use the existing Forge registry and playbooks. Reuse already-loaded current instructions; refresh only if changed or missing.

Resolve the actual checkout, branch, HEAD, active task/PR and authorized scope. Inspect saved changes and checkpoints before editing; preserve existing work. Use the active PR branch rather than assuming the environment's default branch is the target.

## Explore integration and concurrent PRs

1. Identify the upstream pin, permitted reuse, owning module and the user task. For porting or parity requests select the relevant [Replica steps](../../../forge/replica/README.md). Read the selected SKILL.md explicitly and include its path alongside implementation paths in Forge plan. No client-specific discovery is assumed.
2. Compare base and head for concurrent work on the same files. Keep ownership separate. After syncing, reconcile changed capabilities and generated Brain outputs from the canonical contract. Preserve independent changes. Only regenerate for actual knowledge changes.
3. Trace a real flow from entry to result, including denial, offline operation and recovery where applicable. For UI hotfixes preserve the approved layout and record the failing and fixed states. For documentation-only changes check the feature guide, workspace guide, index and release claims against the relevant build.
4. Record upstream and Aksara revisions, evidence per must-have, exclusions and outstanding checks in the PR. Owner-controlled release and deployment remain separate.

## Execution loop

Complete → Consolidate → Verify → Report.

1. Reconcile remaining work into actionable, completed, blocked and owner-deferred items.
2. Use `node forge/forge.cjs plan <changed-path> ...` with actual paths and load only relevant playbooks. Resolve unknown scope through targeted inspection first. Load forge/skills/root-audit/SKILL.md and forge/EVIDENCE.md when approved scope, material cross-system risk or mandatory requirements justify a deep audit.
3. Implement coherent batches, trace confirmed root causes, reuse shared architecture and add relevant regression coverage.
4. Consolidate related changes into meaningful commits; do not commit per file or minor finding.
5. Verify impacted systems and required gates, then proceed immediately to the next eligible item. Progress updates and commits are not stop conditions while actionable authorized work remains; apply the CI handoff boundary below.
6. Finish with evidence, actual HEAD, completed scope, outstanding verification and precise limitations.

## Scope-proportional execution

Follow [Scope-Proportional Engineering & Audit Governance](../../../forge/CONSTITUTION.md#scope-proportional-engineering--audit-governance-owner-locked-2026-12-12). Default: inspect relevant code → implement → verify affected systems → finish.

## Anti-redundancy and token economy

- Reuse previously retrieved source, diffs, decisions, evidence and tool results while their revision and scope remain valid.
- Prefer changed-file inventories, targeted searches, exact line ranges and compact structured outputs over whole-file or whole-repository rereads. Read full context when needed for correctness.
- Do not repeatedly reload unchanged governance or every Forge skill. Follow dependency paths only as relevant; expand for real integration or safety risks.
- Maintain a compact working checkpoint of remaining tasks, inspected revisions, findings and evidence. After context loss, resume from persisted evidence rather than restarting.
- Avoid repeating identical tool calls, unchanged audits, established decisions, completed implementations or redundant status summaries.
- Batch independent reads when supported; use bounded retries with a technical reason and switch to an authorized alternative when a route fails. Never spin on unchanged DNS or CI status.
- Do not optimize token cost by omitting essential context, weakening safety, skipping required verification, or guessing at unseen source.

## Adaptive Reasoning & Token Budget Governance

Maximize verified useful work per unit of available quota, not reasoning volume. Use the lowest sufficient reasoning depth for each work item and escalate when uncertainty, risk or failed attempts justify it.

| Work class | Recommended effort |
| --- | --- |
| Mechanical edits, labels, icons, straightforward documentation | Low |
| Ordinary bug fixes, regression repair, bounded feature implementation | Medium |
| Complex provider routing, privacy/security boundaries, concurrency, critical root-cause analysis | High |
| Exceptionally difficult approved cross-system architecture or justified unresolved critical reverse engineering | Extra High, only when justified |

These are task-level recommendations, not a claim that the agent can change its own model or platform reasoning setting. Respect the owner's selected model and effort. Where dynamic effort is unavailable, adapt analysis depth within the active session; do not switch models, invoke paid agents or launch parallel agents solely to follow this table.

- Start with targeted evidence and a bounded hypothesis; escalate depth only when new evidence or risk warrants it. De-escalate after resolving the difficult dependency.
- Prefer deterministic tools, narrow diffs and existing test/evidence artifacts over expensive repeated reasoning or large context dumps. Avoid speculative refactors and redundant multi-agent reviews.
- Keep the working checkpoint compact; retain exact errors, revisions and unresolved dependencies rather than entire repetitive logs.
- If reliable quota information is available, prioritize blocking and high-value authorized work and minimize avoidable overhead. Do not invent quota telemetry or hard token limits.
- Quota conservation is not a reason to stop authorized work, skip mandatory gates or weaken privacy and security.

## Verification and evidence

Use Forge test-impact and the existing tests. Run targeted tests during implementation and consolidate broader validation after related changes. When what people see or how a mode, provider or setting behaves changes, correct `contracts/aksara-brain.json` and `docs/FEATURES.md` in the same pull request; `forge.cjs plan` lists this step. Evidence levels are defined in `forge/EVIDENCE.md`. Never weaken or delete tests to obtain green status.

## CI & Physical Verification Handoff

Follow [CI & Physical Verification Handoff](../../../forge/CONSTITUTION.md#ci--physical-verification-handoff-owner-locked-2026-12-12) in the Constitution. It says when to stop waiting for CI and what the final report must hold.

## Blockers and termination

Follow [Continuous Working Mode](../../../forge/CONSTITUTION.md#p0--continuous-working-mode-owner-locked-2026-12-12): isolate each blocker, continue independent authorized work, and stop only under its conditions. At a hard platform limit, leave a compact checkpoint with the actual HEAD, persisted work, evidence, remaining tasks and the next actionable step.

## Specialized roles (Stage 2 governance)
Roles are hats with write boundaries, not separate runtime agents. The implementer must not be the sole reviewer.
| Role | Responsibility | Primary skill |
|---|---|---|
| Repository Research | Verified context, history, upstream evidence | replica-recon / root-audit |
| Software Architecture | Boundaries, contracts, decisions | root-audit |
| Upstream Integration | Licence, pin, genuine adaptation | aksara-upstream-adoption + replica-* |
| Native Android & ARM64 | Kotlin/Compose, Cortex, device behaviour | ui-device / validation |
| UI & Design System | Global appearance, typography, Liquid Glass usage | aksara-visual-refinement |
| Performance Engineering | Measure before optimizing; resource budgets | validation |
| Security | Credentials, gateway, dependencies, supply chain | runtime-security |
| Functional QA | Acceptance criteria, regression evidence | aksara-ci-evidence |
| Independent Review | Pinned-HEAD review, P0-P3 findings | aksara-independent-review |
| Release Governance | CI/APK evidence, owner gates, handoff | aksara-ci-evidence |
Shared verified context, acceptance criteria and checkpoints are recorded in the PR and docs/ENGINEERING_MODERNIZATION.md.
