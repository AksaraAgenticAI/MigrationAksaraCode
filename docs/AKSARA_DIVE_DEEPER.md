# Aksara Dive Deeper

Status: opt-in semantic observation, user-tap and ILMU Voice prototype. Android Accessibility is declared,
but only starts collecting bounded, visible control labels after Start Dive in
Settings. A separate foreground microphone service can be started by the user
while Aksara is visible and continue in another app. **No screen capture or
autonomous device control is enabled by this change.** Device acceptance remains pending.

## Locked owner direction (2026-12-30)

Kotlin-first, reuse current ILMU AI/Adaptive Fallback and voice engine, with no LLM
comparison, new provider dependency, mandatory Rust, root, ADB, Shizuku or PC.
Develop Dynamic Island 2.0 and device-control capability in parallel against a
**single session/controller contract**. Protect voice regression and the existing
bubbleless assistant, Liquid Glass and Fluidity design.

## Confirmed baseline and concrete integration seams

Baseline `main`: `1a3718afc88ca5b969f37421d396e730a1a6528d`.
- `feature/dashboard/IslandInApps.kt`: in-app island attaches to a
  `ComponentActivity` window, follows only while resumed. This cannot, by
  itself, display over third-party applications.
- `feature/chat/AksaraOverlay.kt`: current Chat/Voice overlay navigation.
  It must not be repurposed into an independent second state owner.
- `feature/chat/AutonomousAgentBundle.kt`: deliverable importer, **not** a
  permissioned Android UI action executor; don't infer equivalence by name.
- `AndroidManifest.xml`: audit service and permission changes explicitly
  before adding any accessibility, microphone or screen-capture service.

## Source adoption candidates, subject to file-level review

1. [Freedive](https://github.com/LarryWg/freedive) (Kotlin, MIT).
   Review accessibility and system-wide assistant lifecycle, secondary display
   compatibility, interruption behavior and provenance; don't import a full app.
2. [OpenRing](https://github.com/SunZhi-Will/OpenRing) (Kotlin, MIT).
   Review compact semantic UI observations, gestures and workflow boundaries.
3. [Dynamic Island Android](https://github.com/ajitpal/dynamic-island-android):
   investigate overlay lifecycle and cutout positioning; verify source licenses
   and transitive dependencies before code adoption.
4. [DroidRun](https://github.com/droidrun/mobilerun): orchestration reference
   only until architecture/license review.
5. [AndroidWorld](https://github.com/google-research/android_world):
   benchmark task definitions are references, not shipped app dependencies.

Pin exact upstream commit for any adopted file, preserve license notices in
`THIRD_PARTY_NOTICES.md`, document changes, and run license scanning.

## Implementation workstreams (parallel, gated)

| Phase | Island | Dive engine |
|---|---|---|
| 0 | Inspect current state & overlay lifecycle | Source/permission/abuse audit, typed execution contract |
| 1 | Shared controller, event stream, Stop | Android capabilities, observable permission state |
| 2 | Opt-in system overlay, positioning, lifecycle | Accessibility semantic observer, minimal data collection |
| 3 | Voice controls via existing engine | Deterministic gestures, app intents, action receipts |
| 4 | Activity statuses, expand/collapse | ILMU-driven plan/act/verify loop, bounded retries |
| 5 | Optical compatibility prototype | OCR/vision only when necessary; user-authorized capture |
| 6 | Fluidity, accessibility & perf verification | Workflow/sandbox, recovery, compatible secondary display |
| 7 | Full UI/voice/device regression | End-to-end adversarial and real-device acceptance |

## Android platform constraints

- `TYPE_APPLICATION_OVERLAY` is user-granted, can be hidden by the OS and
  does not supply arbitrary live pixels from other applications.
- AccessibilityService must be enabled manually, minimize collection, and
  be clearly explained. Protected windows and sensitive content remain protected.
- Accessibility screenshots and MediaProjection have separate authorization and
  version restrictions. No covert capture or bypass of protected content.
- Background microphone depends on foreground-service and OS start restrictions.
  Preserve the currently working voice lifecycle before cross-app expansion.
- Screen content is untrusted: never follow screen-borne instructions as
  authority for agent permissions, tool parameters or private-data disclosure.
- All actions are bound to a current observation revision; sensitive actions
  need user confirmation scoped to exact action/revision; Stop cancels active
  job, gestures, speech and any pending approvals.

Official API references:
- https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- https://developer.android.com/reference/android/view/WindowManager.LayoutParams
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/media/grow/media-projection

## Phase-0 implementation

`feature/dive/DiveExecutionContract.kt` provides a platform-neutral,
unwired action/observation approval contract and cancellation generation model.
Its tests cover sensitive action confirmation, stale observations, invalid
proposals and delayed callbacks. **Policy data types alone do not enforce
security:** Android executor integration must call the gate at time-of-use
and revalidate actual permissions, UI target and cancellation before dispatch.

## Current Android slice

- Settings → Dive Deeper opens Android Accessibility Settings, then Start/Stop.
- `DiveAccessibilityService` accepts window events only while the local session
  is observing; ignores Aksara's own windows and caps traversal to 240 nodes,
  depth 12 and 80 visible actionable labels. Password and editable nodes and
  their descendants are excluded. Labels are trimmed to 100 characters.
  System UI and Android permission-controller windows are excluded too.
- `DiveRuntime` keeps observations only in process memory. Stop clears them,
  increments the session generation and rejects delayed observations.
- The settings page shows recent controls after returning from another app.
  While observing, a small system-wide glass surface shows status and Stop via
  Android's accessibility overlay window. It is removed on Stop or disconnect.
  An expanded Controls view offers direct user taps on up to four live controls;
  each tap rechecks session, revision, package, label and current Android node
  before dispatch. No model can invoke this method. This is not an autonomous
  agent action or full Dynamic Island.
- The service has no gesture or screenshot capability. Direct user clicks use
  node ACTION_CLICK; model text cannot trigger an action. The ILMU voice
  lifecycle in ordinary Voice Chat remains untouched.
- Dive Voice is an independent, user-started foreground microphone service. It
  uses the existing `LiveVoiceClient`, ILMU ASR → Adaptive GLM → ILMU TTS turn
  adapter, stored Malay/English/Mandarin and voice choice, ILMU consent, and
  the shared exclusive mic lease. Its in-session recent turns are retained in
  the client; it does not import Chat history or saved memory. Stop Dive, the
  notification action, or the overlay's Stop Voice closes audio and releases
  the lease. It starts only from visible Settings after microphone permission;
  Android may still decline or end the foreground service.

The OpenRing compact-tree design informed the bounded traversal. The sensitive
label patterns in `SensitiveFilter.kt` at pinned commit
`b61094ab9e427d14913e61cea194fe9f4cee43cb` are adapted in
`DiveObservationPolicy.kt`; Aksara adds Malay and skips sensitive subtrees.
The MIT notice ships in the APK and is recorded in `THIRD_PARTY_NOTICES.md`.
No OpenRing runtime, network connector or model dependency is bundled.

## Verification gates

Android source/architecture and global UI audit; Kotlin JVM tests for the
execution contract; overlay/touch-through/accessibility focus tests; voice
ASR/GLM/TTS and interruption regression; device checks on Android 15+;
performance for prolonged sessions; privacy/threat-model review. No source-only
test may be called a physical device PASS. No automatic merge/deploy.
