# Hybrid, Composer and Dynamic Island — first implementation checkpoint

Baseline: 63a004309907024d4fdd589495950959c33ef570 (merged PR 142).
Owner-approved scope: Hybrid, composer, five-item Voice menu, Voice UI foundation, shared UI compliance, Forge verification, Dynamic Glass Motion, Settings consistency, Dynamic Island. No audio engine activation in this PR; Alibaba remains the only Incoming label.

## Source findings and changes (source inspection, not compiled/device evidence)
- Existing AdaptiveAccessContent repeats built-in and personal providers in Hybrid. New compact entry reuses existing encrypted vault and personal-provider consent flow; existing billing-fallback policy is preserved. No new credentials or policy.
- Composer uses separate glass surfaces and Stop; move Thinking left, use Fusion Core and native shared icon paths, keep original send glyph and remove both separate surfaces. Move chat cancellation to expanded activity surface using the actual VM stop callback.
- Attachment and Voice use one anchored menu renderer with identical geometry and material. Only existing Voice Chat is actionable; no new microphone recording is activated or advertised as ready.
- WorkspaceActivity filtered out current-workspace operations; use existing runtime snapshot plus actual chat state and attachment/provider/skill flags. Move LiveExecutionCard out of the message list; show real simultaneous operations; no idle surface. Dashboard manual refresh uses actual structured refresh completion, not a timer.
- Shared header default 19 and profile entry reused in Settings/Cortex. Existing technical account flow stays untouched. Motion UI budget is separated from the heavier rendering budget; existing motion helpers retained.

## Open acceptance items
- Full routing/fallback policy and provider selection/consent audit; current fallback policy must not be silently widened. Compact Primary/Fallback navigation presently uses shared provider configuration.
- Four deferred voice UI detail shells and hold gesture are not implemented here; audio activation belongs to PR 2.
- Global status inventory and migration beyond currently wired sources; expanded island currently inline, not a focus-layer modal; global operation cancellation beyond Chat not connected. Review concurrent tasks and scroll/layout.
- Full global dynamic-motion and header audit including explicit overrides, nested routes, reduced motion, focus and real frame timings. No claim of physical visual pass.
- Forge plan/audit and Gradle/Android Source Checks require checkout/CI; no local commands executed in this connector-only checkpoint. Required tests must not be weakened. Run source checks, JVM/instrumentation and Basic APK device QA before review/merge.

## Second implementation checkpoint
Expanded activity now uses the shared focus-layer modal at the workspace root. Chat cancellation remains the actual VM callback, and the local state list now includes observed research, media and model operation lifecycle. Dashboard refresh publication is tied to structured completion with an epoch guard. Hybrid fallback now exposes its persisted billing consent separately; the legacy 402-only contract has not been widened. Fusion Core is a bundled vector drawable; Live Execution no longer uses glyph status markers. Updated regression assertions reflect the intentionally changed shared Account and header contracts. Global inventory, all per-module cancellation, four voice detail surfaces, expanded activity behavior on nested/fullscreen routes, global motion measurements and device evidence remain open. Tests not executed locally (checkout DNS blocked).
### Third checkpoint
- Explicit Hybrid transient-fallback opt-in, separate from historical billing-only consent. Existing redaction, first-attempt and pre-output requirements are unchanged. Added policy unit tests; not executed in this environment.
- Voice menu now opens PR1 presentation shells for dictation, Listening Mode, notes and translation. No new audio engine or permission requests. Controls requiring audio callbacks are disabled, and the existing draft remains intact. PR2 owns real audio, hold-to-send, live transcription, translation and playback; UI shells still require final design/physical validation.

## Fourth checkpoint — source regression and operation ownership
Head 5a63a41: Android compile, host contracts, SBOM passed; changed-source UI audit 19 Kotlin files, zero violations. Source regression 89/93, four old UI assertions failed. Updated assertions retain real back action, size, menu route and focus-order checks. No gate disabled. Added cancellation registration to existing attachment, research, media, model, Studio and message playback owners; no independent execution system. Added Linux installation and playback signals, overlay activity visibility, and UI-only voice hold/slide cancellation state with deterministic unit tests. Code label reflects approved navigation. Fullscreen/native-window status routing and Cortex per-session cancellation require additional verification; ordinary terminal processes are not inferred from an open PTY. Local checkout retry still fails DNS. No device evidence or complete Forge audit claimed.
