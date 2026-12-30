# Dive Deeper — upstream source and integration provenance

Audited on 2026-12-30 against continuation baseline
`8915dbea9615c8339e64afb81da6509c9d75c4aa` (PR #341).
These are pinned Git commits and source blobs read from actual upstream
repositories, not inferred from repository names or marketing copy. Source
adoption means adapting the identified implementation into the existing Kotlin
runtime; it does not mean adding the upstream app or inheriting its permissions,
provider stack, dependencies, evaluation scores or license exceptions.

## Adopted code, exact source and changes

| Source | Commit and source Git blob | Use and deliberate Aksara modifications |
|---|---|---|
| [OpenRing `SensitiveFilter.kt`](https://github.com/SunZhi-Will/OpenRing/blob/b61094ab9e427d14913e61cea194fe9f4cee43cb/app/src/main/java/com/openring/core/SensitiveFilter.kt) | `b61094ab9e427d14913e61cea194fe9f4cee43cb`; `069c2adfa6d231e0bab0a379a622eb5f663a2ab4`; MIT, 2026 OpenRing Contributors | Existing actual `SENSITIVE_CLASS_PATTERNS` and `SENSITIVE_CONTENT_DESC` adaptation in `DiveObservationPolicy.kt`. Aksara adds Malay, excludes password/sensitive subtrees and editable contents/descendants rather than just blanking the node's string; a non-sensitive editable field may expose only write capability and a generic label after the explicit agent consent, bounds the tree and does not ship OpenRing's full workflow, relay, scripting, model stack or always-listening microphone. Verified the existing APK MIT text is byte-identical to the pinned root LICENSE. |
| [Freedive `AgentScreen.kt`](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/AgentScreen.kt) | `231a5fb9155ac2b49ae3afd0502310d77be811e8`; `e2f9b50aa264214b34ca3f64fe054b7237a41e67`; MIT, 2026 Larry Wang | `item(id)` binds a native control to its exact indexed identity with `getOrNull(...).takeIf { ... == id }`. Adapted to Aksara's zero-based indices; session generation, observation revision, live target, approval and package/window checks remain local. No speculative launcher shortcuts or model-self-authorized action. |
| [Dynamic Island Android `IslandOverlay.kt`](https://github.com/ajitpal/dynamic-island-android/blob/f9173d680cf9fda1f604b81a3f12d72ff9cf0075/app/src/main/java/com/ajit/dynamicisland/ui/IslandOverlay.kt) | `f9173d680cf9fda1f604b81a3f12d72ff9cf0075`; `3b6e92822aac8a989f5137eccdee169bf9e8ae0b`; MIT, 2026 Ajit Kumar Pal | `computeGeo()` filters top status-bar cutout rectangles by size and selects the cutout nearest the horizontal display center. Adapted in `DiveIslandGeometry.selectPunchHole`; Aksara clamps to the safe panel area below cutout/system insets and recalculates for configuration changes. Does not transplant the independent activity repository, dual overlay/touch forwarding, notification inbox, or black iOS-like theme. |
| [AndroidWorld `AccessibilityTreeCreator.kt`](https://github.com/google-research/android_world/blob/55ddaf5edc6f6c25673aed343907d5b9dca66f84/android_world/google/apps/java/com/google/androidenv/accessibilityforwarder/AccessibilityTreeCreator.kt) | `55ddaf5edc6f6c25673aed343907d5b9dca66f84`; `04b226fc45ad6923ea08975f2edd73900351829b`; Apache-2.0, AndroidWorld authors | `processNodesInWindow()` uses breadth-first traversal and an exact-node `seenNodes` set to avoid repeated/cyclic children. Adapted into the active-window-only bounded Dive accessibility traversal: only first-seen nodes are enqueued, sensitive subtrees remain excluded, and node contents stay local unless the active session and explicit agent request authorize selected semantic context. No protobuf forest forwarding, background agent or emulator service. |
| [DroidRun/Mobilerun `replay_actions.py`](https://github.com/droidrun/mobilerun/blob/098842a8b31afbfaab0cde586ae617670f777101/mobilerun/macro/replay_actions.py) | `098842a8b31afbfaab0cde586ae617670f777101`; `bd84dd4d830e9232284bb9e85677a5dc66801ff9`; MIT, 2025 Niels Schmidt | Adapted actual closed `_ARGUMENT_MODELS` action-to-schema map and `validate_action` strict argument validation in `DivePlanJson.argumentModels` / `DivePlanJson.parse`. Kotlin's local scalar object reader rejects unknown action names, missing/extra/duplicate keys, invalid JSON token types and trailing input. No replay, Python, Pydantic or host dependency; generation/revision/approval remain local. |

## Reviewed references and exclusions

- **OpenRing**:
  [`ActionExecutor.kt`](https://github.com/SunZhi-Will/OpenRing/blob/b61094ab9e427d14913e61cea194fe9f4cee43cb/app/src/main/java/com/openring/core/ActionExecutor.kt),
  blob `7c8dcbb6573897b6c567931ebacc92919a9cffb1`, was reviewed and not
  imported. Its center-coordinate click path, focus fallback and repeated
  clipboard/long-press paste can resolve to another control or repeat a
  side effect after a screen change. Keep Aksara's current-window
  semantic action binding and explicit approval; do not introduce
  fallback clicks/paste or automatic gesture retries.
- **Freedive**: [`PipObserver.kt`](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/PipObserver.kt),
  blob `8345fc855f92bdef82a6d070a2af5c5abc80cebf`, binds a pending
  action to the source window and validates it after change. Its wider
  planner, model clients, scene capture, coordinate gesture routing and
  multi-display workflow were inspected for risk and compatibility; they
  are not ported wholesale. Aksara retains its existing ILMU and Native
  Runtime infrastructure.
- **Dynamic Island Android**: [`IslandAccessibilityService.kt`](https://github.com/ajitpal/dynamic-island-android/blob/f9173d680cf9fda1f604b81a3f12d72ff9cf0075/app/src/main/java/com/ajit/dynamicisland/service/IslandAccessibilityService.kt),
  blob `686b6435989598912acb68c13eef329c3f0d884c`, revises overlay layout
  on configuration change and closes its resources at destruction. No
  separate notification, clipboard, media or device-control surface is imported.
- **DroidRun/Mobilerun**:
  [`mobilerun/core/operator/task.py`](https://github.com/droidrun/mobilerun/blob/098842a8b31afbfaab0cde586ae617670f777101/mobilerun/core/operator/task.py),
  commit `098842a8b31afbfaab0cde586ae617670f777101`, blob
  `3d4cc7749ea0c80e67d797823778b852388246ab`. MIT, Copyright (c) 2025
  Niels Schmidt. `LocalTask.wait` observes one shared execution, without
  cancellation propagating from one waiter; `stop()` requests interruption
  once and waits for cleanup. These were reviewed for Aksara's existing Kotlin
  coroutine/session design, rather than bundling the Python host/client,
  Pydantic, ADB, cloud operator or macro replay system. Aksara must not
  silently replay prior agent actions after interruption. Where operation
  cancellation has already crossed an Android boundary, an accepted action
  might still finish; subsequent dispatch must stop and the receipt must not
  claim reversal. DroidRun host/controller code is not imported; only the separately listed strict argument-validation slice is adapted.
- **AndroidWorld**:
  [`task_evals/single/clock.py`](https://github.com/google-research/android_world/blob/55ddaf5edc6f6c25673aed343907d5b9dca66f84/android_world/task_evals/single/clock.py),
  blob `6208d505740afe6a66109225f91934a9245bdf62`, distinguishes the
  stopwatch's actual running or paused controls from an action receipt.
  This independent postcondition is a QA reference, not an Aksara
  benchmark result. Do not import its ADB tests that clear app/device data.
  Physical checks should use disposable state and independent visible
  outcomes, not just provider text or Android `performAction(true)`.

## Visual fallback: deeper source audit and adapted runtime geometry

The user explicitly requested a device agent rather than an accessibility-only
label reader. Accessibility is Android's public permissioned input mechanism;
the planner should use semantic context and semantic actions where available,
then a separately consented active-window image or local OCR when the semantic
tree cannot identify a target. A cross-app image must not silently enter
ordinary voice/chat context, and screenshot availability does not itself
authorize device input.

The following Freedive sources were read from the same MIT Git commit
`231a5fb9155ac2b49ae3afd0502310d77be811e8`:

| Source and blob | Verified upstream implementation | Aksara integration direction |
|---|---|---|
| [AgentGeometry.kt](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/AgentGeometry.kt) `1a40d2594242b838b187e5099f828aa42d822667` | `WindowBounds` uses Long spans, clip checks and rounding of normalized 0–1000 coordinates after translating the window origin. | Actual adaptation in `DiveVisualGeometry`: inverse point/box mapping, safe half-open edges, center, overflow checks. Pixel coordinates remain local; model coordinates do not name a display or Android window. |
| [AgentGesture.kt](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/AgentGesture.kt) `92038299769ae3dfd8cce6f93d935f2543185800` | `surface` builds a focused application Region; excludes overlapping higher windows and the overlay; refuses magnification/keyboard or protected surfaces; `agentPress` checks freshness/masks and guarded callback; `route` scopes gestures rather than falling back to the whole screen. | Actual adaptation in `DiveVisualGeometry.isUnobscured` and `corridor`: require the entire contact/gesture corridor within the current focused app and free of all blocker rectangles, failing closed on invalid geometry. The Android adapter is responsible for current windows and permissions, capture proof and cancellation. |
| [AgentVision.kt](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/AgentVision.kt) `c8ae3a64fdd060b412d70bf1bce810e036a231ed` | `agentImage` uses Android 14+ `takeScreenshotOfWindow`; checks active window, timestamp, bitmap dimensions and authorization, closes hardware buffer; masks sensitive rectangles at native resolution before resizing; protected-window refusal is terminal for that window. | Actual mask-coordinate clipping and monotonic freshness adaptations in `DiveVisualGeometry.safeMaskRelative` / `isFresh`. Do not fall back to whole-display capture on secure-window error. Unknown/private content requires a deliberate preview/consent or refusal; labels alone cannot guarantee privacy. |
| [PipRun.kt](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/PipRun.kt) `46d690dbcd691517b7cc32ac4f0fd1e56f3b45d7` and [PipObserver.kt](https://github.com/LarryWg/freedive/blob/231a5fb9155ac2b49ae3afd0502310d77be811e8/src/control/kotlin/dev/freedive/PipObserver.kt) `8345fc855f92bdef82a6d070a2af5c5abc80cebf` | `run` re-observes and reconciles progress after one proposal; `propose` races inference with changing screen and cancels obsolete requests. | The existing Dive controller should own the same observe→plan→bind→approve (as required)→dispatch→verify cycle. Do not import a second planner/controller or provider. |

The user's actual [Skydive iOS repository](https://github.com/JuanQuenga/skydive-ios/tree/10456012c84261a648005dc594c07bde4c5a5370)
was checked out at `10456012c84261a648005dc594c07bde4c5a5370`.
Its original cell-use project is Apache-2.0, Copyright 2026 Raynan Wuyep and
contributors (LICENSE blob `d645695673349e3947e8e5ae42332d0ac3164cd7`,
NOTICE blob `24a505231de62e7bb44a3036682746de5eae80e9`).
The exact sequence evidence gate has been adapted to Kotlin; other iOS code is architecture reference only. No iOS assets or transport are bundled:

- [PhoneActionRunner.swift](https://github.com/JuanQuenga/skydive-ios/blob/10456012c84261a648005dc594c07bde4c5a5370/Sources/CellUse/PhoneActionRunner.swift)
  (`b99877aa07569a3722458a0c9e461931ee0beea2`) is an actual deterministic
  coordinator: immutable observation UUID, frame dimensions and command UUID;
  frame→decision→delivery→re-observe. Wait for matching delivery acknowledgement.
- [SelectedSequenceGate.swift](https://github.com/JuanQuenga/skydive-ios/blob/10456012c84261a648005dc594c07bde4c5a5370/Runtime/Sources/PhoneProbeCore/SelectedSequenceGate.swift)
  (`6cb6637ece7af726191a35877ab93d49d352f5bd`) refuses mismatched
  generation, non-increasing frame timestamps, duplicate or uncertain delivery.
  Actual adaptation in `DiveVisualCommandGate.kt`: one approved action ID,
  original observation timestamp, strictly newer preflight frame, one-shot
  dispatch claim, matching callback consumed once, cancellation terminal,
  and strictly newer post-completion frame at or after the matching
  acknowledgment. The existing DiveRuntime still owns all action
  authorization; this is evidence binding, not a second task controller.
- [PhoneInputDelivery.swift](https://github.com/JuanQuenga/skydive-ios/blob/10456012c84261a648005dc594c07bde4c5a5370/Sources/CellUse/PhoneInputDelivery.swift)
  (`7e3f0ef912f74c9c6bacfe24003d258c0b3b5c39`) validates the complete
  action before issuing input; checks live context/cancellation during
  multi-event gesture and typing; releases input on error, never automatically
  replays partial input. Transport acceptance is not proof of task completion.
- [ProbeTargetGeometry.swift](https://github.com/JuanQuenga/skydive-ios/blob/10456012c84261a648005dc594c07bde4c5a5370/Runtime/Sources/PhoneProbeCore/ProbeTargetGeometry.swift)
  (`29e07bd00369c82e7b59c49bb5564d45b64a0e72`) validates target containment
  and visible area/hit test before normalizing the center.

Skydive's iOS-specific local VPN, Developer Mode, Xcode, Rust bridge, account
transport and full-screen/microphone streaming (including notifications) are
not appropriate for Aksara's Android/ILMU scope. Do not import them or require
root/ADB/Shizuku. Aksara's proof must use its own native Android permissions,
shared session generation and exact current-window re-observation.

Social feed navigation can use a scoped vertical swipe when semantic scroll is
unavailable. Like, Follow, Send, Comment and other external mutations must
have the exact target/account/content and current action bound to user approval;
re-observe actual changed state, not merely the gesture callback. A stale frame,
approval or ambiguous target requests re-planning, not blind fallback. Native
`dispatchGesture` can cancel existing touch events and need not reverse an
already accepted gesture on Stop, so Stop blocks any new dispatch and marks
uncertain delivery rather than claiming rollback.

`DiveVisualGeometryTest` covers inverse normalized coordinates, native-window
offset and clipping, overflow, center, blockers, swipe path, native masks and
monotonic freshness. `DiveVisualCommandGateTest` additionally covers stale/duplicate
command/frame, exact callback, canceled/invalid-clock terminal state and post-ack
proof. JVM verification is not evidence of a working screenshot,
gesture or social-app task on a physical device.

## Exact bundled licenses

The existing root MIT applies to original Aksara code; the combined APK
remains AGPL-3.0 under the repository's existing distribution terms. MIT and
Apache-2.0 portions retain their notices, source links and modification
record; no upstream app, dependency graph or blanket relicensing is implied.

| Upstream license at pinned commit | Git blob ID (byte identity) | APK asset under `assets/licenses/` |
|---|---|---|
| OpenRing MIT | `288af9bcb6d86f4f096e908dbde323fcf069e2d8` | `OpenRing-MIT.txt` |
| Freedive MIT | `c58e13974647bd9168e973b3f3050fc77a469e1c` | `Freedive-MIT.txt` |
| Dynamic Island Android MIT | `8eb0a9ce0d4e43a761fb65e8c070c8d971cac1b7` | `Dynamic-Island-Android-MIT.txt` |
| AndroidWorld root LICENSE | `654aa773711a7915627d351266ff5ad3f2a9bb04` | `AndroidWorld-LICENSE.txt` |
| DroidRun MIT | `8e52a0a6627293856cbac465e78ae25cb649ad82` | `DroidRun-MIT.txt` |
| Skydive iOS/cell-use Apache-2.0 | `d645695673349e3947e8e5ae42332d0ac3164cd7` | `Skydive-iOS-Apache-2.0.txt` |
| Skydive iOS/cell-use NOTICE | `24a505231de62e7bb44a3036682746de5eae80e9` | `Skydive-iOS-NOTICE.txt` |

AndroidWorld's root LICENSE includes a separate MIT exception for MiniWoB HTML
assets. The complete unmodified root file is bundled to preserve the license;
those unrelated HTML assets are **not** included in Aksara. No independent
upstream NOTICE file was present in the pinned AndroidWorld Git tree.

`tests/dive-upstream-provenance.test.cjs` recomputes the Git blob ID of each
bundled text without network access and checks source/notice pins. This is
license-source evidence, not legal clearance, SBOM certification or device QA.

## Android SDK contracts and explicit limits

- [AccessibilityNodeInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo):
  tree nodes can become stale; use current live window/node identities and
  currently available actions. Sensitive-node metadata is available from
  API 34. Exclude input/sensitive subtrees; arbitrary private content cannot
  reliably be detected via labels alone.
- [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService):
  window-content access requires enabled service capability; global actions and
  node action return values are not proof of the user's requested outcome.
  Screenshot APIs require separate declared capability and respect protected
  windows. No screenshot or MediaProjection capture is added by this
  source-adoption change.
- [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams):
  `TYPE_ACCESSIBILITY_OVERLAY` and cutout/touch window flags govern native
  placement; accessibility service state and native window lifecycle must
  permit the surface. Neither the overlay nor cutout geometry grants access
  to other apps' live pixels.
- [Foreground-service background start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start):
  on Android 14+, microphone while-in-use permissions can prevent service
  starts from the background even with a granted manifest permission.
  Require explicit user-start from a visible activity; preserve shared mic
  lease, disclosure and real stop. A cross-app overlay must not quietly
  start the microphone.
- [MediaProjection](https://developer.android.com/media/grow/media-projection):
  potential future user-authorized vision requires per-session consent and
  foreground service constraints on modern Android. The semantic path does
  not grant projection permission or bypass secure windows.

AndroidWorld benchmark performance, Freedive device acceptance and the Dynamic
Island app's own geometry are not evidence of Aksara runtime equivalence.
The integrated candidate must pass Android CI, privacy/approval regression and
physical phone testing before claiming equivalent end-to-end behavior.
