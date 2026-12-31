---
name: replica-diff
description: Measure behavioural parity and list verified gaps against a pinned upstream.
---

# Measure behavioural parity and list verified gaps against a pinned upstream.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Match upstream and port using the same synthetic input. Compare data, ordering, saved state, failure and recovery. Treat intentional Aksara styling differences separately. Link evidence in each row.
2. Run the local parity command in the guide. Inspect malformed rows, exclusions, missing must-haves and empty denominators before quoting any score. A partial flow needs the missing step in notes. A nonzero scorer exit for invalid or no-count evidence requires repairing the matrix, not suppressing the exit. Use Forge runtime and screenshot evidence separately; no layout score replaces an actual user workflow.
3. Report verified coverage by area, untested paths, blocked must-haves and the next reproducible check. Numerical coverage alone cannot authorize release.
