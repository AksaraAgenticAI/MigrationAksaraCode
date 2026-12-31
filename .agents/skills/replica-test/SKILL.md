---
name: replica-test
description: Verify native port behaviour and collect reproducible regression evidence.
---

# Verify native port behaviour and collect reproducible regression evidence.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Turn every must-have into setup, action, expected output and observable assertion. Include malformed input, permission denial, cancellation, process recreation and offline paths. Use synthetic records.
2. Run the relevant Forge checks and focused tests. For Android, exercise entry from Explore, back navigation, theme persistence and a second launch. Reopen exported files in an independent reader where possible.
3. Record build SHA, environment, steps and actual result per row. Distinguish source, emulator and phone evidence. Reproduce failures before repairs and rerun affected cases.
