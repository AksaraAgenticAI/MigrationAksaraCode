---
name: replica-deploy
description: Review release readiness and rollback for Aksara integrations without deploying.
---

# Review release readiness and rollback for Aksara integrations without deploying.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Identify whether the change affects documentation, APK, Cortex artifacts or gateway data. Match candidate SHA to checks and artifacts. Verify required source, licence, build, upgrade and device evidence for affected paths.
2. For service changes record compatibility with installed APKs, rollout order, a last known good revision and rollback checks. Verify that rollback preserves user data. Flag irreversible migrations explicitly.
3. Return a readiness decision with blockers and owner actions. Do not merge, sign, trigger a release, change production settings or deploy from this skill.
