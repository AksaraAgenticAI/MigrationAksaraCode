# Aksara documentation

This is the starting point for engineering documents. The [README](../README.md) describes the product.

Source code, tests and [`contracts/aksara-brain.json`](../contracts/aksara-brain.json) decide what is true. When a document disagrees with them, the document is wrong: correct or remove it.

## Active

Keep these correct when the behaviour they describe changes.

| Document | Use it for |
|---|---|
| [Repository development instructions](../AGENTS.md) | Rules for everyone who changes this repository, people and agents alike |
| [Aksara Forge](../forge/README.md) | Development governance, evidence rules and the change planner |
| [Features and how they work](FEATURES.md) | Every feature, how a request is handled, and how Cortex runs |
| [Bisik product identity](BISIK_BRANDING.md) | Origin and attribution, approved branding, how he is animated, mask safety and dashboard pill acceptance |
| [Sara: origin, engine and evidence](SARA_ENGINE.md) | Model author and licence, what Aksara changed and built, PR history, what is verified and what is not |
| [Aksara Anima](AKSARA_ANIMA.md) | Bisik rig, Sara motion and renderer verification |
| [Explore appearance regression](EXPLORE_APPEARANCE_REGRESSION.md) | Root cause, shared palette and all-theme visual evidence |
| [Aksara Global UI Design Contract](GLOBAL_UI_DESIGN_CONTRACT.md) | Locked interface design. Read before any UI change |
| [Aksara Sentinel](AKSARA_SENTINEL.md) | Security audit: threats, repairs with evidence, device authentication and operator steps, providers, storage, supply chain |
| [Aksara Equilibrium](EQUILIBRIUM_HANDOVER.md) | Project 08: what was asked, what was done and what is left |
| [Permission inventory](PERMISSIONS.md) | Every Android permission: owner, moment of request, behaviour after refusal |
| [Semakan telefon sebenar](PHYSICAL-QA.md) | What the owner checks on a real ARM64 phone, with expected results and signs of failure |
| [Release signing](RELEASE_SIGNING.md) | Signing, owner checklist, update path and package size |
| [Release identity and in-app update](RELEASE_UPDATES.md) | Release name, metadata asset, version order, updater security |
| [CI pipeline](CI-PIPELINE-AUDIT.md) | Workflows, release stages and caches |
| [Engineering modernization](ENGINEERING_MODERNIZATION.md) | Stage 0-9 programme ledger, security protocol and status |
| [PR #352 Muse handover](ENGINEERING_HANDOVER_PR352.md) | Baseline evidence, workflow appendix and recovery checkpoint |
| [PR #352 engineering recovery](ENGINEERING_RECOVERY_PR352.md) | Exact CI evidence, Forge routing fix and remaining workflow permissions |
| [Andromeda implementation ledger](android-rebuild/ANDROMEDA-IMPLEMENTATION.md) | Approved stages, baseline provenance, verification and handoff |
| [Build and device testing](android-rebuild/TESTING.md) | Building, automated checks and the phone checklist |
| [Unified Brain and gateway installation identity](UNIFIED_BRAIN_AND_GATEWAY_AUTH.md) | Shared Brain source, generated copies, gateway installation identity and the ILMU trial |
| [Session storage v2 and E5-first episodic recall](SESSION_STORAGE_AND_EPISODIC_RECALL.md) | Conversation storage format and recall |
| [Aksara Ambient Intelligence](AMBIENT_INTELLIGENCE.md) | Dynamic Island ambient messages |
| [Voice Chat: microphone, turns and Bluetooth](VOICE_CHAT.md) | How speech is told from noise, turn order, headset routes, diagnostics and measurements |
| [Android Speech: continuous capture (root-cause fix)](ANDROID_SPEECH_CONTINUOUS_CAPTURE.md) | Continuous Android speech capture |
| [Provider-first action contract (post PR #258 repair)](android-rebuild/PROVIDER-FIRST-ACTION-CONTRACT.md) | How a model proposes an action and Android decides |
| [Bundled Sherpa speech recognition](android-rebuild/SHERPA-BUNDLED-SPEECH.md) | Offline speech recognition bundle |
| [Single online Cortex distribution](android-rebuild/cortex-dual-distribution.md) | How the workstation is delivered |
| [Cortex workspace handoff](android-rebuild/cortex-unified-workspace.md) | Workspaces in the Cortex terminal |
| [Philosophy of Love · Romantic edition](PHILOSOPHY_OF_LOVE_SOURCES.md) | Sources of the literary collection |
| [Words of Wisdom: Malaysian Malay revision and source audit](WORDS_OF_WISDOM_MALAY_SOURCES.md) | Sources of the Malay wisdom collection |
| [Workspace guide](WORKSPACE_GUIDE.md) | Navigation, Bisik, changes by build and cross-app examples |
| [Replica engineering skills](../forge/replica/README.md) | Porting workflow, source pin, Muse.ai trial and parity checks |
| [Third-Party Notices and Service Terms](../THIRD_PARTY_NOTICES.md) | Third-party licences and attributions |
| [Licence inventory](licenses/README.md) | Owner, licence and source of every file in a published release |

## Historical records

Dated evidence and design notes. They explain why something was built or repaired and are not updated. Names, paths, limits and provider lists in them may no longer exist. Most of them are in [archive](archive); a record that Forge or a script still reads stays where it was.

### Audits and repairs

- [P0 Foundation Audit](archive/P0-FOUNDATION-AUDIT.md)
- [P2.2 Native Runtime Upstream Audit](archive/P2-NATIVE-RUNTIME-UPSTREAM-AUDIT.md)
- [Post-Forge Master Repair — evidence ledger](archive/POST-FORGE-MASTER-REPAIR.md)
- [Autonomous execution and long-response continuity audit](android-rebuild/AUTONOMOUS-EXECUTION-CONTINUITY-AUDIT.md)
- [Provider-led document and artifact runtime audit (PR #339)](android-rebuild/PROVIDER_LED_AUTONOMOUS_RUNTIME_AUDIT_2026-12-30.md)
- [ILMU voice migration and regression audit](android-rebuild/ILMU-VOICE-MIGRATION.md)
- [Performance V3 and ILMU voice refinement](android-rebuild/PERFORMANCE-V3-VOICE-REFINEMENT.md)
- [Aksara Renaissance: global technical debt audit](android-rebuild/AKSARA-RENAISSANCE-TECHNICAL-DEBT-AUDIT.md)
- [Cortex, OpenCode and terminal audit: checkpoint for an independent reviewer](android-rebuild/CORTEX-AUDIT-CHECKPOINT.md)
- [Cortex Ascension (06): runtime 1.40.2, compatibility matrix and findings](CORTEX_ASCENSION.md)
- [Physical failure baseline](archive/CONNECTOR-EXECUTION-REPAIR.md)
- [Memory Summary regression audit (draft)](archive/MEMORY-SUMMARY-REGRESSION-AUDIT.md)
- [Native regex and routing audit](archive/NATIVE-REGEX-ROUTING-AUDIT.md)
- [PR 207 media integration audit (2026-12-15)](archive/PR207-MEDIA-INTEGRATION-AUDIT.md)
- [PR #217 follow-up: UI closure and transport audit (17 December 2026 MYT)](archive/PR217-UI-TRANSPORT-AUDIT.md)
- [Semantic admission repair — PR 207](archive/SEMANTIC-ADMISSION-REPAIR-DEC15.md)
- [Actual acceptance matrix](archive/cortex-engine-recovery/ACCEPTANCE.md)
- [Cortex engineering recovery — 2026-11-29](archive/cortex-engine-recovery/REPORT.md)
- [Cortex build and regression evidence](archive/cortex-engine-recovery/VALIDATION.md)
- [Humanistic asset migration — final source audit](archive/humanistic-asset-migration-audit.md)
- [Master Root Repair — audit implementation ledger](android-rebuild/master-root-repair.md)
- [PR #321 repair and APK forensic audit](android-rebuild/neural-repair/audit.md)
- [PR 223 targeted audit](archive/pr223-targeted-audit.md)
- [Aksara product roadmap and full root audit](archive/PRODUCT_ROOT_AUDIT.md)
- [Chat architecture ownership audit](archive/CHAT_ARCHITECTURE_AUDIT.md)
- [Unified Adaptive architecture — PR 174 evidence ledger](archive/UNIFIED_ADAPTIVE_ARCHITECTURE_AUDIT.md)
- [Unified Connector Architecture — initial P0 audit](archive/UNIFIED_CONNECTOR_ARCHITECTURE_AUDIT.md)
- [Aksara Natural Memory Intelligence](archive/NATURAL_MEMORY_INTELLIGENCE_PLAN.md)
- [Aksara Forge — Adaptive Engineering Intelligence](archive/ADAPTIVE-ENGINEERING-INTELLIGENCE.md)
- [Deep Regex & Restriction Audit — PR 208](archive/regex-restriction-audit.md)
- [Aksara Reverse Engineering & Regression Audit](android-rebuild/reverse-engineering-regression-audit.md)
- [Visual parity recovery — verified captures at dbe92de](android-rebuild/visual-comparison/RECOVERY_REPORT.md)

### Cortex and agents

- [Cortex runtime continuity QA](archive/cortex-runtime-continuity.md)
- [Cortex Unified Engine — capability comparison (PR #257)](archive/CORTEX_UNIFIED_ENGINE.md)
- [Aksara Dedicated Gateway — migration preflight](archive/DEDICATED-GATEWAY-MIGRATION.md)
- [Aksara Agentic Runtime / Universal Gateway](archive/AKSARA-AGENTIC-RUNTIME.md)
- [Aksara Autonomous Core V5 — Android](archive/AKSARA-AUTONOMOUS-CORE-V5.md)
- [Aksara Autonomous Master V6](archive/AKSARA-AUTONOMOUS-MASTER-V6.md)
- [Aksara Autonomous Workspace — V7–V15 implementation candidate](archive/AKSARA-AUTONOMOUS-WORKSPACE-V15.md)
- [Android / Telegram Device Link](archive/AKSARA-DEVICE-LINK.md)
- [External skills (V9 extension)](archive/AKSARA-EXTERNAL-SKILLS.md)
- [Aksara Universal Gateway — Telegram transport](archive/AKSARA-UNIVERSAL-GATEWAY.md)
- [Aksara Unified Connector Intelligence](archive/UNIFIED-CONNECTOR-INTELLIGENCE.md)
- [Aksara Ubuntu · Maximum Terminal Capability](archive/aksara-maximum-terminal-capability.md)
- [Unified /agent expansion — follow-up to V31–V70](archive/aksara-unified-agent-expansion.md)
- [Cortex V7.5–V15 integration acceptance](archive/cortex-agentic-v15.md)
- [Cortex V41–V60 Agentic Interface Engine](archive/cortex-agentic-v60.md)
- [Cortex Foundation stabilization QA](archive/cortex-foundation-stabilization.md)
- [Aksara Cortex Full Workstation (ARM64)](archive/cortex-full-workstation.md)
- [Experimental Hermes Antigravity OAuth](archive/cortex-hermes-antigravity.md)
- [Cortex V31–V40 Liquid Glass Refinement](archive/cortex-liquid-glass-v40.md)
- [Cortex Native Agent Terminal — checkpoint 1](archive/cortex-native-agent-terminal.md)
- [Cortex Ready to Run — integration acceptance](archive/cortex-ready-to-run.md)
- [Cortex Resilience — initial implementation / V16–V30 roadmap](archive/cortex-resilience-v30.md)
- [Cortex Unified Engineering & Runtime Intelligence](archive/cortex-unified-runtime-intelligence.md)
- [Main Chat Unified Agentic Intelligence (14 December 2026)](archive/main-chat-unified-agentic-intelligence.md)
- [Aksara Linux · Cortex Engine — V1–V7 QA](archive/cortex-foundation-qa.md)
- [Workstation Maturity V1–V29 — locked implementation contract](archive/workstation-maturity-v1-v25.md)

### Local models and speech

- [P2 Local Intelligence Integration Contract](archive/P2-LOCAL-INTELLIGENCE-INTEGRATION.md)
- [P2 Native Runtime and Knowledge Graph Implementation](archive/P2-NATIVE-AND-KNOWLEDGE-GRAPH-IMPLEMENTATION.md)
- [Android microphone continuity follow-up](archive/ANDROID-MICROPHONE-CONTINUITY.md)
- [Aksara Core engineering report](archive/CORE-DREAMING-SPEECH-REPORT.md)
- [Local Generative Intelligence — phase 5](archive/LOCAL-GENERATIVE-INTELLIGENCE.md)
- [Aksara Microphone / Unified Voice Engine — 10 December 2026](archive/aksara-microphone-dec10.md)
- [Aksara Unified Voice Reliability — 11 December 2026](archive/aksara-unified-voice-reliability-dec11.md)
- [PR #321 final repair, 2026-11-12](archive/neural-final/VALIDATION.md)
- [Neural Native Build (PR #321)](archive/neural-native-build.md)
- [Neural V2 implementation and verification](archive/neural-v2/verification.md)

### Intelligence and memory

- [Aksara Unified Intelligence & System Architecture — Master Audit](archive/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md)
- [P1 Unified Intelligence — Implementation Contract](archive/P1-UNIFIED-INTELLIGENCE-IMPLEMENTATION.md)
- [Aksara Continuous Learning V3 (Android)](archive/AKSARA-CONTINUOUS-LEARNING-V3.md)
- [Provider capability freedom — PR 245 continuation](archive/PROVIDER-CAPABILITY-FREEDOM-245.md)
- [Adaptive AI stability refinement — implementation disposition](archive/ADAPTIVE-STABILITY-ACCEPTANCE.md)
- [Aksara Intelligence V9 — 100 Core Skills](archive/AKSARA-INTELLIGENCE-V9.md)
- [Android intelligence gap closure: source-grounded audit](archive/ANDROID_INTELLIGENCE_PARITY.md)
- [Combined Native, Askesis and Dreaming QA](archive/COMBINED-NATIVE-ASKESIS-DEVICE-QA.md)
- [Intelligence Deepening](archive/INTELLIGENCE-DEEPENING.md)
- [Aksara Living Memory — draft engineering batch](archive/LIVING-MEMORY-ENGINEERING.md)
- [PR #217: Adaptive Performance Refinement — phases 01 and 02](archive/PR217-ADAPTIVE-PERFORMANCE-REFINEMENT.md)
- [Aksara Adaptive Routing & Intelligence Performance Refinement](archive/adaptive-routing-performance-dec14.md)
- [Aksara — product identity and knowledge refresh (2026-12-16)](archive/aksara-identity-and-knowledge-refresh-dec16.md)
- [Aksara ChatGPT Connection Refinement](archive/chatgpt-connection-refinement.md)
- [Aksara ChatGPT Deep Integration](archive/chatgpt-deep-integration.md)
- [PR 2 — ChatGPT Native Integration and global chat bubbles](archive/chatgpt-native-bubble-refinement.md)
- [AKSARA P0–P3: Intelligence, routing, performance, regression](archive/intelligence-p0-p3.md)
- [Main Chat intelligence engineering checkpoint](archive/main-chat-intelligence-checkpoint.md)
- [Aksara Post-Build Intelligence & Experience Refinement (PR 1)](archive/post-build-intelligence-experience-refinement.md)
- [Product knowledge and fallback reconciliation](archive/product-knowledge-fallback-reconciliation-dec14.md)
- [Unified Experience & Intelligence Refinement](archive/unified-experience-intelligence-dec11.md)
- [Aksara Unified Memory Intelligence Refinement](archive/unified-memory-refinement-dec14.md)

### Interface, camera and media

- [Aksara Video Editor: Open-Source Evaluation](archive/OPEN_SOURCE_EVALUATION.md)
- [Multimedia Performance Revolution — implementation checkpoint](archive/MULTIMEDIA-PERFORMANCE-REVOLUTION.md)
- [Liquid Glass V3 · Optical material replacement](archive/LIQUID_GLASS_V3_VALIDATION.md)
- [Project Fluidity V2 · validation](archive/PROJECT_FLUIDITY_V2_VALIDATION.md)
- [Studio — existing feature refinement](archive/STUDIO_REFINEMENT.md)
- [Home Widgets V2](archive/AKSARA-HOME-WIDGETS-V2.md)
- [Main Chat — Full Performance, Full Visual Fidelity](archive/MAIN-CHAT-RENDERING-FULL-PERFORMANCE.md)
- [Aksara UI & Experience Refinement](archive/UI-EXPERIENCE-REFINEMENT-DEC15.md)
- [Aksara Experience Refinement — 10 Dec 2026](archive/aksara-experience-refinement-dec10.md)
- [Aksara Global Visual Refinement](android-rebuild/aksara-global-visual-refinement.md)
- [Aksara Human Experience — implementation candidate](android-rebuild/aksara-human-experience.md)
- [AKSARA TODAY V2 — Living Dashboard (Implementation Contract)](archive/aksara-today-v2-living-dashboard.md)
- [Aksara UI & Experience Refinement · 11 Dec 2026](archive/aksara-ui-experience-refinement-dec11.md)
- [Hybrid, Composer and Dynamic Island — first implementation checkpoint](archive/hybrid-composer-dynamic-island.md)
- [Aksara UI/UX Refinement & Consolidation — Batch 01](archive/ui-ux-refinement-batch-01.md)
- [Native versus web visual comparison](android-rebuild/visual-comparison/REPORT.md)
- [Global Typography Precision Refinement](archive/global-typography-precision-refinement.md)
- [Visual Simplicity V38–V40 — locked scope](archive/visual-simplicity-v38-v39.md)

### Integrated modules

- [Upstream registry: pinned commits, licenses and update steps](integrations/UPSTREAM_REGISTRY.md)
- [Dashboard applications: feature parity](integrations/FEATURE_PARITY.md)

### Performance and earlier milestones

- [AKSARA ECOSYSTEM V2 — Absolute Upgrade (PR336)](archive/AKSARA-ECOSYSTEM-V2.md)
- [AKSARA NATIVE CONTINUOUS LEARNING · MASTER LIST (LOCK)](archive/AKSARA-MASTER-LIST-LOCK.md)
- [AKSARA Live Execution V7](archive/AKSARA-LIVE-EXECUTION-V7.md)
- [Aksara master upgrade V1–V20: implementation and acceptance evidence](archive/AKSARA-MASTER-V20.md)
- [Simplelastic Observatory](archive/AKSARA-SIMPLELASTIC.md)
- [System Maturity increment · Android native](archive/AKSARA-SYSTEM-MATURITY.md)
- [Aksara Master Refinement Sprint — final acceptance](archive/MASTER_REFINEMENT_ACCEPTANCE.md)
- [Aksara Native Core — Reliability Revolution](archive/NATIVE-CORE-RELIABILITY-REVOLUTION.md)
- [Native System Bridge V6.5](archive/NATIVE_SYSTEM_BRIDGE_V6_5.md)
- [Phase 6 — Performance Engineering](archive/PERFORMANCE-ENGINEERING.md)
- [Aksara Ecosystem Master Upgrade V31–V70 — engineering checkpoint](archive/aksara-ecosystem-v31-v70.md)
- [Aksara refinement & stability — 8 Dec 2026](archive/aksara-refinement-dec08.md)
- [AKSARA PERFORMANCE V2 · PR #311](archive/performance-v2.md)
- [Post-171 Physical Refinement](archive/post-171-physical-refinement.md)
- [Standalone Android boundary](archive/standalone-android-boundary-dec14.md)

## Adding a document

Extend an active document before creating a new one. List every new document here; `tests/documentation.test.cjs` fails on an unlisted document or a broken link. Work notes belong in the pull request.

- [Codex handover of PR #362](CODEX_TAKEOVER_PR362.md) — approval scope, Usage, chat cleanup and ARM64 runs of 2 January 2027.
- [Codex PR #352 independent review](CODEX_PR352_REVIEW.md) — commit ledger, workflow risks, test integrity and remaining verification.
