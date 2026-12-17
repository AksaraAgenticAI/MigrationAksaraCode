# PR 223 targeted audit

Owner scope: defer 200 new Words of Wisdom entries; preserve existing collection. No scheduler, Cortex runtime, Dreaming architecture, cloud authentication or permission redesign.

Reviewed at 5db975d249f7703f8d162219d1b8bb7931951cd4: NativeIdentity, LocalJourneyMatcher/Catalog, ChatViewModel send/local generation, LocalModelUiCatalog, LocalChatRoute, local runtime, Adaptive menu, ChatGptPlanContent, ProviderIdentity, NativeRequestTrace, AksaraIntelligenceV8, McpChatTools, WorkspaceNavigation, NativeEcosystemBridge, AksaraNativeSystemBridge, WebBrainBridge, voice assets, Sara Dear You, Shared Brain and both offline corpora.

Findings: remaining ChatGPT Plus display/trace strings aligned to ChatGPT (Codex); protocol and cancellation keys unchanged. Native identity copy simplified. Legacy voice asset aligned to canonical policy. Eleven Malay Dear You fallbacks rewritten, retaining English, paired themes, IDs, schedule and formatting. Existing local history prefix recognition and integrity/path checks retained; these protect old private turns and model files, not semantic admission. Ordinary active-model chat needs no command. Bridge transport bounds and actual permissions retained. Chat memory admission remains experimental, device reply unverified. Targeted audit, not exhaustive repository-wide static analysis; connector-only access limits full verification.

Previous HEAD: Cortex preflight and Android source-check passed; compile pending at observation. Native ARM64 skipped. New HEAD requires fresh CI. No device pass claim.

CI follow-up: HEAD c23584e failed two JVM tests: NativeV5ContractTest (missing Native Gateway identity fact), WorkspaceActivityPolicyTest (old display label). Restore the gateway fact, update the expected display label, and align cancellation registry registration/unregistration with the renamed workspace activity; otherwise Stop lookup by label would fail. Protocol identifiers unchanged. Fresh CI required.
