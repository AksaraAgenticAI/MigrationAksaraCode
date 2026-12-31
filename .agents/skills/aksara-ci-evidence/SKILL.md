---
name: aksara-ci-evidence
description: Tie Aksara CI, test and APK claims to exact HEAD SHAs and honest evidence levels.
---
# Aksara CI Evidence
- Record baseline SHA, branch HEAD, workflow/check names and conclusions at that exact HEAD.
- A running, skipped or unreadable check is pending, not passed. Green CI is not physical-device acceptance or production readiness.
- Android/APK evidence comes from the existing GitHub Actions pipeline when no local Java/Android SDK exists; do not install unnecessary local infrastructure.
- Report pass/fail/skip counts only from executed suites; searched test counts are inventory, not results.
- Keep physical-device criteria as an owner checklist until device evidence exists.
