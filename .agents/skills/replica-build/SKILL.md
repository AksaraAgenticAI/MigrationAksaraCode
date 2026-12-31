---
name: replica-build
description: Implement a licensed native Explore workflow with real input, output and recovery.
---

# Implement a licensed native Explore workflow with real input, output and recovery.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Follow the architecture plan. Record pins and notices for reused files. Connect the existing directory route to a real action, persistence or explicit export and a verified result. Keep file access scoped to user selection.
2. Handle empty data, revoked access, cancellation, failure and restart. Release streams and jobs with their owner. Keep existing data readable. Avoid placeholder successes and unrequested dependencies.
3. Update the matrix with implementation paths and tests. Route service changes to replica-backend and validate the entire flow with replica-test.
