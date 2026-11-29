# Main Chat intelligence checkpoint (partial)

Baseline development: 0b688592202fddc0d607038f1f632cedfc62f900; Cortex PR #4 merged. Branch: fix/main-chat-intelligence-checkpoint. Root and nested AGENTS.md absent in the complete baseline tree. No merge/deploy authorized. Owner clarification: preserve existing memory ON by default and /agent behavior. Do not modify either subsystem.

## Audit and execution map
Repository inventory: 1003 tree entries. Static inspection: ChatViewModel, ChatApi, WebBrainBridge, NativeRequestPolicy, NativeInferenceScheduler, NativeRuntimeOrchestrator, LocalReasoningEngine, ContextPolicy, AttachmentContinuity, SessionStore, SessionTimeline, SessionMerge, ChatBranching, provider identity and selected tests/workflows. This is not a full 60-domain audit.
Request path: ChatViewModel.send -> persist user/pending assistant -> native intent/tool or WebBrainBridge payload -> NativeRequestPolicy -> ChatApi -> native Netlify gateway -> NDJSON Delta/Done -> state -> encrypted archive. Shared inference scheduler limits two concurrent calls. Explicit native tool handoff runs after releasing the inference permit.
Backend source is absent; contracts/web contains frozen reference files, not deployable Netlify functions. Native chat endpoints /.netlify/functions/aksara-native-chat and /.netlify/functions/aksara-native-stream; nativeProtocol=1. Provider adapter/model availability and real search must be verified against the actual backend.

## Confirmed static defects / changes
- restore() put the entire multi-session archive into visible messages, then send() used those messages as conversation context. Restore now selects the latest indexed conversation; older sessions remain in archive and individually selectable.
- HTTP call has 170-second cap but ViewModel cancelled at 120 seconds. Share a 170-second transport constant and 190-second bounded outer collection budget (20 seconds dispatch/scheduler allowance). This does not prove latency improved; it avoids premature cancellation relative to existing HTTP policy.
- Other observations deferred: AI Horde exists in provider identity but is absent from ordinary NativeRequestPolicy candidates; verify backend queue support before changing. Native Linux probe references legacy PRoot; protected Cortex integration requires separate contract verification. Attachment bytes retained in RAM only; persistence continuity requires design/permission audit. Do not change memory or agent behavior without owner approval.

## Progress and verification
P0/P1: two source fixes implemented; five inline static assertions executed successfully against proposed content. Added corresponding Node source-contract test; not executed in GitHub CI at commit creation. No Android/JVM, authenticated provider, physical device, backend, benchmark or APK execution performed. No acceptance item marked PASS based on static checks.
P2–P5: pending. Full module execution map, provider matrix, live benchmarks, and independent review not completed.
Acceptance statuses: C01–C10, P01–P10, M01–M10, W01–W10, T01–T10, V01–V10, S01–S10: NOT TESTED, except device/live provider/backend-dependent portions BLOCKED in this connector-only session. Existing Cortex evidence is not evidence for these changes.
APK: NOT BUILT. No production deployment. Existing Cortex QA workflow restricts execution to development or fix/cortex-* manual dispatch; do not merge simply to obtain a build. Use an authorized isolated-branch build runner.
