# Aksara Unified Intelligence & System Architecture — Master Audit

Status: consolidated audit and regression-protection implementation; draft PR remains subject to founder review.

## Baseline and boundaries

- Audited `main` at `bca0e45319ecf84e9316f2ddabc019210a7b5a0c` (13 December 2026).
- PRs #175–184 are merged ancestors of this baseline. Their per-PR reconciliation is below.
- PR #185 (`forge/aksara-askesis`) remains a separate draft and is not part of this branch.
- Android remains the owner of canonical Unified Memory, encrypted notes, session archive, retrieval and provider-independent context selection. The Master scope verifies and protects this implementation; memory evolution remains separate.
- No additional provider router, memory database, model runtime, tool executor, gateway or UI surface is introduced.
- Existing Liquid Glass and Light/Dark governance, provider authorization, Cortex ownership and release boundaries remain authoritative.

## Reconciled PR history

| PR | Merged implementation carried forward | Current verification and remaining boundary |
|---|---|---|
| #175 | Unified connector catalogue, encrypted registration, OAuth/approval binding, provider tool admission and bounded dispatch. | Exact-head source/build checks passed. Live account authorization and external connector behavior remain environment-dependent. |
| #176 | Adaptive credential vault and request-scoped credential transport/redaction, reusing current provider adapters. | Exact-head checks passed. Real provider credential and account behavior are not asserted by source fixtures. |
| #177 | Global UI follow-up and shared visual/material corrections after connectors. | Source checks passed; physical visual review remains owner/device evidence. |
| #178 | Cortex workspace, SSH, agent session ownership and permission forwarding. | Its Cortex APK compile failed at the merged feature head (run 49002567324). Later `main` Cortex QA run 49103870708 passed at this audit baseline; the old failure is superseded for current `main`. This is build evidence, not proof of every remote host/provider. |
| #179 | Shared visual surfaces, privacy, Today/live data and Cortex SSH follow-up. | Exact-head checks passed; live service and physical UI cases remain separate. |
| #180 | Liquid Glass material lifecycle and theme-state stability. | Exact-head checks passed; no new visual baseline or material policy is inferred. |
| #181 | Cortex selector and visual regression repairs. | Exact-head checks passed. Existing destinations, profile selection and SSH review remain. |
| #182 | Unified Android context/memory ownership, encrypted state, archive filtering, derived-index rebuild and revision markers. | Android compile, source checks and SBOM passed at its exact head. Component and serializer evidence does not replace cold-process, provider or device proof. |
| #183 | Performance and visual integrity, including resource-independent glass rendering and storage/context performance repairs. | Android compile/source/SBOM passed at exact head. Performance numbers require comparable executed workloads. |
| #184 | Natural-memory capture/retrieval refinements using the canonical profile, encrypted store, existing E5/graph and local runtime. | Android compile, llama.cpp ARM64, source checks and SBOM passed at exact head; seven other checks were skipped. Tiny-model candidates were rejected in the documented synthetic evaluation. No general model-quality or physical extraction claim is made. |

## Audit method and root findings

- Compared PR metadata, changed-file inventories, merge ancestry, exact-head check runs, and current-main Cortex/Android workflow runs for #175–184. The only failed exact-head check found was PR #178's Cortex APK build; current-main Cortex QA now passes at the audited baseline.
- Re-ran the existing Forge inventory, lexical import/Gradle graph, history and observatory at the baseline. The graph reports zero import-cycle candidates. Eight `CortexAgentRuntime` import ambiguities point to the intentional `cortex`/`noCortex` source-set implementations; they are not evidence of two active runtimes. Lexical graph limitations are retained.
- Reused the existing regression, privacy, provider, storage, MCP, camera, voice, media, Cortex and release suites. Source owners were already present in all 35 domains; no duplicate implementation was justified by the audit.
- Confirmed two actionable root gaps: Source Checks keyed full Forge/isolated emulator evidence to a fixed list of master branch names and omitted this Master branch; memory capture, encrypted persistence/reopen, provider serialization and New Chat recall were only covered in separate tests. The workflow branch contract and an end-to-end production-path test close those gaps.
- Source-history hotspots and the two identical Linux branding file pairs remain candidates only. Their size/identity is not proof of a runtime defect; the files serve separate build-source and packaged-asset roles. No speculative refactor or deletion was made.

