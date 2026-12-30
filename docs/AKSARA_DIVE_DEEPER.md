# Aksara Dive Deeper and Dynamic Island 2.0

A Kotlin-first, opt-in Android device assistant. The original accessibility/voice
foundation at `8915dbea9615c8339e64afb81da6509c9d75c4aa` had semantic observation,
manual taps and separate ILMU Voice, but no model-driven action execution. The
continuation adds a permissioned device-task loop and shares its real session
state with the in-app and cross-app Island. This is not general remote control,
continuous screen capture, or permission to control a phone without its owner's input.
Physical Android acceptance is a separate gate.

## Entry points and ownership

- Settings → Dive Deeper → Android Accessibility Settings → Start Dive. Android
  owns the accessibility switch. Start Dive is a separate, local session opt-in;
  the accessibility service does not automatically start a task on connect.
- Submit an explicit device task from the Dive controls. The goal and bounded,
  filtered visible control labels go to the existing Adaptive inference route.
  Normal conversation and normal Voice Chat do not silently acquire device
  control. The existing user-set Thinking Mode applies to the inference.
- Start ILMU Voice only via a visible Aksara activity and microphone consent.
  It uses the existing foreground microphone service, existing ASR → GLM → TTS
  architecture and shared exclusive microphone lease. No new provider key,
  cloud dependency or paid plan. Device-task speech uses a separate Prepare voice task → deliberate hold and
  release flow; the fresh ASR session tags the admitted final and does not
  pass it through ordinary conversation or a second GLM call. The spoken
  receipt contains local action/verification status, not planner speculation.
  Cancelled or interrupted speech parks the microphone until Resume Voice is
  pressed, preventing trailing task speech from becoming ordinary chat.
- Stop Dive invalidates the session generation, cancels planner/confirmation,
  prevents new action dispatch and stops the Dive-owned audio. NativeRuntimeBus
  carries metadata for the Island; it does not own or execute device actions.
  The accessibility overlay and Aksara foreground surface follow the same task.
  With Dive active, the expanded external Island also shows eligible fixed
  NativeRuntimeBus statuses and per-owner Stop controls where the existing
  cancellation registry actually provides them. It does not mirror every
  in-app media or Cortex control, and is hidden on protected/locked screens.

## Native call graph and action contract

`DiveRuntime` owns one process-local task, observation revision, cancellation
and approval state. It is not a second conversation database or provider router.
`DiveAccessibilityService` attaches the Android device port; `DiveAdaptivePlanner`
uses the existing native inference API and returns a strict typed next action or
planner conclusion. Model output and screen labels are untrusted data, never
permission. The action contract locally binds an eligible command to the exact
session generation, screen/window, observation revision and target. Unknown
arguments or targets fail closed. The service rescans before dispatch.

Eligible open-app (exact local launcher match), tap, long press, back,
semantic scroll and write-only editable-field actions use Android's existing
accessibility APIs, where supported. An ordinary application explicitly named in the user task opens without an
extra confirmation when uniquely resolved and allowed. Back and semantic scrolling
are navigation. Targeted mutations with uncertain effects require an explicit
one-time local confirmation; sensitive external transactions,
permissions/security changes and protected surfaces stay with the user.
No raw coordinate injection, root, ADB or Shizuku is added. Visual
observation never authorizes a device action. A stale, ambiguous, unsupported or rejected target never becomes a new
automatic action. A user decline stops the task. The execution loop uses
bounded side-effect steps and re-observation; it does not cap normal Chat.

After dispatch, an Android acceptance receipt is distinct from an observed
screen change. A planner conclusion is not proof that an external transaction
succeeded. A missing or uncertain verification stops automatic continuation
rather than replaying an action. Stop prevents further dispatches; it cannot
undo an action that Android already accepted. The current session can continue
across foreground app changes while the process/service is alive; process death
or service disconnect requires a new explicit session, not hidden recovery.

