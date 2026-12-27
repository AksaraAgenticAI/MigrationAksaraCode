# Aksara Renaissance: global technical debt audit

Baseline: `main` at `be032dd46149b6f9db11ed2eb6b95b1026da86a5` (merge of PR #272), audited 2026-12-22.
Mode: read-only. Nothing listed here was changed by the audit; every action is a proposal for a later, separately approved PR.

> **Since then (2026-12-24).** The first five findings are closed: releases are signed with one certificate and update in place, the minified release builds in every pull request, pull requests compile the application with Cortex, the Kali/PRoot runtime is gone, `ChatViewModel.send` is split into small parts, and Camera Vision is removed. The rest of this report is a record of 22 December and is not updated. On 27 December the ChatGPT Codex route and the Alibaba entry named below were removed as well, and ILMU AI (Malaysia) became the main provider.

## How to read this report

**Evidence class.** *Observed*: seen directly in source, an artifact or a log. *Reproduced*: executed in this audit. *Source-confirmed*: every reference was traced. *Inferred*: strongly suggested, not proven. *Needs investigation* and *Needs device* mean what they say.

**Priority.** P0 critical correctness, privacy or data loss. P1 significant reliability or maintainability. P2 meaningful cleanup. P3 minor.

**Effort / risk.** S up to a day, M a few days, L more than a week. Risk is the chance of a regression if the action is taken.

**Ownership.** Findings concern Aksara's own source unless marked. Not counted as debt: upstream or vendored code (llama.cpp, LibRaw, Termux terminal, `cortex-gh-safeexec`, Hermes and OpenCode payloads), generated files (`gateway/.../aksara-brain.generated.json`, `assets/aksara-brain.json`, the retrieval `ranked` lists, humanistic artwork output) and packaged payloads (models, workstation).

## 1. The five things that matter most

1. **Every public build is a debug build under a new app identity (DIST-01, P0).** The released APK is debuggable, signed with a throwaway debug certificate and named `my.aksara.nativeapp.preview.p…c<sha>`. Each build installs beside the last one, so memory, history, BYOK keys and approvals never carry over. This is also why the Adaptive approval appeared again after each update. It needs the owner to configure signing secrets; no code change can fix it alone.
2. **The release path does not build (BUILD-01, P1).** The only minified variant fails in R8 on missing `java.beans` classes. Nobody noticed because no workflow runs it.
3. **Pull requests do not compile the app that ships (CI-01, P1).** PR checks build the variant without Cortex. 9,139 lines of Cortex source are first compiled after merge.
4. **The retired Kali/PRoot runtime is still the default Gradle variant (LEG-01, P1)** and is compiled into Cortex builds behind about 60 `CORTEX_PREVIEW` branches.
5. **Two functions hold most of the change risk (ARCH-01, P1).** `ChatViewModel.send` is 1,232 lines with 812 branch points. `CameraVisionDialog` is 1,671 lines with 693.

The figure of about 702 MB in the request is real, but it is not the published app: it is the local debug build of the default variant (702,204,292 bytes, measured in this audit), which contains native libraries for several processor types and no Cortex. The published Cortex APK is **588.9 MB**, and the largest of its kind among the last 100 releases was 626 MB (11 December). One full APK with the workstation inside, 2.08 GB, was published on 7 December. The workstation (1.805 GB) is a separate download.

## 2. Baseline

| Item | Value |
| --- | --- |
| Tracked files | 1,519 (17.7 MB) |
| Kotlin | 730 files, 98,061 lines: main 392 / 64,207; Cortex 40 / 9,139; JVM tests 200 / 16,466; instrumented tests 24 / 2,360; Cortex tests 18 / 1,646; the rest are engine modules, build files and tools |
| JavaScript / Python / shell | 140 files, 20,264 lines / 88, 10,754 / 37, 2,796 |
| Markdown | 198 files, 9,367 lines |
| Modules | `app`, `engine/{runtime,voice,speech-local,local-inference,knowledge-graph}`, `macrobenchmark`; `gateway` (Netlify functions) |
| Variants | Cortex (`AKSARA_CORTEX_PREVIEW`), Kali preview, default without Cortex; build types debug, release, benchmark |
| Toolchain | AGP 8.9.2, Kotlin 2.1.21, Gradle 8.13, minSdk 31, targetSdk 35 (28-compatible preview for the native loader), NDK 29 |
| Workflows | 15 files, 2,560 lines |
| Shared Brain | revision 19, 40 sections, core 3,102 characters, persona 3,552 |
| Providers | 13 in Free Fallback: 7 through the gateway, 6 direct; 7 BYOK; ChatGPT Codex account |
| Version | `versionCode 5`, `Aksara-Beta-Cortex-Engine`; released `versionCode` never increases |

Largest maintained files: `CortexPreviewScreen.kt` 2,442 lines, `ChatViewModel.kt` 2,152, `CameraVisionDialog.kt` 2,030, `AksaraScreen.kt` 1,666, `aksara-native-chat.js` 1,415, `AutonomousCore.kt` 1,000, `McpChatTools.kt` 943, `PersonalMediaWire.kt` 923. `feature/chat` alone holds 199 files and 35,379 lines.

### Baseline checks (reproduced)

| Check | Result |
| --- | --- |
| App JVM tests | 1,275 run, 0 failed, 2 skipped (live provider tests, opt-in) |
| Engine JVM tests | 60 run, 0 failed |
| Gateway tests | 249 / 249 |
| Root Node tests | 533 run, 523 passed, 4 failed, 6 skipped; see 2.1 |
| Forge tests, `forge validate` | 54 / 54, valid |
| Brain, voice, knowledge sync; Global UI audit; performance contracts | pass; 434 Kotlin files, 0 UI violations |
| Workflows on `main` | Android Source Checks and Cortex APK QA #760 passed |

### 2.1 Historic failures re-evaluated

| Failure | Classification | Evidence |
| --- | --- | --- |
| 4 `cortex-workstation` Node tests | **Missing dependency**, not a defect | They call `ssh-keygen`; the process never starts (`status null`). With OpenSSH installed: 19 / 19 |
| 4 skipped package-lifecycle tests | **Missing dependency** | They need `zstd`. With it installed: 17 / 17, no skips |
| 6 `PortalLayoutTest` failures | See section 11 | Instrumented tests; no workflow executes them on a normal PR |
| Offline Retry and Stop journeys | **Never verified**, removed as a test before merge | Commit `8ddc5c8` kept only the journey that had passed. Behaviour is covered by JVM tests only; needs device |
| Main runs #750, #752 | **Build environment** | Job *Build Full Workstation* ends with exit code 100; later runs of the same recipe pass. The cause inside the package step was *not investigated* |

## 3. Findings

### Distribution, build and CI

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| DIST-01 | P0 | Observed in the APK and `aksara-cortex-preview.yml`, `cortex-signing.md` | Public APK is debuggable, `CN=Android Debug`, package suffix from the commit SHA. `CORTEX_*` signing secrets are absent, so CI uses the preview path. No upgrade path: user data stays in the old install; a debuggable app also lets anyone with USB debugging read app-private files | Owner configures the four signing secrets and the version variable; then ship `my.aksara.nativeapp.cortex`. Provide export/import guidance for existing installs | M / M | Install build N, then N+1 over it; data and approvals remain | Upgrades work; approvals and memory persist |
| BUILD-01 | P1 | Reproduced: `:app:minifyBenchmarkWithR8` fails | Rhino (`engine/runtime`) references `java.beans.*`, absent on Android; `proguard-rules.pro` has no rule. No workflow builds a minified variant | Add `-dontwarn java.beans.**` (built successfully with it in this audit; `:app:packageBenchmark` completes) and one CI job for the variant | S / L | The task succeeds and the app starts | A release build becomes possible |
| CI-01 | P1 | Observed in `android-source-check.yml` | `android-compile` builds the default variant; `src/cortex` and `src/cortexTest` compile only in the Cortex workflow on `main` | Compile and unit-test the Cortex variant on PRs, using the existing prepare script | M / L | A deliberate Cortex type error fails a PR | Breakage found before merge |
| CI-02 | P2 | Observed | Six `dedicated-gateway-*.yml` files (512 lines) and several branch conditions serve finished migration branches; `aksara-cortex-preview.yml` lists retired feature branches | Remove finished migration workflows; replace branch lists with `main` and dispatch | S / L | `actionlint`; one dispatch run | About 500 fewer workflow lines |
| CI-03 | P2 | Observed | Instrumented tests (24 files) run in no normal PR job; the emulator step is skipped by owner decision | Run a small fixed set on a KVM runner, nightly or on demand | M / L | Job result | Stale UI tests surface |
| CI-04 | P3 | Observed | Tests that need `ssh-keygen` fail, and those that need `zstd` skip, without naming the missing tool clearly | Skip with the tool's name locally; fail in CI if it is missing | S / L | Run without the tools | Clear failures |
| BUILD-02 | P2 | Source-confirmed, `app/build.gradle.kts` | Default variant is `Aksara-Beta-Kali-Linux`; a developer following the README builds an app nobody ships | Make Cortex the default, or fail with an instruction | S / M | README command | Local build equals shipped build |
| BUILD-03 | P3 | Observed | `tasks.whenTaskAdded` hook for `cargoBuild`, and Gradle asset tasks that download from Hugging Face without a mirror | Use `configureEach`; add a mirror or a repository cache | S / L | Configuration cache report | Reproducible builds |

### Architecture and maintainability

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| ARCH-01 | P1 | Measured | `ChatViewModel.send` handles admission, tutorial answers, memory management, ChatGPT, BYOK, Adaptive, on-device and tools in one function; 129 state updates in the class; 33 commits in 30 days | Extract one route at a time behind the existing coordinators; no new framework | L / H | Existing 1,275 tests plus route fixtures | Smaller review surface |
| ARCH-02 | P1 | Measured | `CameraVisionDialog` (1,671 lines) mixes capture, controls, processing and results in one composable | Split by screen state | L / M | Camera tests; device | Recomposition and review cost fall |
| ARCH-03 | P2 | Measured | `AksaraScreen` 716, `AksaraAppContent` 651, `CortexPreviewScreen` 475, `McpChatTools.run` 434 lines | Split when next changed | M / M | Existing tests | As above |
| ARCH-04 | P2 | Source-confirmed, `NativeRequestPolicy.prepare` | Constants left from removed keyword inference still travel to the gateway: `domain="general"`, `format="default"`, `depth="normal"`, `skills=[]`, `safeContextFallback=false`, `hypothesis=false`, `verify=false`, `url=false` | Remove from client first, then from the gateway after one release | M / M | Gateway contract tests | Shorter policy, fewer false branches |
| ARCH-05 | P2 | Observed | `feature/chat` holds camera, autonomy, memory, providers and settings | Move by package when a file is changed | M / L | Compile | Easier navigation |
| LEG-01 | P1 | Source-confirmed, `core/linux/AksaraLinux*`, `assets/linux`, Kali scripts and workflow | Cortex replaced this runtime. About 2,863 lines, some shared, remain compiled in both variants. `LinuxPayloadDownload` and `LinuxAdvancedStorage` are still used by Cortex and `AksaraMediaEngine` by media tools | Owner decides whether the manual Kali build is still wanted; if not, move the shared classes, then delete the rest | L / M | Cortex QA; media tools on a device | One runtime, about 60 fewer branches |

### Gateway, providers and intelligence

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| GW-01 | P2 | Source-confirmed | `aksara-native-external-skills.js` (20 KB) is required by nothing; it is listed only in the import manifest | Delete with its manifest row | S / L | Gateway tests; bundle listing | Smaller gateway |
| GW-02 | P2 | Source-confirmed | `antara-intelligence.js` (26 KB) is loaded only for grounding; its planner, reviewer and media exports have no caller | Keep the grounding helpers; delete the rest | S / M | Grounding tests | About 20 KB less legacy code |
| GW-03 | P2 | Measured | `aksara-native-chat.js` is 143 KB and the most-changed file (33 commits in 30 days) | Extract validation and streaming modules | M / M | 249 tests | Smaller review surface |
| PROV-01 | P2 | Source-confirmed | Provider display names have three owners: `ProviderIdentity`, the `ProviderHealthSnapshot` parser and `PublicProviderCatalog`. Spellings differ (`Cloud Flare` / `CloudFlare`, `SEA Lion` / `SeaLion`) | `ProviderIdentity` owns names; others use ids | S / L | Name contract test | One spelling |
| PROV-02 | P2 | Source-confirmed | Server-sent-event parsing: `SseEvents` is shared by BYOK and public routes, but `ChatGptPlanProtocol`, `PersonalMediaWire` and `McpSseParser` have their own | Migrate the first two; MCP needs event ids and may stay | M / M | Existing stream fixtures | One place for stream fixes |
| INT-01 | P2 | Measured | 408 Kotlin lines use `Regex`. Most validate ids, parse formats or detect secrets, which is legitimate. Wording still decides behaviour in `AksaraMemoryProfile` (55), parts of `AutonomousWorkspace`/`AutonomousCore` and `TutorialIntelligence`. `P3Intelligence` was removed on 2026-12-25: nothing read its result | Treat each as a hint behind the structured intent route, one at a time | M / M | Paraphrase fixtures | Natural requests stop depending on phrasing |
| BRAIN-01 | P1 | Reproduced | The Shared Brain has no knowledge of Liquid Touch or Reverse Gravity, none of either in the always-on core, and a compound question loses a subject | **Fixed in this PR (Stage B)** | – | Retrieval fixture | Correct product answers |
| BRAIN-02 | P2 | Source-confirmed | The Brain and the README describe a Tutorial Library opened from the Dashboard, but `TutorialScreen` has no caller | Knowledge **corrected in this PR**; decide whether to restore or remove the screen (DEAD-02) | S / L | Feature contract | No false directions |

Provider latency is accepted by the owner and is not listed as debt.

### Memory

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| MEM-01 | P2 | Source-confirmed, `AksaraMemoryProfile` (795 lines) | Fast lexical templates and semantic extraction both propose facts; ordering rules are spread over three files | Document one precedence, then retire templates that the semantic path covers | M / M | Memory regression suite | One explanation for each stored fact |
| MEM-02 | P2 | Source-confirmed | Hybrid Memory is only the previously selected `qwen35-08b` helper. New users cannot enable it, yet the interface showed a row for it | **Removed**, 2026-12-22: the interface, the catalogue entry and the helper calls. `io.renaissance` installs as a new app, so no installation can hold the old file | S / M | Unit tests, APK check | Honest interface |
| MEM-03 | P3 | Observed | At least 29 separate preference files | Inventory with owner and retention | S / L | Erase test covers each | Complete deletion is easier to prove |

Positive: one encrypted archive is canonical; vector and graph indexes are derived and rebuildable; E5 loads only when used.

### Runtime resources

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| RES-01 | P3 | Source-confirmed, `ProviderTelemetryContent` | One-second ticker while the page is open, even without a quota timestamp | Start it only when a countdown is shown | S / L | Frame trace | Fewer recompositions |
| RES-02 | P3 | Source-confirmed, `LocalModelOperationOwner` | Polls the network every 750 ms during a model download | Use the existing `DeviceNetwork` callback flow | S / L | Airplane-mode test | Fewer wake-ups |
| RES-03 | P2 | Needs device | Peak memory with video wallpaper, Liquid Glass and on-device inference together is unmeasured | Measure on the owner's phone with `measure-performance.sh` | S / L | Trace | Evidence instead of guesses |

No leak was found by source review. Sensors, network callbacks and receivers each have a matching release. Wake locks belong to two foreground services and are bounded. Liquid Touch frees its GPU surface about 12 seconds after the water settles and on stop. Gravity has no frame loop at rest.

### Interface, tests and documentation

| ID | P | Evidence | Finding, root cause and impact | Action | Effort / risk | Verify | Benefit |
| --- | --- | --- | --- | --- | --- | --- | --- |
| UI-01 | P2 | Measured by scan | At least 39 messages in 21 files are Malay only, mostly errors (`ChatViewModel` 11), although the default language is English | Move to `uiLabel(en, ms)` | S / L | Language scan in the UI audit | Consistent language |
| UI-02 | P3 | Observed | A raw `Dialog` in `CameraVisionDialog.kt:1104`, outside the shared modal engine | Confirm the reason or migrate | S / M | UI audit; device | One modal engine |
| UI-03 | P3 | Observed | Conversations cannot be pinned, renamed or selected in bulk, although they are described as existing | Decide whether to build them; the Brain now says they do not exist | – | – | No false expectation |
| TEST-01 | P2 | Measured | 3,486 of 5,240 JavaScript assertions match source text. They fail on harmless refactors and pass on broken behaviour | Replace when touched; prefer JVM behaviour tests | M / L | Mutation spot checks | Fewer false failures |
| TEST-02 | P2 | Source-confirmed | Some tests keep unused code alive (section 4.2) | Delete test and code together | S / L | Compile | Tests describe the product |
| DOC-01 | P2 | Measured | 131 of 160 documents under `docs/` are linked from nowhere; `CURRENT_CHECKPOINT.md` describes 8 November and another repository; `ARCHITECTURE.md`, `FEATURE_INVENTORY.md` and `TESTING.md` describe the first prototype | Keep the five living documents; move the rest to `docs/archive/` with a dated index | S / L | Link check | Readers find current facts |
| DOC-02 | P3 | Measured | 31 references in 12 documents name files that no longer exist | Fix or archive | S / L | Path check | – |

## 4. Dead code

Method: a Kotlin identifier scan over every source set, cross-checked with R8 reachability (`-printusage`) on the default variant. Every name listed in 4.1 and 4.2 was then searched again individually in production source. File names alone mislead: `AksaraObservatory.kt` looked unused until its composables were traced, and it is live. `CodeEngineWebRuntime.kt` was called too, but only from an overlay branch that nothing opened; it was removed on 2026-12-25. R8 alone is not sufficient either: it reports `McpPluginsDialog` as unused, but the Cortex variant calls it.

### 4.1 Confirmed unused (no caller in any variant)

| ID | Item | Lines | Note |
| --- | --- | --- | --- |
| DEAD-01 | `AksaraIntelligencePanel.kt`, `AksaraLearningLaboratory.kt`, `NativeEvolution.kt`, `MaturityContracts.kt` | 347 | One unreachable panel and its helpers |
| DEAD-02 | `TutorialScreen.kt`, `TutorialTools.kt`, `TutorialPresentationCopy.kt`, `TutorialIcons.kt` | 514 | The registry and `TutorialIntelligence` are live; the screen is not |
| DEAD-03 | `AksaraSplash.kt` | 22 | Replaced by the system splash |
| DEAD-04 | `CortexGitHubConnectPanel.kt` | 104 | Source scan only; the file is outside the R8 variant |
| DEAD-05 | Single declarations: `MainActivity.toggleVault`/`vaultActive`, `AksaraBackground`, `aksaraWorkspaceEntrance`, `DialogGradient`, `LocalBackdropPaints`, `mcpSelector`, `savePersonalGoal`, `deletePersonalGoal`, `observedRoutingHints`, `checkScore`, `sessionIndex`, `MenuRow`, `matchesFactTopic`, `hasRecoverableProgress`, `sizeLabel`, `TodayMiniMap` and others | small | 46 of 67 scanned candidates also appear in R8's removed list; the rest are Cortex-only, inlined constants or need a second look |

`androidx.webkit` has no use in source (section 6).

### 4.2 Unused outside tests

`CortexOrbit`, `CortexTriNode`, `CortexAction`, `CortexAgentOrbit`, `AmbientBubbles`, `LiveExecutionFeedback`, `ReactiveAdaptiveIcon`, `AksaraBrandAvatar`, `InMemoryKnowledgeGraphStore`, the `LocalSpeechEngine` interface family, `hybridDetail`, `hybridProvider`, `runMaintenance`, `completedText`, `LIVE_TOKEN`, `lightEnhance`, `VoicePersonalities`, `WelcomeText`. Class: *confirmed unused in production*; delete with the assertions that name them.

### 4.3 Potentially unused

| Item | Class | What decides it |
| --- | --- | --- |
| 37 of 95 hand-placed drawables, 587 KB (`aksara_chat_wallpaper`, `aksara_duality_v2`, `aksara_glass_sigil`, `mcp_*_mark`, `ic_camera_ultimate_*` …) | Probably unused | Resource shrinker on the shipped variant |
| 296 humanistic resources in `humanistic-android-resources.zip` | Conditional runtime dependency | Reached by name through `HumanisticArtwork`; needs a key usage check |
| Legacy `qwen35-08b` entry | Removed 2026-12-22 | None: it was never downloadable in `io.renaissance` |
| `RetiredCompanionCleanup`, `RetiredMediaCleanup` | Removed 2026-12-25 | They cleaned data that only versions before `io.renaissance` wrote. `RetiredCameraCleanup` keeps the one part that still applies |
| Nine Python/shell utilities without a caller, for example `build-aksara-linux.sh` (235), `live-backend-smoke.mjs`, `check_e5_*.py` | Insufficient evidence | May be manual owner tools |

## 5. Duplicate implementations

| Responsibility | Copies | Consequence | Canonical owner | Effort / risk |
| --- | --- | --- | --- | --- |
| Provider names (PROV-01) | 3, plus the Brain | Different spellings on screen and in answers | `ProviderIdentity` | S / L |
| Event-stream parsing (PROV-02) | 4 | A fix reaches one route | `SseEvents` | M / M |
| Provider id lists | `ProviderConnectionStatus`, `AdaptiveCredentialProviders`, `ProviderTelemetry`, `ChatApi`, gateway mesh | A new provider needs five edits | `ProviderConnectionStatus.expected` on Android, mesh on the gateway, with a contract test between them | S / L |
| Super-resolution | Real-ESRGAN x4plus (NCNN, 31 MB), General x4v3 (4.6 MB), the small `super-resolution-10.onnx` (0.2 MB) | Three engines for one task, each with a caller | Owner decision after a quality comparison | M / M |
| Translation | ML Kit and `translate-kit` with bundled Malay models | **Not duplication**: ML Kit has no offline Malay quality equivalent here; it serves the other languages | – | – |
| Lexical ranking in JavaScript and Kotlin | 2 | **Intended**: gateway and device must agree without a network call; a shared fixture enforces it | Contract | – |

## 6. Dependencies

| ID | Dependency | Finding | Evidence | Action |
| --- | --- | --- | --- | --- |
| DEP-01 | `androidx.webkit:1.12.1` | No import in any source set | Source-confirmed | Remove |
| DEP-02 | `compose ui-tooling-preview` | No `@Preview` in the app | Source-confirmed | Remove; keep `ui-tooling` out of release |
| DEP-03 | `camera.media3:media3-effect 1.0.0-alpha04` | Alpha library in a shipped feature | Observed | Track the stable release |
| DEP-04 | `zxing`, `ar:core`, `mlkit text-recognition`, `play-services-auth` | One consumer each, all live | Source-confirmed | Keep |
| DEP-05 | `rust-android` plugin 0.9.6, `terminal-view 0.118.0` | Old, stable, single purpose | Observed | Keep; no speculative upgrade |
| DEP-06 | Comment "one ExoPlayer engine for music/video" | ExoPlayer has no direct use; the player was retired | Source-confirmed | Correct the comment |

No upgrade is recommended for its own sake.

## 7. APK size

Measured on the published asset (588,917,961 bytes; 784.4 MB uncompressed).

| Content | Compressed MB | Uncompressed MB |
| --- | --- | --- |
| E5-Small retrieval model | 222.0 | 252.1 |
| Camera models (Depth Anything V2 is 92.1) | 101.5 | 108.7 |
| DEX, 24 files, not minified | 70.3 | 70.3 |
| Native libraries, arm64 | 61.9 | 146.8 |
| Speech | 36.6 | 50.0 |
| Malay translation | 31.6 | 44.2 |
| Real-ESRGAN x4plus | 31.1 | 31.1 |
| Other assets (GitHub CLI 11.1, developer packages 5.9, pnpm 4.9) | 22.9 | 63.8 |
| Resources, fonts, table | about 7 | – |

Scenarios are cumulative and do not count a byte twice.

| Scenario | Change | Saving | Resulting APK | Risk |
| --- | --- | --- | --- | --- |
| A, low risk | Remove unused drawables, one duplicate font and `androidx.webkit` | under 1 MB (measured files) | about 588 MB | Low |
| B, moderate | A plus R8 and resource shrinking on the shipped variant | about 58 MB (measured: DEX 70.3 to 11.9 MB on the default variant, stored uncompressed in both; Cortex code adds a little back) | about 530 MB | Reflection and JNI need device tests |
| C, larger, owner review | B plus on-demand delivery of the depth model, x4plus, Malay translation and GitHub CLI (92 + 31 + 32 + 11 MB) | up to 166 MB more | about 364 MB | Features need a first download; offline promise changes |

E5 is the largest item, but moving it out would make memory retrieval depend on a download; it is deliberately not in C. A quantised E5 model could save more, but its retrieval quality is unknown and must be measured first. The LibRaw source archive (1.5 MB) appears to serve a licence obligation; do not remove it without review. The CI size guard is 1 GB and has never been near its limit; 650 MB would detect a real increase.

## 8. Documentation and interface summary

| Area | Inconsistency | Status |
| --- | --- | --- |
| README | "Aksara asks once, in Main Chat" about provider approval | Corrected in this PR |
| README, Brain | Tutorials on the Dashboard | Corrected in this PR |
| Brain core and sections | `On-Device LLM`, `ChatGPT (Codex)`, `Alibaba (Cloud)` against the names on screen | Corrected in this PR |
| Brain persona | AI Horde "is not a chat route", ApisFreeLLM "without personal context", untrue since the thirteen-provider pool | Corrected in this PR |
| `docs/android-rebuild/*` | Historic reports presented beside current contracts | DOC-01 |

## 9. Cortex and workstation

The native loader, bootstrap and workstation recipe are pinned and verified by digest, and dual distribution is tested. Debt here is in the application layer: `CortexPreviewScreen.kt` size (ARCH-03), late compilation (CI-01), the older runtime beside it (LEG-01) and `CortexGitHubConnectPanel` (DEAD-04). `actions/*` steps on the Node 20 runtime print deprecation warnings (P3). No change to workstation inputs is proposed, because each one forces a full rebuild.

## 10. Roadmap

| PR | Scope | Findings | Depends on | Benefit and risk |
| --- | --- | --- | --- | --- |
| 1 | Signed, upgradeable release | DIST-01, BUILD-01 | Owner secrets | Highest user benefit; changes the package name once |
| 2 | Compile the shipped variant on PRs | CI-01, CI-04, BUILD-02 | – | Stops post-merge breakage; low risk |
| 3 | Delete confirmed dead code with its tests | DEAD-01 to 05, GW-01, GW-02, DEP-01, DEP-02 | 2 | About 1,000 Kotlin lines and 40 KB of gateway code; low risk |
| 4 | Workflow and document cleanup | CI-02, DOC-01, DOC-02 | – | Low risk |
| 5 | One provider identity, one stream parser | PROV-01, PROV-02, ARCH-04 | 2 | Medium risk; fixtures exist |
| 6 | Minified release | Scenario B | 1, 2 | Smaller, faster APK; needs device tests |
| 7 | Retire Kali/PRoot | LEG-01 | Owner decision, 2 | Medium risk |
| 8 | Split `send`, then the camera screen | ARCH-01, ARCH-02 | 2, 3 | Highest long-term benefit; do it route by route |
| 9 | On-demand models | Scenario C | Owner decision, 1 | Changes the offline promise |

## 11. Instrumented tests

Run on 22 December 2026 on an Android 13 x86_64 emulator without hardware acceleration. The app was the default-variant debug build of this branch, repackaged without its large model files and other ABIs so that it would install. It is not the published Cortex APK, and nothing here is physical-device evidence.

| Test | Result |
| --- | --- |
| `AdaptivePoolUiTest` | 6 of 6 pass |
| `WorkspaceTouchRegressionTest`, the Askesis case only | Pass; screenshots show three rows in Light and Dark |
| `PortalLayoutTest` | 1 of 7 passes |
| `AdaptiveJourneyTest` and the other instrumented classes | Not run |

A start with cleared data was also checked by hand: Main Chat opens with no provider question, and no approval is stored. Android's own permission prompts still appear.

The six `PortalLayoutTest` failures are **obsolete expectations**. This PR changes neither the test nor the Hub, attachment or overlay sources, but the test was not run on the baseline.

| Case | Cause |
| --- | --- |
| `literatureOpensDirectoryAndOriginalLibrary`, `literaryLibraryCanBeClosed`, `gutenbergHasDiscoverAndDownloadedWithoutNetwork`, `fourHubDestinationsRemainReachableOnShortScreen` | They call `performScrollTo()`, but the Hub has no scroll container. They stop there, so the later steps, including reaching all four rows on a short screen, remain unverified |
| `attachmentChoicesFitWithoutScrollingOnStandardScreen` | Expects `Foto` and `Dokumen`; the default language is English, where the menu shows `Photos` and `Documents` |
| `chatMessagesUseTextIdentityWithoutSigilAvatar` | Expects an `Aksara` label in an empty chat, which the screen does not show |

Recommended with CI-03: correct these expectations, then add the class to the fixed emulator set.

## 12. Limits of this audit

- No physical device was used. Memory, frame time, haptics, microphone and camera behaviour remain *needs device*.
- R8 reachability covers the default variant; Cortex-only code was checked by source scan.
- Live provider availability was not judged; it changes by the hour.
- Complexity counts branch keywords and operators; they rank functions and are not a formal metric.
- Size savings for C are the sizes of the files involved, not a built APK.
