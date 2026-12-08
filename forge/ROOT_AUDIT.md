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
