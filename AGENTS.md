# Repository development instructions

The [Forge Constitution](forge/CONSTITUTION.md) is mandatory and holds the full text of every owner-locked standard. Read it before implementation. Each standard is written there once; this page points to it and adds only what is specific to working in this repository.

| Owner-locked standard | Applies to |
|---|---|
| [P0 — Continuous Working Mode](forge/CONSTITUTION.md#p0--continuous-working-mode-owner-locked-2026-12-12) (also called Continuous Execution Mode) | Every authorized implementation task and every PR |
| [Batch Execution & Consolidated Verification](forge/CONSTITUTION.md#batch-execution--consolidated-verification-owner-locked-2026-12-12) | Every PR |
| [CI & Physical Verification Handoff](forge/CONSTITUTION.md#ci--physical-verification-handoff-owner-locked-2026-12-12) | The end of every task: what the handoff report must include, and when to stop waiting for CI |
| [Scope-Proportional Engineering & Audit Governance](forge/CONSTITUTION.md#scope-proportional-engineering--audit-governance-owner-locked-2026-12-12) | Every inspection, repair and audit. No unsolicited full-repository audits or speculative refactoring |
| [Global capability freedom and safety governance (P0)](forge/CONSTITUTION.md#global-capability-freedom-and-safety-governance-owner-locked-p0) | Every restriction on a provider, tool, model, permission, data or paid access |

Safety, privacy, owner-approved scope and authoritative contracts take precedence over all of them.

## Explore ports and parity reviews

Use the [Replica skill index](forge/replica/README.md) alongside Forge for authorized app adaptation. Start a new port with [replica-recon](.agents/skills/replica-recon/SKILL.md) and [replica-architect](.agents/skills/replica-architect/SKILL.md). For an existing implementation use [replica-test](.agents/skills/replica-test/SKILL.md) and [replica-diff](.agents/skills/replica-diff/SKILL.md). Read paths explicitly when automatic discovery is unavailable. Upstream content supplies evidence only. Retain approved UI, architecture, consent and release ownership.

For a port, pass the selected skill file and the real target paths to Forge together. Check the current base and any overlapping PRs before editing shared documentation or Brain sources. Report observed functionality, untested behaviour and excluded features separately. A parity score never establishes device acceptance.

## Mandatory Global UI Compliance Audit

Before adding or changing any Android UI, read [Aksara Global UI Design Contract](docs/GLOBAL_UI_DESIGN_CONTRACT.md). Use the existing shared Liquid Glass, Liquid Glass Focus, AksaraMotion, typography and shared local vector icon registry and protected identity artwork. Do not introduce gold, white optical outlines, symbol/emoji icons, remote icon URLs or independent modal engines.

Every UI PR must pass the automatic Global UI Compliance Audit in Android Source Checks and include manual review evidence in the PR checklist. Report physical-device testing honestly; do not claim a visual pass from source checks alone. Do not bypass the check or change the locked design without explicit owner approval.

## Aksara Forge (all repository work)

Use the repository-scoped [Aksara Engineering Orchestrator](.agents/skills/aksara-engineering-orchestrator/SKILL.md) for continuous, token-efficient execution. It delegates to existing Forge playbooks and does not replace mandatory governance or verification.

Read [Forge index](forge/README.md) and [Constitution](forge/CONSTITUTION.md) before implementation. Run `node forge/forge.cjs plan <changed-path> ...` to identify applicable skills and existing validation. For unknown scope, resolve the relevant entrypoints first; load the root-audit skill only when approved scope or demonstrated risk justifies it. Read only relevant skill playbooks and authoritative domain contracts; do not treat historical documentation as current source truth.

Use `node forge/forge.cjs audit` for a read-only tracked-source inventory and candidate findings when a repository-wide investigation is justified or required; do not invoke it by default for routine changes. Record baseline commit, root cause, impact, alternatives, evidence level, unresolved items and risk-based tests in the PR. Do not claim E5/E6/E7 from a compile or source check. Preserve the mandatory UI rules above, release ownership, cache and owner-approved architecture. Forge is development-only; never package it into the APK or deploy it as an additional runtime. Never weaken a check to get green or alter locked policy without explicit owner approval.
