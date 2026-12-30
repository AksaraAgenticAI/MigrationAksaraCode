# Aksara Dive Deeper — Native Autonomous Agentic System

Dive Deeper is a Kotlin-first, owner-initiated Android agent using ILMU AI as
its primary intelligence through the existing Adaptive inference route. The
first Codex foundation `8915dbea9615c8339e64afb81da6509c9d75c4aa` only had
semantic observation, manual taps and ILMU Voice. The consolidated
`531ad9bd15e5ef07c290ad07ac069c58f9043d93` added the first closed task loop;
this continuation connects visual perception, gesture grounding, recovery,
local task continuity, Unified Memory and hands-free agent voice to that same
controller. Actual execution and physical acceptance are separate evidence.

## Call graph and contract

```text
Typed task / explicit PTT / explicitly enabled hands-free ILMU agent mode
  → DiveRuntime (one session + one active task, goal, receipts, pause/stop)
  → Observe (fresh Android active window, semantic controls and allowed context)
  → DiveAdaptivePlanner (ILMU-first existing native inference; typed next step)
  → Bind and validate (current session, window, revision, exact target)
  → Local approval when required / automatic safe navigation
  → Android intent, semantic node action, or explicitly grounded visual gesture
  → OS receipt + new semantic observation / newer screenshot frame proof
  → Verify → Replan or honest terminal/owner review
```

The model understands the objective and proposes the next action based on live
observations and bounded prior evidence. It is not a table of app-specific
scripts. `DivePlanJson` validates a closed action schema: the model cannot
supply its own permission, revision, command grant, or approve itself. Screen
text is untrusted data. `DiveRuntime` owns one process-local controller; the
Android device port performs actual actions and NativeRuntimeBus publishes
fixed status metadata, not private screen content. No new cloud router,
provider, model-selection mechanism, memory database, root, ADB or Shizuku.

## Perception and hybrid execution

- **Semantic first:** bounded traversal with duplicate-node suppression,
  visible/actionable labels, safe resource-ID metadata where helpful, node
  role, action eligibility, app/window/revision and local target identity.
  The observer excludes protected nodes and windows, editable values, and
  known sensitive fields. Identical labels require an exact disambiguated
  visible position; no guess based on a stale index. Node identity and raw
  display coordinates remain local.
- **Native execution:** open an explicitly named ordinary app through a
  uniquely resolved launcher Intent without extra approval; Android navigation,
  semantic scroll, tap, long press and uniquely identified write-only editable
  input. A failed semantic target can be replanned, not blindly re-clicked.
  Settings/permission/credential surfaces and obvious final regulated or
  payment actions remain user-operated. Unknown-effect mutations require a
  single-use exact local confirmation. App-specific semantic support varies.
- **Visual fallback:** when the model cannot resolve a semantic action, it may
  return a typed RequestVisual. The same task asks the owner for a window-only
  screenshot on Android 14+, runs existing Latin Malay/English Tesseract OCR,
  then offers either per-image approval or a deliberate task-scoped grant for the exact current ordinary app. A grant permits local captures/OCR, eligible Adaptive/ILMU vision sharing, and routine grounded navigation only; it is visible and revocable, and ends at task completion, app change, protected/editable screen, lock, Stop or disconnect.
  The approved image uses the existing Adaptive image route (ILMU GLM first
  where eligible) and returns a strict bounded visual target/scroll/drag
  proposal. No general-purpose coordinate command or protected-window capture.
- The gesture path maps normalized coordinates inside the actual captured
  application window using Freedive-derived geometry, excludes occluding
  windows, overlays, keyboard, sensitive controls and invalid geometry, and
  marks the target for local review. Routine scroll and narrowly locally corroborated navigation may use the active task grant. Ambiguous taps, reactions, drag, submission and sensitive mutations still require exact marked approval before dispatch.
  Just before the gesture, take a new local proof frame and compare the
  target pixels, true Android screenshot timestamp and geometry. Skydive's
  source-derived one-shot command gate correlates the dispatch ID to its
  matching callback and a strictly newer post-ack frame. Accepted but
  unverifiable gestures are not replayed. The same controller consumes the
  receipt and re-observes/replans; the visual reader is not a second agent.
