# Aksara documentation

This is the starting point for engineering documents. The [README](../README.md) describes the product.

Source code, tests and [`contracts/aksara-brain.json`](../contracts/aksara-brain.json) decide what is true. When a document disagrees with them, the document is wrong: correct or remove it.

## Active

Keep these correct when the behaviour they describe changes.

| Document | Use it for |
|---|---|
| [Repository development instructions](../AGENTS.md) | Rules for everyone who changes this repository, people and agents alike |
| [Aksara Forge](../forge/README.md) | Development governance, evidence rules and the change planner |
| [Aksara Global UI Design Contract](GLOBAL_UI_DESIGN_CONTRACT.md) | Locked interface design. Read before any UI change |
| [Permission inventory](PERMISSIONS.md) | Every Android permission: owner, moment of request, behaviour after refusal |
| [Semakan telefon sebenar](PHYSICAL-QA.md) | What the owner checks on a real ARM64 phone, with expected results and signs of failure |
| [Release signing](RELEASE_SIGNING.md) | Signing, owner checklist, update path and package size |
| [Release identity and in-app update](RELEASE_UPDATES.md) | Release name, metadata asset, version order, updater security |
| [CI pipeline](CI-PIPELINE-AUDIT.md) | Workflows, release stages and caches |
| [Build and device testing](android-rebuild/TESTING.md) | Building, automated checks and the phone checklist |
| [Unified Brain and gateway installation identity](UNIFIED_BRAIN_AND_GATEWAY_AUTH.md) | Shared Brain source, generated copies and gateway installation identity |
| [Session storage v2 and E5-first episodic recall](SESSION_STORAGE_AND_EPISODIC_RECALL.md) | Conversation storage format and recall |
| [Aksara Ambient Intelligence](AMBIENT_INTELLIGENCE.md) | Dynamic Island ambient messages |
| [Cortex Unified Engine — capability comparison (PR #257)](CORTEX_UNIFIED_ENGINE.md) | Cortex engine capabilities |
| [Android Speech: continuous capture (root-cause fix)](ANDROID_SPEECH_CONTINUOUS_CAPTURE.md) | Continuous Android speech capture |
| [P0 Foundation Audit](P0-FOUNDATION-AUDIT.md) | Foundation contract used by Forge |
| [P2 Local Intelligence Integration Contract](P2-LOCAL-INTELLIGENCE-INTEGRATION.md) | On-device inference contract used by Forge |
| [P1 Unified Intelligence — Implementation Contract](android-rebuild/P1-UNIFIED-INTELLIGENCE-IMPLEMENTATION.md) | Intelligence contract used by Forge |
| [Aksara Unified Intelligence & System Architecture — Master Audit](android-rebuild/UNIFIED-INTELLIGENCE-SYSTEM-MASTER.md) | Intelligence architecture reference used by Forge |
| [Cortex runtime continuity QA](android-rebuild/cortex-runtime-continuity.md) | Cortex runtime continuity checks used by Forge |
| [Provider-first action contract (post PR #258 repair)](android-rebuild/PROVIDER-FIRST-ACTION-CONTRACT.md) | How a model proposes an action and Android decides |
| [Bundled Sherpa speech recognition](android-rebuild/SHERPA-BUNDLED-SPEECH.md) | Offline speech recognition bundle |
| [Single online Cortex distribution](android-rebuild/cortex-dual-distribution.md) | How the workstation is delivered |
| [Cortex workspace handoff](android-rebuild/cortex-unified-workspace.md) | Workspaces in the Cortex terminal |
| [Philosophy of Love · Romantic edition](PHILOSOPHY_OF_LOVE_SOURCES.md) | Sources of the literary collection |
| [Words of Wisdom: Malaysian Malay revision and source audit](WORDS_OF_WISDOM_MALAY_SOURCES.md) | Sources of the Malay wisdom collection |
| [Aksara Video Editor: Open-Source Evaluation](video-editor/OPEN_SOURCE_EVALUATION.md) | Licences evaluated for video editing |
| [Third-Party Notices and Service Terms](../THIRD_PARTY_NOTICES.md) | Third-party licences and attributions |

## Historical records

Dated evidence and design notes. They explain why something was built or repaired and are not updated. Names, paths, limits and provider lists in them may no longer exist.

### Audits and repairs

- [Camera Vision Ultimate release audit and comparison protocol](../android-native/docs/CAMERA-VISION-ULTIMATE-AUDIT.md)
- [P2.2 Native Runtime Upstream Audit](P2-NATIVE-RUNTIME-UPSTREAM-AUDIT.md)
- [Post-Forge Master Repair — evidence ledger](POST-FORGE-MASTER-REPAIR.md)
- [Aksara Renaissance: global technical debt audit](android-rebuild/AKSARA-RENAISSANCE-TECHNICAL-DEBT-AUDIT.md)
- [Physical failure baseline](android-rebuild/CONNECTOR-EXECUTION-REPAIR.md)
- [Memory Summary regression audit (draft)](android-rebuild/MEMORY-SUMMARY-REGRESSION-AUDIT.md)
- [Native regex and routing audit](android-rebuild/NATIVE-REGEX-ROUTING-AUDIT.md)
- [PR 207 media integration audit (2026-12-15)](android-rebuild/PR207-MEDIA-INTEGRATION-AUDIT.md)
- [PR #217 follow-up: UI closure and transport audit (17 December 2026 MYT)](android-rebuild/PR217-UI-TRANSPORT-AUDIT.md)
- [Semantic admission repair — PR 207](android-rebuild/SEMANTIC-ADMISSION-REPAIR-DEC15.md)
- [Actual acceptance matrix](android-rebuild/cortex-engine-recovery/ACCEPTANCE.md)
- [Cortex engineering recovery — 2026-11-29](android-rebuild/cortex-engine-recovery/REPORT.md)
- [Cortex build and regression evidence](android-rebuild/cortex-engine-recovery/VALIDATION.md)
- [Humanistic asset migration — final source audit](android-rebuild/humanistic-asset-migration-audit.md)
- [Master Root Repair — audit implementation ledger](android-rebuild/master-root-repair.md)
- [PR #321 repair and APK forensic audit](android-rebuild/neural-repair/audit.md)
- [PR 223 targeted audit](android-rebuild/pr223-targeted-audit.md)
- [Deep Regex & Restriction Audit — PR 208](android-rebuild/regex-restriction-audit.md)
- [Aksara Reverse Engineering & Regression Audit](android-rebuild/reverse-engineering-regression-audit.md)
- [Visual parity recovery — verified captures at dbe92de](android-rebuild/visual-comparison/RECOVERY_REPORT.md)

### Cortex and agents

- [Aksara Dedicated Gateway — migration preflight](DEDICATED-GATEWAY-MIGRATION.md)
- [Aksara Agentic Runtime / Universal Gateway](android-rebuild/AKSARA-AGENTIC-RUNTIME.md)
- [Aksara Autonomous Core V5 — Android](android-rebuild/AKSARA-AUTONOMOUS-CORE-V5.md)
- [Aksara Autonomous Master V6](android-rebuild/AKSARA-AUTONOMOUS-MASTER-V6.md)
- [Aksara Autonomous Workspace — V7–V15 implementation candidate](android-rebuild/AKSARA-AUTONOMOUS-WORKSPACE-V15.md)
- [Android / Telegram Device Link](android-rebuild/AKSARA-DEVICE-LINK.md)
- [External skills (V9 extension)](android-rebuild/AKSARA-EXTERNAL-SKILLS.md)
- [Aksara Universal Gateway — Telegram transport](android-rebuild/AKSARA-UNIVERSAL-GATEWAY.md)
- [Aksara Unified Connector Intelligence](android-rebuild/UNIFIED-CONNECTOR-INTELLIGENCE.md)
- [Aksara Ubuntu · Maximum Terminal Capability](android-rebuild/aksara-maximum-terminal-capability.md)
- [Unified /agent expansion — follow-up to V31–V70](android-rebuild/aksara-unified-agent-expansion.md)
- [Cortex V7.5–V15 integration acceptance](android-rebuild/cortex-agentic-v15.md)
- [Cortex V41–V60 Agentic Interface Engine](android-rebuild/cortex-agentic-v60.md)
- [Cortex Foundation stabilization QA](android-rebuild/cortex-foundation-stabilization.md)
- [Aksara Cortex Full Workstation (ARM64)](android-rebuild/cortex-full-workstation.md)
- [Experimental Hermes Antigravity OAuth](android-rebuild/cortex-hermes-antigravity.md)
- [Cortex V31–V40 Liquid Glass Refinement](android-rebuild/cortex-liquid-glass-v40.md)
- [Cortex Native Agent Terminal — checkpoint 1](android-rebuild/cortex-native-agent-terminal.md)
- [Cortex Ready to Run — integration acceptance](android-rebuild/cortex-ready-to-run.md)
- [Cortex Resilience — initial implementation / V16–V30 roadmap](android-rebuild/cortex-resilience-v30.md)
- [Cortex Unified Engineering & Runtime Intelligence](android-rebuild/cortex-unified-runtime-intelligence.md)
- [Main Chat Unified Agentic Intelligence (14 December 2026)](android-rebuild/main-chat-unified-agentic-intelligence.md)
- [Aksara Linux · Cortex Engine — V1–V7 QA](cortex-foundation-qa.md)
- [Workstation Maturity V1–V29 — locked implementation contract](workstation-maturity-v1-v25.md)

### Local models and speech

- [P2 Native Runtime and Knowledge Graph Implementation](P2-NATIVE-AND-KNOWLEDGE-GRAPH-IMPLEMENTATION.md)
- [Android microphone continuity follow-up](android-rebuild/ANDROID-MICROPHONE-CONTINUITY.md)
- [Aksara Core engineering report](android-rebuild/CORE-DREAMING-SPEECH-REPORT.md)
- [Local Generative Intelligence — phase 5](android-rebuild/LOCAL-GENERATIVE-INTELLIGENCE.md)
- [Aksara Microphone / Unified Voice Engine — 10 December 2026](android-rebuild/aksara-microphone-dec10.md)
- [Aksara Unified Voice Reliability — 11 December 2026](android-rebuild/aksara-unified-voice-reliability-dec11.md)
- [PR #321 final repair, 2026-11-12](android-rebuild/neural-final/VALIDATION.md)
- [Neural Native Build (PR #321)](android-rebuild/neural-native-build.md)
- [Neural V2 implementation and verification](android-rebuild/neural-v2/verification.md)

### Intelligence and memory

- [Aksara Continuous Learning V3 (Android)](../android-native/docs/AKSARA-CONTINUOUS-LEARNING-V3.md)
- [Provider capability freedom — PR 245 continuation](../android-native/docs/PROVIDER-CAPABILITY-FREEDOM-245.md)
- [Adaptive AI stability refinement — implementation disposition](android-rebuild/ADAPTIVE-STABILITY-ACCEPTANCE.md)
- [Aksara Intelligence V9 — 100 Core Skills](android-rebuild/AKSARA-INTELLIGENCE-V9.md)
- [Android intelligence gap closure: source-grounded audit](android-rebuild/ANDROID_INTELLIGENCE_PARITY.md)
- [Combined Native, Askesis and Dreaming QA](android-rebuild/COMBINED-NATIVE-ASKESIS-DEVICE-QA.md)
- [Intelligence Deepening](android-rebuild/INTELLIGENCE-DEEPENING.md)
- [Aksara Living Memory — draft engineering batch](android-rebuild/LIVING-MEMORY-ENGINEERING.md)
- [PR #217: Adaptive Performance Refinement — phases 01 and 02](android-rebuild/PR217-ADAPTIVE-PERFORMANCE-REFINEMENT.md)
- [Aksara Adaptive Routing & Intelligence Performance Refinement](android-rebuild/adaptive-routing-performance-dec14.md)
- [Aksara — product identity and knowledge refresh (2026-12-16)](android-rebuild/aksara-identity-and-knowledge-refresh-dec16.md)
- [Aksara ChatGPT Connection Refinement](android-rebuild/chatgpt-connection-refinement.md)
- [Aksara ChatGPT Deep Integration](android-rebuild/chatgpt-deep-integration.md)
- [PR 2 — ChatGPT Native Integration and global chat bubbles](android-rebuild/chatgpt-native-bubble-refinement.md)
- [AKSARA P0–P3: Intelligence, routing, performance, regression](android-rebuild/intelligence-p0-p3.md)
- [Main Chat intelligence engineering checkpoint](android-rebuild/main-chat-intelligence-checkpoint.md)
- [Aksara Post-Build Intelligence & Experience Refinement (PR 1)](android-rebuild/post-build-intelligence-experience-refinement.md)
- [Product knowledge and fallback reconciliation](android-rebuild/product-knowledge-fallback-reconciliation-dec14.md)
- [Unified Experience & Intelligence Refinement](android-rebuild/unified-experience-intelligence-dec11.md)
- [Aksara Unified Memory Intelligence Refinement](android-rebuild/unified-memory-refinement-dec14.md)

### Interface, camera and media

- [Camera Vision & Music Player — visual and discovery refinement](../android-native/docs/CAMERA-MUSIC-EXPERIENCE-REFINEMENT.md)
- [Multimedia Performance Revolution — implementation checkpoint](../android-native/docs/MULTIMEDIA-PERFORMANCE-REVOLUTION.md)
- [Liquid Glass V3 · Optical material replacement](LIQUID_GLASS_V3_VALIDATION.md)
- [Project Fluidity V2 · validation](PROJECT_FLUIDITY_V2_VALIDATION.md)
- [Studio — existing feature refinement](STUDIO_REFINEMENT.md)
- [Home Widgets V2](android-rebuild/AKSARA-HOME-WIDGETS-V2.md)
- [Main Chat — Full Performance, Full Visual Fidelity](android-rebuild/MAIN-CHAT-RENDERING-FULL-PERFORMANCE.md)
- [Aksara UI & Experience Refinement](android-rebuild/UI-EXPERIENCE-REFINEMENT-DEC15.md)
- [Aksara Experience Refinement — 10 Dec 2026](android-rebuild/aksara-experience-refinement-dec10.md)
- [Aksara Global Visual Refinement](android-rebuild/aksara-global-visual-refinement.md)
- [Aksara Human Experience — implementation candidate](android-rebuild/aksara-human-experience.md)
- [AKSARA TODAY V2 — Living Dashboard (Implementation Contract)](android-rebuild/aksara-today-v2-living-dashboard.md)
- [Aksara UI & Experience Refinement · 11 Dec 2026](android-rebuild/aksara-ui-experience-refinement-dec11.md)
- [Hybrid, Composer and Dynamic Island — first implementation checkpoint](android-rebuild/hybrid-composer-dynamic-island.md)
- [Aksara UI/UX Refinement & Consolidation — Batch 01](android-rebuild/ui-ux-refinement-batch-01.md)
- [Native versus web visual comparison](android-rebuild/visual-comparison/REPORT.md)
- [Global Typography Precision Refinement](global-typography-precision-refinement.md)
- [Visual Simplicity V38–V40 — locked scope](visual-simplicity-v38-v39.md)

### Integrated modules

- [Upstream registry: pinned commits, licenses and update steps](integrations/UPSTREAM_REGISTRY.md)
- [Dashboard applications: feature parity](integrations/FEATURE_PARITY.md)

### Performance and earlier milestones

- [AKSARA ECOSYSTEM V2 — Absolute Upgrade (PR336)](../android-native/docs/AKSARA-ECOSYSTEM-V2.md)
- [AKSARA NATIVE CONTINUOUS LEARNING · MASTER LIST (LOCK)](../android-native/docs/AKSARA-MASTER-LIST-LOCK.md)
- [AKSARA Live Execution V7](android-rebuild/AKSARA-LIVE-EXECUTION-V7.md)
- [Aksara master upgrade V1–V20: implementation and acceptance evidence](android-rebuild/AKSARA-MASTER-V20.md)
- [Simplelastic Observatory](android-rebuild/AKSARA-SIMPLELASTIC.md)
- [System Maturity increment · Android native](android-rebuild/AKSARA-SYSTEM-MATURITY.md)
- [Aksara Master Refinement Sprint — final acceptance](android-rebuild/MASTER_REFINEMENT_ACCEPTANCE.md)
- [Aksara Native Core — Reliability Revolution](android-rebuild/NATIVE-CORE-RELIABILITY-REVOLUTION.md)
- [Native System Bridge V6.5](android-rebuild/NATIVE_SYSTEM_BRIDGE_V6_5.md)
- [Phase 6 — Performance Engineering](android-rebuild/PERFORMANCE-ENGINEERING.md)
- [Aksara Ecosystem Master Upgrade V31–V70 — engineering checkpoint](android-rebuild/aksara-ecosystem-v31-v70.md)
- [Aksara refinement & stability — 8 Dec 2026](android-rebuild/aksara-refinement-dec08.md)
- [AKSARA PERFORMANCE V2 · PR #311](android-rebuild/performance-v2.md)
- [Post-171 Physical Refinement](android-rebuild/post-171-physical-refinement.md)
- [Standalone Android boundary](android-rebuild/standalone-android-boundary-dec14.md)

## Adding a document

Extend an active document before creating a new one. List every new document here; `tests/documentation.test.cjs` fails on an unlisted document or a broken link. Work notes belong in the pull request.
