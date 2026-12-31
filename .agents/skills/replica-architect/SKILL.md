---
name: replica-architect
description: Plan native Android ownership and data flow for a scoped Explore port.
---

# Plan native Android ownership and data flow for a scoped Explore port.

Follow [AGENTS.md](../../../AGENTS.md) and the [Replica guide](../../../forge/replica/README.md) within the authorized scope.

1. Compare the feature inventory with existing Explore routes and services. Identify the smallest reusable engine and map it to Kotlin callers. Check dependencies, minSdk, ARM64 support, APK size and lifecycle cost before adopting code.
2. Trace input URI, permission duration, in-memory state, saved record, cancellation and deletion. Identify who owns each transition across Chat, Cortex and the module. Document what survives process death.
3. Return a file-level plan and acceptance cases. Start with one user journey that can be tested through the actual route.
