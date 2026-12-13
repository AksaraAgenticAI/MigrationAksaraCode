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

## 35-domain disposition

`Existing` means the audited capability is already owned by a current component and was retained. It does not mean every live integration is certified. `Added` identifies the regression or audit protection introduced by this Master PR. All CI evidence is commit-bound; provider, physical-device, privacy and account claims remain unverified unless explicitly exercised.

| # | Domain | Current owner and audit disposition | Evidence or open boundary |
|---:|---|---|---|
| 1 | Adaptive AI | Existing `ChatViewModel` and provider routing remain the single chat entry path. | Root chat and provider contracts run in Android Source Checks; live provider outcomes are not simulated. |
| 2 | Memory Intelligence | Existing canonical Android memory is reused and protected. Added capture → encrypted persistence → reload → New Chat → local recall instrumentation coverage through the existing Voice transcript path. | `NativeSessionPersistenceTest.naturalVoiceFactPersistsEncryptedAndRecallsAfterNewChatWithoutNetwork`; executed only when the isolated offline instrumentation gate runs. No memory model selection or long-term evolution is included. |
| 3 | Context Intelligence | Existing `ContextPolicy`, `UnifiedContextEngine` and `ChatDerivedContextCoordinator` retain selection, revision filtering and bounded derived recall. | `UnifiedContextEngineTest` and context regression suites. E5/device ranking quality remains unverified. |
| 4 | Knowledge Engine | Existing `engine:knowledge-graph` and canonical notes remain the graph/knowledge owners. | Knowledge graph JVM gate in Source Checks; relations are not promoted to verified factual claims. |
| 5 | Provider Architecture | Existing `ProviderIdentity`, `ChatApi`, `AdaptiveCredentialProviders` and gateway provider router remain authoritative. | Provider/source contract tests; real credentials, quotas and remote model behavior need authorized live runs. |
| 6 | Agentic Intelligence | Existing `AutonomousCore`, runtime orchestrator, queue, approval inbox and receipt validation remain the execution path. Sara Personal Assistant is included as a product integration target over this path; no Sara-specific source entrypoint or behavior contract exists in the audited tree, so Sara behavior is explicitly unverified and no second agent runtime was invented. | Agent approval/receipt and Cortex child-execution suites. Sara acceptance needs an owner-defined workflow/identity contract. |
| 7 | Tools & Connectors | Existing MCP registry, connector catalogue, consent, schema validation and request-bound dispatch remain. | MCP lifecycle/approval contract suites and PR #175 history; live OAuth/connector accounts remain unverified. |
| 8 | Multimodal Intelligence | Existing camera, image, document and media adapters remain on their selected routes. | Existing camera/media/attachment source checks; actual camera sensors and model/provider media behavior require device/runtime evidence. |
| 9 | Gateway & Backend | Existing Native Gateway and backend routes remain the only production inference boundary. | Gateway regression suite; deployed contract and provider credentials are not changed or probed by this PR. |
| 10 | Local Intelligence | Existing local route and llama.cpp runtime remain optional and explicit; there is no automatic cloud fallback from local inference. | Android compile/local route tests; quality/latency requires installed approved models and physical ARM64 execution. |
| 11 | System Architecture | Existing Gradle source sets and Workstation → Cortex → APK boundary remain. | Forge lexical graph reports no import cycles; Cortex/no-Cortex duplicate symbol imports are expected source-set alternatives. |
| 12 | Security & Privacy | Existing vaults, query filters, encrypted stores, dispatch validation and approval boundaries are retained. | Source/security suites; no blanket security certification or external penetration test is claimed. |
| 13 | Global Integration | Existing Android, gateway, voice, MCP and Cortex integration paths are audited at their owner boundaries. | Full source-check workflow plus targeted integration suites; external account/runtime integration remains conditional. |
| 14 | Aksara Forge | Existing development-only Forge remains the evidence, planning and regression harness. Added this Master branch to the full audit opt-in so CI runs reports, compiler analysis and isolated instrumentation. | `FORGE_FULL_AUDIT` branch contract plus `forge/*.test.cjs`; Forge remains absent from APK/runtime. |
| 15 | Unified Capability Engine | Capability admission reuses provider/tool registries and existing request policy; no parallel engine is created. | Capability and routing source tests; unknown runtime support remains unknown rather than enabled. |
| 16 | Prompt Architecture | Existing `NativeIdentity`, route-specific prompt builders and gateway validators retain prompt ownership. | Prompt, privacy, parity and route contract suites; no prompt payload from a live account is collected. |
| 17 | Identity Intelligence | Existing Native identity and provider identity contracts remain separate and stable. | Identity and parity suites; Sara identity alignment remains unverified pending its product contract. |
| 18 | Session Architecture | Existing `SessionStore`, `ChatSessionPersistence` and per-session context boundaries remain. | `NativeSessionPersistenceTest` includes encrypted reopen and the new end-to-end memory regression. Process-kill physical testing remains separate. |
| 19 | Voice Intelligence | Existing `LiveVoiceClient` and Voice transcript handoff reuse Android context/memory ownership. | Voice/session regression suites; live speech/provider conversation was not run here. |
| 20 | Camera Vision Ultimate | Existing `CameraVisionDialog`/camera pipeline and bounded model path remain. | Camera source checks and packaged accelerator verification in Cortex QA; real sensors and physical acceptance remain unverified. |
| 21 | Ambient Intelligence | Existing ambient lifecycle and profile owner remain tied to real foreground/session state. | Ambient lifecycle source regressions; device app-switch/thermal observations remain device evidence. |
| 22 | Media Architecture | Existing media and editor pipelines remain the single selected implementations. | Media streaming/editor source tests; codec and performance parity require device workloads. |
| 23 | Dashboard Intelligence | Existing Today/Dashboard repositories and renderers remain the source of dashboard state. | Today parser/UI source contracts; live location, finance and local feeds are not claimed active by source alone. |
| 24 | Observability | Existing request trace, provider evidence and measured counters remain; no fabricated quality scores added. | Provider/trace/Forge observatory checks; missing live samples remain explicitly unmeasured. |
| 25 | Account Architecture | Existing account-specific vaults and provider scopes remain distinct. | Vault/credential contract tests; account login and revocation require actual account sessions. |
| 26 | Storage Architecture | Existing encrypted AtomicFile stores and derived index lifecycle remain canonical. | Encrypted reopen, opt-out and deletion contracts; crash/power-loss testing on physical storage remains separate. |
| 27 | Attachment Intelligence | Existing attachment receipt, local parsing, sharing disclosure and size bounds remain. | Attachment/source contracts; real file-provider behavior and large-device files need runtime evidence. |
| 28 | Capability Freedom | Existing capability-first policy preserves legitimate safety, privacy, cost and authorization checks. | Owner-locked Constitution and routing tests; this PR adds no broad access or paid fallback. |
| 29 | Distribution Architecture | Existing Basic/Full and Cortex distribution owners remain unchanged. | Current Cortex QA passed on audited `main`; no release publication or signing change is included. |
| 30 | Technical Debt | Forge size/history/duplicate reports were treated as candidates. No large source file or byte-identical asset pair was changed without a proven behavior defect. | Current Forge inventory records 1,294 tracked blobs and 870 source blobs; these are not defect counts. |
| 31 | Documentation Intelligence | Added this 35-domain evidence ledger and recorded unknowns instead of implying completion. | Review this file against the corresponding source/tests and exact-head actions. |
| 32 | Resource Management | Existing `NativeResourceGovernor`, inference scheduler and bounded route budgets remain shared. | Source tests and build gates; physical thermal, RAM, CPU and battery measurements remain unverified. |
| 33 | Supply Chain Integrity | Existing pinned dependencies, SBOM and asset/license checks remain the supply-chain owner. | Exact-head SBOM/source checks; no new third-party dependency or model weight is introduced. |
| 34 | Global Functional Parity | Existing regression inventory covers Android, gateway, visual, local and Cortex contracts. | Source Checks run root suites and compile/unit tests; device/live/provider parity remains limited to executed evidence. |
| 35 | Cortex SSH & Remote Execution Intelligence | Existing SSH manager, owned sessions, bridge receipts, process supervisor and approved dialog remain. | Current-main Cortex QA passed; PR #178's earlier compile failure was superseded. Remote host variants and physical approval remain unverified. |