## Privacy and permissions

- The semantic observer traverses bounded visible controls and filters
  passwords, protected values, sensitive subtrees and excluded windows. It
  never sends editable values, coordinates or local node identity to the
  task planner. Visible text can still contain sensitive information;
  heuristic filtering is not a guarantee of anonymization. Explicit device-task
  admission is required before sharing labels with the existing provider route.
- No screen-content persistence, hidden background capture, permission toggle,
  credential entry or protected-screen bypass. Screen text cannot approve itself.
  Sensitive approvals are local, single-use and invalidated on screen change.
- Android may restrict accessibility overlays, active windows, foreground
  microphone start, screen-off, keyguard or vendor lifecycle. Treat unavailable
  observations and rejected actions honestly; never fabricate a result.
- Existing Voice Notes, Live Translation, ordinary Voice Chat, Adaptive
  Fallback, Liquid Glass and Fluidity remain owned by their existing components.

## Optional visual observation

The semantic tree remains the default; the device planner never captures a
screen automatically. If the tree is insufficient, the expanded external
Island offers an explicit **Read this window locally** action. On Android 14+
this uses `AccessibilityService.takeScreenshotOfWindow` for the currently bound
application window, not a full display capture. Android protected-window errors,
locked or excluded surfaces, changed session/window/revision and editable
controls are refused; there is no alternate capture to bypass them. A frozen
image stays in RAM while the existing English/Malay local OCR reads it. OCR
filters recognized sensitive content but cannot guarantee anonymization.

The user can review the frozen preview and choose a separate **Send this image
to Vision AI** action. Only that approved image goes through the existing
eligible Adaptive image route with no chat history, memory, web or tools.
The result is read-only: no coordinate or device action is derived from it;
if the semantic tree cannot identify an actionable node, the user operates the
app directly. Stop, changing windows, closing the panel or locking the phone
invalidates the capture and discards the content. Native OCR already admitted
may unwind after Stop, but no late result or upload is admitted.

This is a one-shot Accessibility screenshot with explicit local action; it does
not request or retain a `MediaProjection` token. If continuous projection is
ever added, Android 14+ requires new system consent for each session and a
single use of each projection instance. Older Android releases keep semantic
operation without the window visual fallback. See [Android screenshot API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshotOfWindow(int,%20java.util.concurrent.Executor,%20android.accessibilityservice.AccessibilityService.TakeScreenshotCallback)) and [Android MediaProjection](https://developer.android.com/media/grow/media-projection).

## Source adoption

See [upstream provenance](android-rebuild/DIVE_UPSTREAM_PROVENANCE.md) for exact
commits, adapted symbols, licenses and source-only references. No complete
upstream assistant, host service, Python agent, model or emulator runtime is
bundled. Use the [third-party notices](../THIRD_PARTY_NOTICES.md) and packaged
licenses for attribution.

Official Android contracts: [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService),
[AccessibilityNodeInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo),
[WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams),
[foreground service start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start),
[package visibility](https://developer.android.com/training/package-visibility).

## Validation and handoff

Run the existing Android source/JVM, debug, release, device/Forge and dependency
SBOM gates. Verify exact HEAD, not a superseded CI run. Regression cases must
include untrusted screen labels, excluded windows, stale/duplicate target IDs,
unknown model arguments, approval rejection/reuse, Stop during planning and
confirmation, and the voice microphone lifecycle. On a real phone, verify
Accessibility admission/refusal, app changes, focus, Island expand/collapse and
placement (portrait/landscape and cutout), PTT/voice interruption, permission
withdrawal, lock/off, ordinary Voice Chat, Voice Notes and Live Translation,
privacy-safe behavior and no action replays. Test only a harmless example task
first; no paid or irreversible actions for QA.

Controlled JVM/source/device-emulator evidence is not physical phone evidence
or live ILMU success. Owner controls merge, gateway publish and APK release.
