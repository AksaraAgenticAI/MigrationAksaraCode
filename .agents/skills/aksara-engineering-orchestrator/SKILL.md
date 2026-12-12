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
2. Use `node forge/forge.cjs plan <changed-path> ...` with actual paths and load only relevant playbooks. For unknown or cross-system scope, follow forge/skills/root-audit/SKILL.md and forge/EVIDENCE.md. Respect mandatory repository-wide audit requirements.
3. Implement coherent batches, trace confirmed root causes, reuse shared architecture and add relevant regression coverage.
4. Consolidate related changes into meaningful commits; do not commit per file or minor finding.
5. Verify impacted systems and required gates, then proceed immediately to the next eligible item. Progress updates, commits and pending checks are not stop conditions.
6. Finish with evidence, actual HEAD, completed scope, outstanding verification and precise limitations.

## Anti-redundancy and token economy

- Reuse previously retrieved source, diffs, decisions, evidence and tool results while their revision and scope remain valid.
- Prefer changed-file inventories, targeted searches, exact line ranges and compact structured outputs over whole-file or whole-repository rereads. Read full context when needed for correctness.
- Do not repeatedly reload unchanged governance or every Forge skill. Follow dependency paths only as relevant; expand for real integration or safety risks.
- Maintain a compact working checkpoint of remaining tasks, inspected revisions, findings and evidence. After context loss, resume from persisted evidence rather than restarting.
- Avoid repeating identical tool calls, unchanged audits, established decisions, completed implementations or redundant status summaries.
- Batch independent reads when supported; use bounded retries with a technical reason and switch to an authorized alternative when a route fails. Never spin on unchanged DNS or CI status.
- Do not optimize token cost by omitting essential context, weakening safety, skipping required verification, or guessing at unseen source.

## Verification and evidence

Use Forge test-impact and other existing tools where applicable. Run targeted regression tests during implementation when useful; consolidate broader validation after related changes. Reuse successful evidence for unchanged, unaffected inputs only where the governing gate permits it. Invalidate evidence on relevant source, dependency, configuration, environment or contract changes. Required CI/Forge checks still run as mandated, even if similar checks previously passed. Preserve exact failure details and distinguish source review, compilation, runtime and physical-device evidence. Never weaken or delete tests merely to obtain green status.

## Blockers and termination

Isolate DNS, CI, Forge, upstream, device and permission blockers to the affected task; continue every independent authorized task. Ask for owner input only when indispensable and no independent work remains. Owner-reserved physical testing is separately deferred.

Terminate only under the Constitution's stop conditions. If a hard platform limit prevents continuation, preserve a compact checkpoint with actual HEAD, persisted work, evidence, remaining tasks, exact blockers and next actionable step. Do not claim background execution or completion without evidence.

Communicate meaningful batches and findings concisely. Do not require repeated owner messages to continue already-authorized work. Never expand scope, merge, deploy, expose secrets or bypass privacy, safety or required gates without appropriate authorization.