## 35-domain disposition

`Existing` means the audited capability is already owned by a current component and was retained. It does not mean every live integration is certified. `Added` identifies the regression or audit protection introduced by this Master PR. All CI evidence is commit-bound; provider, physical-device, privacy and account claims remain unverified unless explicitly exercised.

| # | Domain | Current owner and audit disposition | Evidence or open boundary |
|---:|---|---|---|
| 1 | Adaptive AI | `ChatViewModel`, `AdaptiveCredentialProviders`, `ProviderHealthSnapshot`; one chat entry path and existing route selection. | `main-chat-intelligence.test.cjs`, provider health and adaptive credential contracts; live provider outcomes remain unverified. |
| 2 | Memory Intelligence | `AksaraMemoryProfile`, `SessionContextStore`, `ChatContextMaintenance`; canonical Android memory is reused. Added capture → encrypted persistence → reload → New Chat → local recall instrumentation through Voice transcript intake. | `NativeSessionPersistenceTest.naturalVoiceFactPersistsEncryptedAndRecallsAfterNewChatWithoutNetwork`; isolated offline emulator execution pending on this head. No memory model selection or long-term evolution is included. |
| 3 | Context Intelligence | `ContextPolicy`, `UnifiedContextEngine`, `ChatDerivedContextCoordinator`; existing selection, revision filtering and bounded derived recall. | `UnifiedContextEngineTest`, `ContextContinuityRegressionTest`; E5/device ranking quality remains unverified. |
| 4 | Knowledge Engine | `engine/knowledge-graph` and canonical notes remain the graph/knowledge owners. | `KnowledgeGraphTest` plus source-check gate; graph relations are not promoted to verified factual claims. |
| 5 | Provider Architecture | `ProviderIdentity`, `ChatApi`, `AdaptiveCredentialProviders`, gateway `aksara-native-provider-router.js`; no new router. | Provider/source contracts; real credentials, quotas and remote model behavior need authorized live runs. |
| 6 | Agentic Intelligence | `AutonomousCore`, `NativeRuntimeOrchestrator`, queue, `EngineeringApprovalInbox` and receipt validation remain the execution path. Sara Personal Assistant is included as an integration target over this path; no Sara-specific source entrypoint or behavior contract exists in the audited tree, so Sara behavior is explicitly unverified and no second agent runtime was invented. | `NativeRuntimeOrchestratorTest`, `cortex-agentic-v60.test.cjs`, bridge/receipt tests. Sara acceptance needs an owner-defined workflow/identity contract. |
| 7 | Tools & Connectors | `McpServerRegistry`, `McpConnectorCatalog`, `McpIntegrationService`, consent and schema validation remain. | `McpConnectorCatalogTest`, `McpSecurityProtocolTest`, `McpChatToolsTest` and PR #175 history; live OAuth/connector accounts remain unverified. |
| 8 | Multimodal Intelligence | `CameraVisionDialog`, `AttachmentReader`, `AksaraMediaModules`; existing image/document/media routes remain. | Camera/media/attachment source checks; real sensors and model/provider media behavior require device/runtime evidence. |
| 9 | Gateway & Backend | Gateway `aksara-native-chat.js`, `aksara-native-provider-router.js` and `aksara-shared-brain.js` remain the inference boundary. | `aksara-native-gateway.test.cjs`, `aksara-mesh-shared-brain.test.cjs`; deployed contract and provider credentials are not changed or probed by this PR. |
| 10 | Local Intelligence | `LocalChatRuntime`, `LocalChatRoute` and llama.cpp remain optional/explicit; local inference has no automatic cloud fallback. | Local route contracts and Android compile; quality/latency requires approved installed models and physical ARM64 execution. |
| 11 | System Architecture | `settings.gradle.kts`, app source sets and Workstation → Cortex → APK ownership remain. | Forge lexical graph has no import-cycle candidates; Cortex/no-Cortex duplicate symbol imports are expected variant alternatives. |
| 12 | Security & Privacy | `NativeSensitiveInput`, `NativeSemanticRetrieval`, provider vaults, encrypted stores, dispatch validation and approval boundaries remain. | `PrivacyAndEvidenceBoundaryTest`, MCP security tests and source/security suites; no external penetration test is claimed. |
| 13 | Global Integration | Android, gateway, Voice, MCP and Cortex entrypoints remain under their existing owners. | Full Source Checks and targeted integration suites; external account/runtime integration remains conditional. |
| 14 | Aksara Forge | Existing development-only Forge remains the planning, evidence and regression harness. This branch is added to its full audit opt-in. | `forge/*.test.cjs`, full audit/IR workflow and isolated instrumentation; Forge remains absent from APK/runtime. |
| 15 | Unified Capability Engine | `AksaraNativeCapabilities`, model profiler and `NativeRuntimePlanner` reuse provider/tool registries and request policy. | `AksaraNativeCapabilitiesTest`, `ModelCapabilityProfilerTest`; unknown runtime support remains unverified. |
| 16 | Prompt Architecture | `NativeIdentity`, `ChatInferencePayloadBuilder`, `ChatGptPlanRouting` and gateway validators retain prompt ownership. | Prompt/privacy/parity route contracts; no payload from a live account is collected. |
| 17 | Identity Intelligence | `NativeIdentity` and `ProviderIdentity` remain separate, stable identities. | `ProviderIdentityTest`, main chat tests; Sara identity alignment remains unverified pending its product contract. |
| 18 | Session Architecture | `SessionStore`, `ChatSessionPersistence`, per-session context and checkpoint boundaries remain. | `NativeSessionPersistenceTest` includes encrypted reopen and the new end-to-end memory regression. Process-kill physical testing remains separate. |
| 19 | Voice Intelligence | `LiveVoiceClient` and Voice transcript handoff reuse Android context/memory ownership. | `LiveVoiceLifecycleTest`, voice/session regression suites; live speech/provider conversation was not run here. |
| 20 | Camera Vision Ultimate | `CameraVisionDialog` and existing camera pipeline/model path remain. | `CameraUltimateModeTest`, `CameraAcceleratorDeviceTest`, packaged accelerator verification; real sensors and physical acceptance remain unverified. |
| 21 | Ambient Intelligence | `AmbientProfile`, `AmbientIntelligence` retain foreground/task-entry ownership. | `AmbientIntelligenceTest`, ambient source regressions; app-switch/thermal observations remain device evidence. |
| 22 | Media Architecture | `AksaraMediaModules`, Media3 playback and existing editor pipeline remain selected implementations. | Media streaming/editor source tests; codec and performance parity require device workloads. |
| 23 | Dashboard Intelligence | `TodayRepository`, `TodayDashboardViewModel` and existing Today routes own dashboard state. | Today parser/reliability/navigation contracts; live location, finance and feed availability are not claimed from source alone. |
| 24 | Observability | `ProviderTelemetry`, request trace and measured counters remain; no fabricated quality scores added. | `ProviderTelemetryRegressionTest`, Forge observatory; missing live samples remain explicitly unmeasured. |
| 25 | Account Architecture | `PersonalProviderVault`, `ChatGptPlanVault`, `CortexProfileVault` retain distinct account scopes. | Vault/credential contracts; account login/revocation require real account sessions. |
| 26 | Storage Architecture | `SessionStore`, `SessionContextStore`, vector/graph stores remain encrypted/canonical owners. | Encrypted reopen, opt-out and deletion contracts; crash/power-loss testing on physical storage remains separate. |
| 27 | Attachment Intelligence | `AttachmentContinuity`, `AttachmentSendPolicy`, local readers and sharing disclosure remain. | `AttachmentContinuityTest`, `AttachmentSendPolicyTest`; real file-provider and large-device-file behavior needs runtime evidence. |
| 28 | Capability Freedom | Owner-locked Constitution and existing routing preserve safety/privacy/cost/authorization guards. | Capability/routing tests; no broad access or paid fallback is added. |
| 29 | Distribution Architecture | Basic/Full and Cortex build/distribution owners remain unchanged. | Current-main Cortex QA passed; no release publication or signing change is included. |
| 30 | Technical Debt | Forge size/history/duplicate reports remain candidates; no large source or byte-identical asset pair changed without a behavior defect. | Forge inventory records 1,294 tracked blobs and 870 source blobs; these are not defect counts. |
| 31 | Documentation Intelligence | This file adds the 35-domain evidence ledger and records unknowns instead of implying completion. | Locked-domain count is checked by `unified-intelligence-system-master.test.cjs`. |
| 32 | Resource Management | `NativeResourceGovernor`, `NativeInferenceScheduler` and bounded route budgets remain shared. | Source/build gates; physical thermal, RAM, CPU and battery measurements remain unverified. |
| 33 | Supply Chain Integrity | Existing dependency pins, SBOM and asset/license checks remain authoritative. | Exact-head SBOM/source checks; no third-party dependency or model weight is introduced. |
| 34 | Global Functional Parity | Root and Android test inventory covers gateway, visual, local, and Cortex contracts. | Source Checks inventory and compilation; device/live/provider parity remains limited to executed evidence. |
| 35 | Cortex SSH & Remote Execution Intelligence | `CortexSshManager`, owned sessions, bridge receipts, supervisor and approved dialog remain. | `cortex-ssh-hotfix.test.cjs`, current-main Cortex QA; PR #178's earlier compile failure was superseded. Remote host variants and physical approval remain unverified. |