- The separate **Read this window locally** control remains read-only; it
  cannot grant an action. No screenshot upload outside a deliberate owner grant, full-display fallback,
  continuous screen recorder, protected-window bypass, or coordinate action
  on known sensitive/commit controls. Android 14's window screenshot is used
  instead of MediaProjection; any future projection would need new OS consent
  per session and single-use token handling. See [Android window screenshot](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshotOfWindow(int,%20java.util.concurrent.Executor,%20android.accessibilityservice.AccessibilityService.TakeScreenshotCallback)),
  [gestures](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#dispatchGesture(android.accessibilityservice.GestureDescription,%20android.accessibilityservice.AccessibilityService.GestureResultCallback,%20android.os.Handler)),
  [MediaProjection](https://developer.android.com/media/grow/media-projection)
  and [ILMU vision](https://docs.ilmu.ai/docs/capabilities/vision).

## Recovery, social interactions and continuity

The loop distinguishes a refused dispatch (no accepted side effect), a stale
observation, Android acceptance, an exact metadata-only editor change, a new
screen/frame and an actual goal conclusion. OS acceptance records dispatch only; local observations record the specific observed effect, and objective assessments explicitly distinguish local proof, model assessment with evidence, incomplete and unverified. A changed frame alone cannot complete an objective. An uncertain interrupted mutation requires owner review before the next task. Loading/wait and verified refusal
can choose a different step or visual fallback. Bounded re-observation and
side-effect guards prevent infinite loops and replay. Accepted mutations with
unknown consequences stop and surface the receipt. Android acceptance alone is
never a claim that a post, payment or transaction succeeded.

The social workflow test exercises launch → scroll → Like → open Comment →
write-only edit → explicit local review/approval of the exact intended draft and
Post. `TYPE_VIEW_TEXT_CHANGED` may verify that the selected editor changed without
reading its private value; lack of proof requires owner visual review, and a
stale edit/changed source invalidates that grant. A confirmed external submission
must not be replayed. Cross semantic/visual reaction guards prevent toggling
repeatedly until verified navigation. These are owner-requested individual
interactions, not bulk likes or unsolicited mass posts.

`DiveMemoryContext` reads the existing encrypted SessionContextStore and
canonical Unified Memory preference selector, only when both Memory and Context
Sharing are enabled and explicitly disclosed for a device task. It uses only
relevant safe owner preferences; no raw screen pixels, screen values, drafts,
third-party messages, arbitrary memories, or device receipts are persisted into
Dreaming Memory. The current task objective and verified/sanitized prior action
summary support explicit follow-ups within the active session. Prior objectives
are context, not new authorization. Pause revokes new dispatch and pending grants;
Resume replans from the current screen. Process death, service disconnect, lock
or screen-off requires a new explicit session; no hidden restart.

## Dynamic Island 2.0 and ILMU Voice

Start Dive separately after allowing Android Accessibility in Settings. The
system-wide Island during the active session and the Aksara workspace read the
same phases: observing, planning, approval, executing, verifying, paused,
completed or attention needed. It preserves existing Chat recovery and other
real per-owner work controls, and never starts a second task controller. It
moves/disappears as appropriate for screen orientation and protected/locked
windows, with cutout-safe geometry. Other Aksara activity status can appear in
the expanded external Island, but it does not mirror every Cortex/media control.

ILMU Voice starts from the visible Aksara activity, with normal Android
foreground microphone permission and the existing shared capture lease.
ASR → GLM → TTS stays on existing Netlify Server, existing user-selected
Thinking Mode and language. Normal Voice Chat is separate. A deliberate
push-to-talk task uses a fresh socket and exact committed ID; optional explicitly
enabled hands-free Agent Mode uses a distinct VAD utterance and one-shot per-turn admission. The Island shows actual interruption availability. During planning, action and verification, fresh user speech interrupts the voice-owned task, cancels inference and audio, and invalidates the previous action tokens. During playback, barge-in is available only on a corroborated duplex headset route or observed built-in input/output with Android AEC enabled (not a physical acoustic measurement); otherwise the microphone is parked and the explicit Interrupt control is available. An accepted but uncertain operation prevents a replacement task until the owner reviews it. Capture/transport failures park the microphone; old VAD finals and stale turn callbacks cannot execute a second task. Stop invalidates
queued/modeled action grants and cancels inference, approval wait, capture and
TTS. An already accepted Android operation or in-flight OS gesture cannot
always be recalled; do not claim that Stop undoes it. Existing Voice Notes,
Live Translation, ordinary voice, Adaptive Fallback, Fluidity and Liquid Glass
retain their existing ownership.

## Upstream and verification

[Upstream provenance](android-rebuild/DIVE_UPSTREAM_PROVENANCE.md) records actual
adapted source symbols, pinned commits and packaged license/NOTICE texts from
Freedive, Skydive iOS (portable frame/command evidence gate, not its iOS
transport), OpenRing, DroidRun, AndroidWorld and Dynamic Island Android. No
full upstream assistant or host/SDK runtime is shipped.

Run exact-head Android CI/source, dependency SBOM, debug/release, JVM and Forge
device gates. JVM synthetic planner fixtures cover the real controller and
safe decisions; Android instrumentation uses a disposable local synthetic feed,
not an actual social account. Model-provider wire fixtures are not live model
success. The owner approved live ILMU synthetic tests via authorized gateway;
cloud execution was blocked before a verified inference receipt because the
installation endpoint returned `mode: off` and no token. Source auth tests
10/10 passed; no gateway inference HTTP 401/403 was observed. No authenticated
cloud live proof or provider spend was confirmed. Owner performs actual APK
and social-app/device validation separately. Confirm permission opt-in, safe
visual capture/gesture, exact approvals, recovery, pause/resume, lock/Stop,
voice interruption, Voice Notes and Live Translation on a real phone. A
custom editor without a native editable action may require direct user text
entry; semantic/visual grounding and app/device behavior are not universally
proved. No merge, publish or release without owner direction.
