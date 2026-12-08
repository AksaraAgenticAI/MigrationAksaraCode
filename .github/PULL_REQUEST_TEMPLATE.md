## Summary

Describe the change and why it is needed.

## Validation

- [ ] Android Source Checks pass.
- [ ] Android compile and JVM tests pass (for Android changes).
- [ ] Cortex Workstation → Cortex QA passes (for Cortex/runtime changes).
- [ ] Gateway regression passes (for gateway changes).
- [ ] Physical-device testing is recorded when UI, lifecycle, permissions, or runtime behavior changes.
- [ ] APK/artifact claims are tied to the exact source commit and verified checksums.

## Global UI Compliance Audit (mandatory for UI changes)

- [ ] Shared Attachment glass, focus, Spring Motion, neutral theme, typography, native icons and provider logo sizing follow the design contract.
- [ ] No new gold accent, hard white outline, symbol/emoji or remote icons, redundant navigation/text or duplicate visual engine.
- [ ] All impacted routes reviewed for compact/large layout, Light/Dark, modal nesting/dismissal, input, accessibility and performance.
- [ ] Automated Global UI Compliance Audit passed; manual evidence or explicitly deferred device checks are listed below.

UI impact / routes:
Manual review evidence and untested items:
Non-UI changes: state why this section does not apply.

See [Global UI Design Contract](docs/GLOBAL_UI_DESIGN_CONTRACT.md).

## Release and scope

- [ ] No secrets, credentials, user data, or generated signing material are committed.
- [ ] Kali payload workflow remains manual unless this PR explicitly changes its ownership.
- [ ] No production/public release is implied by a QA artifact.
- [ ] Protected/read-only user content and locked UI scope are unchanged, or the approved exception is documented.

## Evidence

Link relevant CI runs, screenshots, logs, or test reports.

## Aksara Forge evidence

- Baseline commit / impacted domains / relevant Forge skills:
- Root cause or explicit unknown / cross-system impact:
- Existing components reused / alternatives and trade-offs:
- Tests executed, evidence levels and links:
- Tests not executed, unresolved findings and next action:
- Regression prevention / approved exceptions (if any):
