# Main Chat intelligence engineering checkpoint

Baseline: 0b688592202fddc0d607038f1f632cedfc62f900 (development, Cortex PR #4 merged).
Build candidate source: d4f86704f7ab738f3a1a1f04690b2f4c95ab3d6f.
Branch: fix/main-chat-intelligence-checkpoint; draft PR #5 to development.
Scope clarification from owner: preserve Memory ON and existing /agent behavior. Netlify backend work and JVM tests excluded. No merge or production deployment authorized.

## Architecture and audit
Repository tree: 1003 entries at original baseline; no AGENTS.md in that tree. Android source and frozen Web/Brain contracts are present; deployable Netlify functions are not.
Request execution: ChatViewModel.send -> persisted user/pending assistant -> attachment/context selection -> local/native intent or WebBrainBridge -> NativeRequestPolicy / NativeCognitivePlan -> shared NativeInferenceScheduler -> ChatApi / native Netlify chat or stream (nativeProtocol=1) -> NDJSON events -> optional typed native handoff after scheduler release -> evidence attribution -> encrypted archive. Explicit /agent dispatch remains independent. Local knowledge and skill playbooks are deterministic guidance, not model inference. MaturityKnowledgeGraph is lexical/co-mention metadata, not verified knowledge. NativeEvolution/ContinuousLearning are local preference/lesson workflows, not neural training. DeepResearchEngine uses the existing gateway and native research planner, not another independent provider router.
Static observations: repeated NativeEcosystemBridge.answer lookup; native request policy assembled once for trace and again for wire; legacy PRoot probe remains in shared planner; active attachment bytes in RAM only; AI Horde listed in identity/health but absent from ordinary synchronous routing candidates. These are not proven live failures. Do not change protected memory/agent or Cortex runtime based on speculation. No complete live-provider or backend adapter audit possible here.

## Implemented fixes
1. Restore only the most recently active indexed conversation; no full-archive context leakage.
2. Resumed sessions insert new turns before next session boundary, preserving prior message IDs and history.
3. Archive persistence, export/import/delete use same active-session merge; preserve concurrent receipt updates during disk IO.
4. HTTP watchdog and outer collection budget aligned (170s HTTP / 190s outer).
5. Long recent answers cannot consume the entire selected history budget; retain capacity for recent turns.
6. Explicit attachment filename matching.
7. Duplicate provider health rows filtered; health snapshot normalized consistently; contradictory quota/auth/configuration evidence outranks stale Online status.
8. Capability inventory bounded per provider (24) and total (240) rather than global 40; only known IDs accepted.
9. Stale foreground notification commands no longer stop newer active chat leases.
10. Oversized completed replies fail explicitly instead of silent truncation; source URLs deduplicated before evidence counts.
11. Rejected typed handoffs are marked local/unavailable, not successful provider inference; unavailable completion counters corrected for handoff path.
12. Native research budgets accommodate serial work (60s/angle, 45s synthesis, 240s overall); reject a module directive as a research finding.
13. New source regression checks and isolated APK build branch wiring. Existing Cortex source, UI, memory default, and agent activation unchanged. Designated workflow still runs JVM tests and gateway checks on original branches; only this feature branch skips them. No release publishing from feature branch.

## Source verification and scope
Actual CI: https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46249915777 (commit 6507c6f5f97dee7ddae520ba659e18bdef061c85): 55 Node tests passed, 0 failed; Python knowledge/performance and shared Web/Android contract checks passed. These are static/source and existing game JS tests, NOT Android/JVM or live inference evidence.
APK candidate workflow: https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46249982546 (source d4f86704f7ab738f3a1a1f04690b2f4c95ab3d6f). Source contracts passed; Netlify check skipped; APK assembly in progress at time of report. No APK artifact or signature verified yet.
Diff against baseline: no protected runtime/Compose UI files changed. Shared ChatViewModel voice transcript archive boundary fix only; Voice Live runtime/UI unchanged. Research changes are engine-only. Workflow changed for isolated APK assembly, not Cortex execution internals.

## Domain status (not a claim of complete functionality)
P0/P1: targeted source fixes implemented; source tests pass; compilation/device acceptance pending.
P2: context selection improved; existing reasoning/knowledge/learning implementation inspected in part; Memory policy frozen; no live benchmark.
P3: native research/evidence/attachment improvements implemented; gateway provider/web/model execution outside scope; complete multimodal validation pending.
P4: foreground lease and archive continuity improved; /agent and Cortex runtime frozen. Authorized integration/device testing pending.
P5: source regression passed, APK job triggered, static scope comparison performed; independent runtime review and benchmark not completed.
Remaining audit work includes full per-module dependency graph, model-by-model live capability evidence, real tool/citation/artifact execution, device resource profiling, migration and sustained load tests. Do not equate source checks with acceptance.

## Provider compatibility (Android contract only)
Gemini: primary, private and maintenance route.
Groq, Workers AI, NVIDIA, OpenRouter, Z.AI, Typhoon, SEA-LION, CrowLLM: ordinary text candidates subject to gateway eligibility, consent and runtime status.
Gemini, OpenRouter, NVIDIA, Groq, Z.AI: consented image fallback candidates only; actual model support unverified.
AI Horde: identity/health/queue beta, not ordinary synchronous chat candidate.
All ten actual configured/authenticated/operational/model-specific capabilities: BLOCKED for authenticated verification here. No claims of current provider availability or quota.

## Acceptance matrix
All statuses describe end-to-end acceptance, not a source-level assertion. BLOCKED: device, authenticated backend/provider or missing runtime access required. NOT TESTED: no actual acceptance run. No fabricated PASS.

| IDs | Status | Evidence / missing requirement |
|---|---|---|
| C01-C04 | BLOCKED | Live inference and context behavior on device |
| C05-C10 | BLOCKED | Device isolation/restoration/retry/cancel and stream tests; source fixes only |
| P01-P10 | BLOCKED | Authenticated provider/gateway and model response verification |
| M01-M10 | BLOCKED | Existing memory policy retained; device/real inference validation unavailable; M01 should respect owner opt-out behavior rather than change default |
| W01-W10 | BLOCKED | Actual web/search/research evidence and provider execution |
| T01-T10 | BLOCKED | Runtime tool/agent/Cortex and real artifact evidence |
| V01-V10 | BLOCKED | Actual Android attachment, voice, Studio and multimodal provider execution |
| S01-S07 | BLOCKED | Device lifecycle, privacy, migration, resource, compatibility validation |
| S08-S09 | NOT TESTED | Source diff preserves protected modules and UI; runtime/visual comparison not performed |
| S10 | NOT TESTED | APK in progress at report; JVM and Netlify intentionally excluded |

Baseline/upgraded real workloads: not executed. No fabricated latency or intelligence benchmark. See original master task for twelve device workloads. No production secret changes or deployment.

## Modified components
ChatApi, ChatViewModel, SessionMerge, ContextPolicy, ProviderConnectionStatus, ProviderHealthSnapshot, ChatForegroundService, AttachmentContinuity, P3Intelligence, AksaraNativeSystemBridge, AksaraDeepResearch (engine-only), source tests, source-check workflow, isolated branch build wiring and this report.

## Delivery status
Partial engineering checkpoint, not all 60 domains complete. Draft PR remains unmerged. No APK claimed before successful assembly and artifact verification. Existing Android/Netlify contracts preserved; actual gateway compatibility not independently validated.
