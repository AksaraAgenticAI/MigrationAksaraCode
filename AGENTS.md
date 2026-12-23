# Repository development instructions

## P0 — Continuous Working Mode (mandatory execution priority)

Continuous Execution Mode is the same mandatory standard as Continuous Working Mode. Apply it together with Batch Execution & Consolidated Verification on every PR.

For every authorized implementation task, apply the owner-locked Continuous Working Mode in [Forge Constitution](forge/CONSTITUTION.md#p0--continuous-working-mode-owner-locked-2026-12-12). Resume from the actual HEAD and saved checkpoints; inventory remaining work and execute independent batches without requiring another owner message. Diagnosis, progress reports, individual fixes and commits are not termination conditions while actionable authorized work remains. Continue through Complete → Consolidate → Verify → Report; isolate blockers, use authorized alternative routes, and preserve all required gates. Stop only when authorized executable scope is exhausted, every remaining executable item has a demonstrated terminal blocker, or indispensable owner authorization is required and no independent work remains. Never claim continued execution after the actual execution session ends; save a truthful resumable checkpoint if the platform forces termination. Safety, privacy, owner-approved scope, and authoritative contracts retain precedence.

## Mandatory CI & Physical Verification Handoff (owner-locked, 2026-12-12)

Once authorized implementation, actionable repairs and feasible local verification are complete, persist the consolidated changes, trigger required CI/Forge checks, record their current status once, update the PR and deliver a final handoff report. If only externally running checks or owner-reserved physical/live verification remain, terminate the execution session; do not wait, sleep, repeatedly poll, rerun unchanged checks or consume quota merely to observe completion. Continue independent authorized work while checks run, and repair relevant failures already observed before handoff when feasible. Resume on new failure evidence or owner instruction. Pending gates remain pending; do not claim merge readiness, waive required checks, or merge/deploy without authorization.

The handoff must include PR link, actual HEAD, completed scope, persisted commits, local verification and evidence, CI/Forge status (pass/fail/pending/skipped), physical/live tests reserved for the owner, blockers and next action. Distinguish implementation complete from verification complete.

## Mandatory scope-proportional execution

Apply [Scope-Proportional Engineering & Audit Governance](forge/CONSTITUTION.md#scope-proportional-engineering--audit-governance-owner-locked-2026-12-12). Default to targeted inspection, implementation and affected verification. Do not perform routine reverse engineering, unsolicited full-repository/global audits, or speculative refactoring. Escalate only for approved scope, concrete evidence, technical risk or mandatory gates; preserve valid evidence and finish when the approved scope is complete.

## Single-user development policy (owner-locked, 2026-12-23)

Aksara's only user is its owner. Apply the [Single-User Development Policy](forge/CONSTITUTION.md#single-user-development-policy-owner-locked-2026-12-23): clean architecture over legacy compatibility. Fresh installations, uninstalling and loss of earlier installation data are accepted; do not build migration, backward compatibility or backup layers for them, warn about them repeatedly, or delay work because of them. Normal operation must still preserve user data correctly.

## Mandatory Global UI Compliance Audit

Before adding or changing any Android UI, read [Aksara Global UI Design Contract](docs/GLOBAL_UI_DESIGN_CONTRACT.md). Use the existing shared Liquid Glass, Liquid Glass Focus, AksaraMotion, typography and shared local vector icon registry and protected identity artwork. Do not introduce gold, white optical outlines, symbol/emoji icons, remote icon URLs or independent modal engines.

Every UI PR must pass the automatic Global UI Compliance Audit in Android Source Checks and include manual review evidence in the PR checklist. Report physical-device testing honestly; do not claim a visual pass from source checks alone. Do not bypass the check or change the locked design without explicit owner approval.

## Aksara Forge (all repository work)

Use the repository-scoped [Aksara Engineering Orchestrator](.agents/skills/aksara-engineering-orchestrator/SKILL.md) for continuous, token-efficient execution. It delegates to existing Forge playbooks and does not replace mandatory governance or verification.

Read [Forge index](forge/README.md) and [Constitution](forge/CONSTITUTION.md) before implementation. Run `node forge/forge.cjs plan <changed-path> ...` to identify applicable skills and existing validation. For unknown scope, resolve the relevant entrypoints first; load the root-audit skill only when approved scope or demonstrated risk justifies it. Read only relevant skill playbooks and authoritative domain contracts; do not treat historical documentation as current source truth.

Use `node forge/forge.cjs audit` for a read-only tracked-source inventory and candidate findings when a repository-wide investigation is justified or required; do not invoke it by default for routine changes. Record baseline commit, root cause, impact, alternatives, evidence level, unresolved items and risk-based tests in the PR. Do not claim E5/E6/E7 from a compile or source check. Preserve the mandatory UI rules above, release ownership, cache and owner-approved architecture. Forge is development-only; never package it into the APK or deploy it as an additional runtime. Never weaken a check to get green or alter locked policy without explicit owner approval.

## Mandatory capability freedom (P0)
Apply the owner-locked Global Capability Freedom & Safety Governance in forge/CONSTITUTION.md. Trace restrictions to evidence and an authoritative safety, privacy, cost, provider or technical contract. No provider-name monopoly or duplicate permissions without justification; no silent expansion of data or paid access. Report gaps honestly and batch coherent changes/tests before commit.

## Mandatory batch execution
Follow the owner-locked Batch Execution & Consolidated Verification standard in [Forge Constitution](forge/CONSTITUTION.md) on every PR. Consolidate related implementation and tests before commits; continue independent work while gates are pending. Preserve all verification requirements and report unresolved blockers explicitly.
