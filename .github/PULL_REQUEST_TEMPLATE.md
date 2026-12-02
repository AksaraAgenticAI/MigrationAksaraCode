## Summary

Describe the change and why it is needed.

## Validation

- [ ] Android Source Checks pass.
- [ ] Android compile and JVM tests pass (for Android changes).
- [ ] Cortex Workstation → Cortex QA passes (for Cortex/runtime changes).
- [ ] Gateway regression passes (for gateway changes).
- [ ] Physical-device testing is recorded when UI, lifecycle, permissions, or runtime behavior changes.
- [ ] APK/artifact claims are tied to the exact source commit and verified checksums.

## Release and scope

- [ ] No secrets, credentials, user data, or generated signing material are committed.
- [ ] Kali payload workflow remains manual unless this PR explicitly changes its ownership.
- [ ] No production/public release is implied by a QA artifact.
- [ ] Protected/read-only user content and locked UI scope are unchanged, or the approved exception is documented.

## Evidence

Link relevant CI runs, screenshots, logs, or test reports.
