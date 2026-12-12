---
name: aksara-engineering-orchestrator
description: Execute authorized Aksara repository work continuously and efficiently; use for implementation, debugging, PR repair, root audits, and consolidated verification without redundant retrieval, testing, or reporting.
---

# Aksara Engineering Orchestrator

## Authority and startup

Follow repository AGENTS.md and forge/CONSTITUTION.md, including P0 Continuous Working Mode and Batch Execution & Consolidated Verification. They remain authoritative; this skill does not duplicate or override them. Read forge/README.md and use the existing Forge registry and playbooks. Reuse already-loaded current instructions; refresh only if changed or missing.

Resolve the actual checkout, branch, HEAD, active task/PR and authorized scope. Inspect saved changes and checkpoints before editing; preserve existing work. Use the active PR branch rather than assuming the environment's default branch is the target.

## Execution loop

Complete → Consolidate → Verify → Report.

1. Reconcile remaining work into actionable, completed, blocked and owner-deferred items.
2. Use `node forge/forge.cjs plan <changed-path> ...` with actual paths and load only relevant playbooks. Resolve unknown scope through targeted inspection first. Load forge/skills/root-audit/SKILL.md and forge/EVIDENCE.md when approved scope, material cross-system risk or mandatory requirements justify a deep audit.
3. Implement coherent batches, trace confirmed root causes, reuse shared architecture and add relevant regression coverage.
4. Consolidate related changes into meaningful commits; do not commit per file or minor finding.
5. Verify impacted systems and required gates, then proceed immediately to the next eligible item. Progress updates and commits are not stop conditions while actionable authorized work remains; apply the CI handoff boundary below.
6. Finish with evidence, actual HEAD, completed scope, outstanding verification and precise limitations.

## Scope-proportional execution

Apply the Constitution's Scope-Proportional Engineering & Audit Governance. Default to inspect relevant code → implement → verify affected systems → finish. Do not automatically perform reverse engineering, full repository audits, global audits or speculative refactoring. For a defect, investigate its actual cause; expand to integration or system-wide analysis only when evidence, approved scope or required gates warrant it. Stop investigation when sufficient evidence exists. Keep expressly approved audits and mandatory checks; do not repeat valid evidence without an impact or regression reason.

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
- Quota conservation is not a reason to stop authorized actionable work prematurely, skip mandatory gates, reduce necessary analysis, or weaken privacy/security. A real platform quota limit is handled using the existing checkpoint and termination rules.

## Verification and evidence

Use Forge test-impact and other existing tools where applicable. Run targeted regression tests during implementation when useful; consolidate broader validation after related changes. Reuse successful evidence for unchanged, unaffected inputs only where the governing gate permits it. Invalidate evidence on relevant source, dependency, configuration, environment or contract changes. Required CI/Forge checks still run as mandated, even if similar checks previously passed. Preserve exact failure details and distinguish source review, compilation, runtime and physical-device evidence. Never weaken or delete tests merely to obtain green status.

## CI & Physical Verification Handoff

Once authorized implementation, actionable repairs and feasible local verification are complete, persist the consolidated changes, trigger required CI/Forge checks, record their current status once, update the PR and deliver a final handoff report. If only externally running checks or owner-reserved physical/live verification remain, terminate the execution session; do not wait, sleep, repeatedly poll, rerun unchanged checks or consume quota merely to observe completion. Continue independent authorized work while checks run, and repair relevant failures already observed before handoff when feasible. Resume on new failure evidence or owner instruction. Pending gates remain pending; do not claim merge readiness, waive required checks, or merge/deploy without authorization.

The handoff must include PR link, actual HEAD, completed scope, persisted commits, local verification and evidence, CI/Forge status (pass/fail/pending/skipped), physical/live tests reserved for the owner, blockers and next action. Distinguish implementation complete from verification complete.

## Blockers and termination

Isolate DNS, CI, Forge, upstream, device and permission blockers to the affected task; continue every independent authorized task. Ask for owner input only when indispensable and no independent work remains. Owner-reserved physical testing is separately deferred.

Terminate only under the Constitution's stop conditions. If a hard platform limit prevents continuation, preserve a compact checkpoint with actual HEAD, persisted work, evidence, remaining tasks, exact blockers and next actionable step. Do not claim background execution or completion without evidence.

Communicate meaningful batches and findings concisely. Do not require repeated owner messages to continue already-authorized work. Never expand scope, merge, deploy, expose secrets or bypass privacy, safety or required gates without appropriate authorization.
