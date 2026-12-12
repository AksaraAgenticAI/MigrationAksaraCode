# Repository development instructions

## Mandatory Global UI Compliance Audit

Before adding or changing any Android UI, read [Aksara Global UI Design Contract](docs/GLOBAL_UI_DESIGN_CONTRACT.md). Use the existing shared Liquid Glass, Liquid Glass Focus, AksaraMotion, typography and native icon registry. Do not introduce gold, white optical outlines, symbol/emoji icons, remote icon URLs or independent modal engines.

Every UI PR must pass the automatic Global UI Compliance Audit in Android Source Checks and include manual review evidence in the PR checklist. Report physical-device testing honestly; do not claim a visual pass from source checks alone. Do not bypass the check or change the locked design without explicit owner approval.

## Aksara Forge (all repository work)

Read [Forge index](forge/README.md) and [Constitution](forge/CONSTITUTION.md) before implementation. Run `node forge/forge.cjs plan <changed-path> ...` to identify applicable skills and existing validation. For unknown scope, inspect the repository and load the root-audit skill. Read only relevant skill playbooks and authoritative domain contracts; do not treat historical documentation as current source truth.

Use `node forge/forge.cjs audit` for a read-only tracked-source inventory and candidate findings. Record baseline commit, root cause, impact, alternatives, evidence level, unresolved items and risk-based tests in the PR. Do not claim E5/E6/E7 from a compile or source check. Preserve the mandatory UI rules above, release ownership, cache and owner-approved architecture. Forge is development-only; never package it into the APK or deploy it as an additional runtime. Never weaken a check to get green or alter locked policy without explicit owner approval.

## Mandatory capability freedom (P0)
Apply the owner-locked Global Capability Freedom & Safety Governance in forge/CONSTITUTION.md. Trace restrictions to evidence and an authoritative safety, privacy, cost, provider or technical contract. No provider-name monopoly or duplicate permissions without justification; no silent expansion of data or paid access. Report gaps honestly and batch coherent changes/tests before commit.

## Mandatory batch execution
Follow the owner-locked Batch Execution & Consolidated Verification standard in [Forge Constitution](forge/CONSTITUTION.md) on every PR. Consolidate related implementation and tests before commits; continue independent work while gates are pending. Preserve all verification requirements and report unresolved blockers explicitly.
