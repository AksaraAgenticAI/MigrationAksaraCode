# Master Root Audit — initial baseline
Source commit: 936bf17928738861b0827f87726aa952c9f80e3c; tree 6f888acfdc671be9a0e6aefeec9c5638c3ff3625. Read-only inventory: 1,241 tracked blobs, 975 under android-native, 146 under docs, 15 GitHub workflow files. GitHub recursive tree response was not truncated. Inspected AGENTS.md, global UI contract, global UI audit script, Android source workflow, PR template, settings.gradle.kts, AksaraDesign.kt, prior master root repair and CI audit. This is an initial source audit, not exhaustive reachability, runtime or historical verification.

| ID | Status | Evidence and next investigation |
|---|---|---|
| F01 | confirmed E2 | AGENTS.md scoped only to UI before Forge; extend with domain routing without replacing UI rules. |
| F02 | confirmed E2 | scripts/global-ui-audit.cjs evaluates added lines, not legacy inventory; existing contract documents limits. Add report-only whole-tree candidate scan, reuse its rules. Do not call candidates confirmed UI bugs. |
| F03 | candidate E2 | AksaraDesign.kt retains AksaraColors.gold and comments on original gold. Trace actual color resolution, callers and visual runtime before changing; existing ban remains. |
| F04 | candidate E2 | ChatViewModel.kt (~129.5 kB), CameraVisionDialog.kt (~128.7 kB), AksaraScreen.kt (~82.4 kB) are size hotspots. Map responsibility, call chains, tests and change frequency before extracting. Size alone is not a defect. |
| F05 | confirmed E2 | Android source check runs Kotlin/JVM/assemble and real host ONNX checks; listed workflow does not run Android instrumentation tests. Existing device tests and visual evidence must be reused; device/runtime gaps remain. |
| F06 | confirmed E2 | settings.gradle.kts already includes opt-in macrobenchmark; existing performance contracts and SBOM workflows. Do not create competing infrastructure. |
| F07 | open E1 | Prior master-root-repair ledger contains historical unresolved verification and multiple versioned documents. Reconcile each against head, do not treat historic status as present fact. |
| F08 | open E0 | Full call graph, duplicate/dead code, native reachability, dependency, memory/routing and cross-system audit require further source and runtime investigation. No blanket findings yet. |

## Coverage plan
Inventory: repository, documentation, CI, UI governance, architecture module list inspected initially. Next trace chat → context/memory → provider/gateway; session lifecycle → persistence and privacy; CameraX → Compose/Backdrop; Cortex bootstrap → native loaders/process ownership; media and permissions; packaging/ABI and dependency provenance; real provider behavior and device performance. For each, inspect source, contracts, tests, Git history and runtime evidence. Use git log/blame/bisect only on a complete checkout; distinguish historical evidence. Keep baseline findings open until validated.

## Follow-up source inspection at c205dda5f152a0d973e732444729279b878347d6
Current branch inventory: 1,263 tracked blobs (includes Forge and merged December 8 refinement). Inspected actual Chat context/memory, Gradle, and modal interfaces. Findings are E2 source observations, not tested failures:
- F09: UnifiedContextEngine.kt imports vector storage, E5 embedding runtime and KnowledgeGraphStore and exposes rebuildIndex/indexCompletedTurn/retrieve/retrieveDocument. NativeMemoryIntegrity.kt handles note eligibility/consolidation and voice notes; PersonalContextBudget.kt handles provider limits. These are different apparent responsibilities; do not merge by name. Trace ChatViewModel callers, session scope and deletion/rebuild ordering before claiming unified lifecycle.
- F10: AksaraGlassModal.kt defines shared modal style and dialog header; AksaraNativeGlassDialog.kt defines Android window focus and native Dialog wrapper. Different window mechanisms may be necessary. Trace backdrop source ownership and platform lifecycle instead of replacing one blindly.
- F11: app/build.gradle.kts includes camera, MLKit, OpenCV, MediaPipe, ARCore, ONNX, Media3, Haze, Termux and multiple project modules. Verify actual ABI/package reachability, optional paths and transitive versions before dependency removal. Literal Gradle graph added as first analysis layer.
- F12: Forge's own documented directory route gateway/ was rejected by safePath; fix allows trailing slash for plan only and adds regression fixture. No runtime impact.
- F13: Source intelligence graph and history reports added; exact imports miss same-package calls, wildcard imports, reflection/JNI and dispatch. Do not claim compiler-grade reachability or closed root audit.
Next: execute report on CI/complete checkout; inspect graph candidates, verify concrete call chains and re-audit previous root-repair ledger. Local sandbox cannot resolve GitHub DNS, so repository execution must use CI or an actual checkout. No device or external API claims.
