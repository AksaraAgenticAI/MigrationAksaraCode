# Chat architecture ownership audit

Baseline: Full Root Audit merge 681cb4e. Reviewed refactoring head 779dc17 (13 commits, 24 changed files; Android Source Checks 48176440063 and Dependency SBOM 48176440229 successful).

ChatViewModel remains the UI lifecycle owner and canonical state coordinator. Size: 1021 lines including terminal split, down from 1682. Seventeen extracted production files isolate existing responsibilities; four new JVM test files exercise component contracts. This is a scoped Main Chat refactoring, not a complete repository architectural rewrite.

| Ownership | Boundary |
|---|---|
| UI state, request ID, lifecycle job, saved context, canonical stores and shared locks | ChatViewModel |
| Derived vector/graph runtime, installation, index fingerprint/erasure | ChatDerivedContextCoordinator |
| Canonical saves, session import/export/delete, local erase, workspace checkpoint | ChatSessionPersistence / ChatSessionMutationCoordinator / ChatLocalEraseCoordinator / ChatWorkspaceCheckpointCoordinator |
| Transport, typed handoff, payload and response projection | ChatInferenceTransport / ChatInferencePayloadBuilder / ChatInferenceReducer |
| Streaming, approval, device link, provider refresh | ChatStreamCoordinator / ChatMcpApprovalCoordinator / ChatDeviceLinkController / ChatProviderRefreshCoordinator |
| Autonomous execution/recovery, summary/review, context identity | ChatAutonomousTurnRunner / ChatAutonomousRecovery / ChatContextMaintenance / ChatContextFingerprint |

Source-level review: one constructor each for canonical session/context/draft stores, vector and graph stores, device-link session and unified context engine across 18 reviewed files. No detached scope construction. Shared locks remain in ViewModel; erase order archive -> context -> pending. Session deletion removes derived context before archive commit. Final streaming flush precedes save; transport collection releases scheduler before typed handoff. Forge ownership checks and negative fixtures codify these invariants. These are bounded source contracts, not formal concurrency proof.

No UI sources, gateway, provider configuration, production Workstation or release workflow changed. Context selection and main orchestration deliberately remain lifecycle-owned. P32 independent rootfs equality, live-provider validation and physical ARM64/device tests remain separate open findings.

Successful run 48176440063 did not capture emulator evidence because the workflow enables IR/device capture for changes to forge/. This audit adds real architecture contracts within Forge, reactivating existing verification. Do not claim final visual parity until new artifact compared with PR136 artifact 16207917372 on matching device/locale. Baseline is candidate technical evidence, not owner-approved physical UI.