## Upstream reference evaluation

Harness² was evaluated as an engineering-method reference, not a runtime candidate. The transferable principles are reproducible tasks, bounded execution, explicit evidence, failure preservation and independent verification. Aksara already has corresponding owners in Forge, the offline emulator harness, provider/receipt contracts and the existing Cortex supervisor. No upstream orchestration, test framework, SDK, dependency or execution engine was copied or added. The platform name in the supplied scope does not identify a repository or release; therefore no source-specific compatibility, license or security claim is made.

## Reproducible verification and limitations

- Baseline Android Source Checks run 49103870724 and Cortex APK QA run 49103870708 passed for `bca0e45319ecf84e9316f2ddabc019210a7b5a0c`.
- The Master branch now opts into the existing full Forge workflow. That workflow builds/compiles the instrumentation APK, runs the isolated x86_64 offline emulator suites including `NativeSessionPersistenceTest`, and archives commit-bound evidence.
- The local Android wrapper could not download Gradle 8.13 from `services.gradle.org` in this environment, so the local Kotlin/Android test attempt did not start. Fresh branch CI is required for all source changes.
- x86_64 emulator evidence does not certify physical ARM64 performance, real sensors, provider quality, real account OAuth, deployed gateway behavior, every SSH host, or user-facing visual acceptance.
- No merge, deployment, publication, production network probe or founder approval is inferred from this audit.