## Upstream reference evaluation

I treated “Harness²” as DeepSeek Harness and reviewed the upstream repository at [`bb6cdc38265d7e445b9ae6e18ff025cc918a9b87`](https://github.com/deepseek-ai/deepseek-harness/tree/bb6cdc38265d7e445b9ae6e18ff025cc918a9b87), including its README, architecture guide and safety notice. The project is MIT licensed, in developer preview with compatibility-breaking changes expected, and explicitly says it has not had a security audit. Its Cordis design makes the model adapter, tool registry, session log and agent loop replaceable plugins; its safety notice says it can execute model-generated code/commands and access available network, process, credential and file resources, and that sandbox/approval controls do not guarantee isolation.

The transferable engineering ideas are scoped registrations with reversible teardown, declared composition, explicit execution boundaries and lifecycle-focused testing. Aksara already has corresponding owners in `McpServerRegistry`, `NativeRuntimePlanner`, the approval inbox, Forge and the Cortex process supervisor. Replacing those with a plugin runtime would add a second execution/composition system and would weaken the locked Android/Cortex ownership boundary. The upstream's developer-preview status and stated safety limits also make direct runtime adoption inappropriate for this Master scope. No source, dependency, plugin framework or execution engine was copied or added. This is a method comparison only, not a security or compatibility certification of Harness.

## Reproducible verification and limitations

- Baseline Android Source Checks run 49103870724 and Cortex APK QA run 49103870708 passed for `bca0e45319ecf84e9316f2ddabc019210a7b5a0c`.
- The Master branch now opts into the existing full Forge workflow. That workflow builds/compiles the instrumentation APK, runs the isolated x86_64 offline emulator suites including `NativeSessionPersistenceTest`, and archives commit-bound evidence.
- The local Android wrapper could not download Gradle 8.13 from `services.gradle.org` in this environment, so the local Kotlin/Android test attempt did not start. Fresh branch CI is required for all source changes.
- x86_64 emulator evidence does not certify physical ARM64 performance, real sensors, provider quality, real account OAuth, deployed gateway behavior, every SSH host, or user-facing visual acceptance.
- No merge, deployment, publication, production network probe or founder approval is inferred from this audit.
