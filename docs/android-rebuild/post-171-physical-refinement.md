# Post-171 Physical Refinement

Owner-locked consolidated draft. Baseline cc93fce.

## P0 critical: unlock capabilities, preserve privacy
Audit Android NativeRequestPolicy and gateway admission; remove provider-name exclusivity only where authorized capability, privacy, consent, verified eligibility and cost policy allow. Never silently forward protected context or paid requests. Respect ChatGPT Plus, BYOK, Hybrid and Adaptive selections; preserve Gemini Live. Trace legacy settings, state, knowledge and policy. No duplicate engine. Pending implementation and regression evidence.

## Initial implementation
AI Models header, controlled BYOK provider detail, roster display order, centered API-key placeholder (left-aligned actual input), neutral thinking title/semantic description, 14sp effective island primary text, compact centered microphone error, remove duplicate notes transcription label, native folder icon, semantic red attachment removal, cancellation empty-response correction preserving retry metadata. Source edits only; not compiled or verified on device. No merge authorization.

## Outstanding
Global parent/back parity including overlay, attachment previews and per-file removal plus safe original attachment retry, full speech reliability (dictation, manual and auto translation), Reading Mode state copy, Dynamic Island full global recovery and operation migration with persistent actionable status, no fake error bubbles, legacy routing audit and authorized capability selection, global language/knowledge/README/bridge alignment, Forge and CI regression. Existing explicit media consent and cost boundaries retained until replacement is verified. Do not mark ready before substantive work and verification. One consolidated branch, no per-file commits.

## Second implementation group
- Existing global island now presents persistent chat error recovery and Retry/Dismiss controls; legacy composer error and attachment loading rows removed. Reading state distinguishes armed/preparing/actual playback callbacks. Pending attachment images decode bounded in-memory bytes off the UI thread; per-item removal revokes only selected receipt. Other types use file cards (PDF/video/audio thumbnails not yet implemented). Current last interrupted local attachment can be retried using exact in-memory user binding, without replaying expired or remote receipts or plugin context; follows existing branch semantics. No cross-restart replay.
- Adaptive vision sharing opt-in in existing Advanced Model Routing (off by default), enforced on Android and gateway, using existing image admission and stripped alternate-provider history/memory. Health ordering replaces mandatory Gemini first on authorized image route. Existing explicit prefix works. Does not authorize sensitive attachments, documents, remote receipts, paid fallback, or every private context. Direct BYOK and admitted ChatGPT routes already bypass gateway provider list; broad capability/legacy audit remains open. Speech no-match fallback only pre-speech with existing system consent; auto translation bounded one silent retry, retain previous text until next result. Device evidence pending.

## Third implementation group
- Added explicit opt-in extracted document text routing (bounded 16k characters; no remote receipts, image mix, explicit skill or episodic context; sensitive screening is defense-in-depth, not a guarantee). Both Android and gateway enforce admission; alternate request strips memory/history. Existing text routing and provider policy reused. No blanket exemption for protected data. Added Android and gateway admission tests, not executed locally.
- Recovery detail expansion, removed synthetic assistant failure text, prioritized persistent actionable recovery, fixed nullable retry guards and missing TextAlign import, updated Photos glyph. README, shared brain and Basic/Cortex knowledge updated. Full legacy audit, remaining provider-specific capability verification, remaining global status/undo migration, non-image preview types, speech quality, settings navigation parity, full bridge and Forge verification remain outstanding. No merge or deployment authorized.

## Owner correction: Global Capability Freedom & Safety Governance
Separate image/document toggles in earlier draft are superseded, not product requirements. Existing context sharing control is reused with visible disclosure at attachment submission; consent is bound to the retained in-memory attachment and rechecked against current preference. Non-composer callers default to no extra sharing. The gateway still enforces media type, provider allowlist, sensitive input, cost and receipt restrictions. Document cap matches existing 40k gateway contract, not arbitrary 16k. ChatGPT delegated attachment synthesis accepts existing admitted observation providers instead of Gemini-only, retaining explicit user request, bounded non-sensitive observation and source attribution. Hybrid spending authorization, provider-specific remote receipts and other true capability limits are retained. Forge constitution, decision index, root audit playbook, AGENTS and bridge updated. Source-only evidence; remaining audit, speech, recovery and preview parity are not closed.

## Fifth grouped implementation
- Synchronized generated Voice/Web Brain assets with gateway identity to repair prior source-check drift. Gemini Live runtime unchanged.
- Local PDF first page, video frame and media duration, RAM-only; unavailable preview retains a file card. No upload or inference serialization of previews.
- Undo moved into shared Dynamic Island with original request identity/deadline and encrypted removal owner. Restored draft uses existing conflict dialog rather than overwriting another draft. BYOK nested header displays provider identity. Source only; compile and device verification pending. Remaining global audit and end-to-end proof still open.

## Sixth grouped audit: verified call sites
- Camera Vision Search used direct Gemini regardless of authorized vision routes (gateway dedicated handler); now uses existing configured/runtime ordered vision candidates when attachment sharing is authorized, validates structured observation, strips history and memory, and keeps public-query safety filtering. No additional provider when sharing not authorized. Ordinary JSON admission unchanged. No live provider calls tested.
- Delegated ChatGPT attachment handoff previously rejected even the non-execution consented-image marker; admits that marker only, retains explicit synthesis request, verified observation identity, no actual tool calls/sources or raw attachment disclosure. Regression tests added.
- Existing Hybrid high/deep admission is a paid-spend policy (not a model capability limit); BYOK selected credential transport and provider-specific large-upload receipts, explicit tool/agent approvals and literary read-only contracts retained. Unknown upstream capabilities not claimed.
- Voice and memory session overlays retain actual entry parent instead of returning to chat, including microphone permission transition. Routine archive, draft, session, and audio toasts in AksaraScreen migrated to existing typed island notice bus. Existing inline consent/form and safety error UI remain. Scope inspected is Main Chat/Android request/gateway surfaces; full Cortex/MCP/other surface reachability and device proof not established. No claim of completed global audit or passing CI.

## Focused audit pass: MCP, Cortex and remaining navigation/status surfaces (head 5d8462f)
| Source guard or surface | Evidence / decision |
|---|---|
| McpChatTools.run: safeRequest, schema validation, frozen arguments, per-call approval; ChatViewModel personalSession gate and ChatApi.post | BYOK uses its existing personal inference session for native MCP; explicit public-research opt-in is a cost/data boundary, not lack of tool support. Retain. ChatGPT plan selector is limited to pinned public MCP catalogue; custom/authenticated schemas and observations need a distinct proven consent/transport path before widening. No evidence of safe general ChatGPT custom-MCP admission. |
| CortexNativeAgentController.request/settings | History readiness, live-job ownership, mode, workspace and session validation protect persistence/process integrity. Retain. |
| CortexNativeAgentController.setSessionCredential and CortexPreviewScreen.showRaw | Hermes UI uses owner-scoped Auto Free/profile behavior, OpenCode uses per-session provider credentials. Guest shell still exposes official provider-locked configuration; manual Hermes UI OAuth is explicitly superseded in the shell. Do not silently reactivate an obsolete path or assert universal provider support. Reconsider after upstream/profile compatibility evidence and owner decision. |
| NativeExecutionIntent.matches | Deterministic Android execution recognizes implemented image/document/media handlers; unsupported tasks are not claimed executed. Not a global inference allowlist. Retain scope. |
| CortexPreviewScreen.closeDialog | Doctor/journal and Settings/HUB origins represented; preserve parent transitions. |
| McpPluginsDialog | Modal close previously bypassed Custom MCP parent; now same back callback. Public connection notices and actual busy state use shared Dynamic Island; detailed Custom MCP form errors stay local. |
| AksaraSearchHub and Basic Linux | Routine delete outcome, diagnostic expiry and browser failure moved to typed shared notice bus; no raw text added to telemetry. |
| McpOAuthCallbackActivity, CameraVisionDialog, MainActivity permission flow | Separate activity/camera window or system permission context can lack the shared island host. Retain local feedback until a proven visible host is available; do not suppress necessary confirmation. |

This is targeted source evidence, not exhaustive repository reachability or runtime proof. Unverified provider-specific upstream contracts, other module-local status/consent surfaces, and previous changes remain subject to further review. Owner requested regression/CI/Forge as final phase; none run or changed in this pass.

## Broad UI source audit (head 1650d7e)
The recursive GitHub tree returned without truncation (537 Kotlin paths including test and variant sources). Screen-oriented inspection covered shared design/modal/typography, Main Chat/composer/attachment, settings/account/memory/privacy/advanced, Adaptive/BYOK/model health, MCP/Skills, Voice/translation/notes, Camera, Hub, browser/media/editor, Studio, Dashboard/map/tutorial, protected literature, Basic Linux and Cortex. This is a static, targeted source screening of major surfaces, not a complete line-by-line classification of all 537 files or visual proof.

| Evidence | Decision |
|---|---|
| AksaraDesign.kt: AksaraColors.gold resolves to neutral theme foreground | Retain compatibility accessor; literal names are not proof of gold rendering. No blind replacement. |
| StudioWorkspace.kt: literal blue/brown gradient, golden border, glyph placeholder and mixed UI language | Reuse shared glass row, neutral background, bundled image icon, remove decorative placeholder sentence, localize selected controls and consent notice. User-generated images and prompts remain untouched. |
| NativeThinkingContent.kt: mode descriptions diverged from owner-locked copy | Restore locked English descriptions; preserve mode IDs and semantic color policy. |
| TodayScreen.kt: Release APK raw Malay evidence state displayed directly | Localize display only, preserve raw state and semantic color decision. |
| Hub, Tutorial, Report Issue, Deep Research | Localize identified visible controls and disclosure copy; do not remove permission notices or change workflows. |
| AdaptiveMessageMetrics / Chat profile identity | Actual glyph measurement with padding/avatar/gap and viewport clamp exists; no unverified width change. Long-name behavior requires physical acceptance. |
| Global modal/focus, theme and typography contracts | Shared owners present; exact Light/Dark optics, compact screen, touch, motion and performance remain device-dependent. Camera and native activities retain necessary platform-specific feedback. |
| Cortex Native Agent panel | Raw Text and explicit sizes are legacy candidates; distinguish app chrome from protected terminal/agent content before migration. No broad styling rewrite. |
| Protected literature and official logos | Preserve content, source attribution, branding and protected layouts. |

Remaining: exhaustive per-file classification of residual locale/status and literal style candidates, proof of layout/contrast and accessibility on actual devices, and final regression/CI/Forge. No regression checks or CI/Forge repairs run in this pass; owner explicitly ordered them after audit. No assertion that all UI is defect-free.

## Detailed UI audit: locale and evidence presentation (head f681ebb)
- Privacy: localized disclosure, confirmation and actions without changing deletion scope, data handling or permission. Deletion result stays typed until render and uses semantic success/error.
- Advanced Settings: localized selected diagnostics and routing controls, removed misleading brand-only phrasing from explanatory UI without changing routing policy. Internal module registry content remains a separate localization task.
- Legacy memory panel: corrected contradictory default-off statement against ChatState.memoryEnabled=true; current state and controls follow locale. No change to persisted memory or consent.
- Observatory: localized labels and evidence results at presentation only, retaining pure evidence policy and module IDs. Local snapshot strings and arbitrary upstream error text not claimed fully translated.
- Media Engine: localized controls and known local result states without changing execution. Report Issue uses shared input typography and semantic error color; public submission consent unchanged.
- Tutorial: localized navigation/actions/section labels and evidence availability. Examples and instructional content preserved. Voice transcript confirmation and Studio Audio control labels localized. Deep Research replaces text-glyph progress markers with explicit semantic status labels.
- No redesign, provider/permission change, CI/Forge repair or regression execution in this pass. Remaining locale registry bodies, Map, Studio gallery/settings, detailed Cortex/camera/browser chrome and complete residual classification still open; no physical or compile claims.

## Continued detailed UI audit (head 76bd298)
- Map: localize visible location/routing/traffic controls and privacy disclosures; align empty TomTom credential hint centrally and error ink with semantic theme. No changes to location permission, routing, credential storage or navigation TTS. External geocoder/traffic messages and spoken Malay maneuver text remain unchanged.
- Studio workspace and compact generator: localize settings, picker and gallery controls; preserve internal model/preset IDs and prompt content. No provider policy or generation changes.
- Camera: localize selected viewfinder and diagnostic controls; retain intentional high-contrast viewfinder and shutter colors and separate-window clipboard confirmation. No camera pipeline or capture policy change.
- Cortex: migrate AgentButton, AgentLine, bubble status, meter/status rows and search accessibility label to shared typography/locale. Do not alter terminal monospace or tool output. Other raw Text call sites need separate chrome/content classification.
- Targeted static audit, not exhaustive visual verification. Source code not compiled, regression/CI/Forge deferred per owner sequence. Residual full content localization (Advanced registry, tutorial bodies, dynamic upstream errors), remaining Cortex and specialized screens require additional evidence. No new permission or UI engine.

## Global UI governance review matrix (source baseline c2056e0)
The complete non-test Kotlin inventory contains 363 paths across main, Cortex, noCortex, local-generative variants and debug (recursive tree not truncated). Inventory is not equivalent to reading every line. Prior passes plus this pass inspected the shared UI owners and targeted feature screens. All ten governance categories have received source review; open findings are explicitly retained below, so Reviewed does not mean passed or closed.

| Governance | Reviewed evidence / disposition | Outstanding proof or finding |
|---|---|---|
| Liquid Glass | AksaraDesign, AksaraGlassModal, AksaraNativeGlassDialog, StudioWorkspace, CameraLiveGlass; removed known literal Studio gradient/border. | Visual optics on device. |
| Semantic colour | AksaraSemanticColour.status, ProviderStatusPalette, Dashboard, Thinking Mode, privacy and monitor warnings; preserve neutral legacy alias and brand marks. | Theme contrast of semantic ink on actual wallpaper. |
| Typography | AksaraVisualPolicy, aksaraResolvedTextStyle, AdaptiveMessageMetrics, NativeMarkdown/FluidityMarkdown, Cortex chrome rows, report input. | Remaining raw-text chrome in specialized screens; visual metrics and font scaling. |
| Language | uiLabel/uiStatusLabel, settings/privacy, provider, voice, island, Studio, camera, map, explorer, system monitor, tutorial chrome; identified obsolete tutorial navigation and provider list corrected. | Advanced registry and Tutorial instructional prose, local/remote error text and other residual hardcoded strings are not fully localized. |
| Navigation | WorkspaceNavigation, AksaraScreen route parents, AksaraOverlay, Settings and advanced back callbacks, MCP, search, browser and Cortex; parent-aware fixes in earlier groups. | Device back/gesture/nested dialog proof and specialized route reachability. |
| Dynamic Island | WorkspaceLiveActivity, NativeRuntimeBus, cancellation registry, chat recovery and undo, attachment status, MCP and native operation producers. Active notice no longer lost behind running/armed operations; attachment stage labels localized without filenames. | Verify Retry, timers and stop/dismiss behavior on APK; isolated system/camera windows retain essential feedback. |
| Iconography | AksaraIcon registry, provider mark size, Attachment icons, Studio native placeholder, camera vectors and shutter exception. | Device alignment and complete drawable/legacy glyph classification. |
| Focus & Spring Motion | AksaraMotion, FluidityInteraction, modal registry and shell, shared wallpaper/scene ownership, reduced-motion/resource gating. | Verify focus and motion visually, input trapping and compositor behavior. |
| Accessibility | Header/action semantics, selected controls, voice controls, native modal focus and semantics clearing, search/attachment descriptions; stop-operation label localized. | TalkBack, keyboard focus, text scaling, touch target and contrast checks on device; not claimed accessible by source review alone. |
| Layout consistency | AdaptiveComposerLayout, global text measurement, modal viewport constraints, AksaraModalPages, fixed directories and scroll detail, Dashboard compact rows, Cortex status chrome. | Compact/large devices, IME overlap, long account names, preview overflow and landscape QA. |

This pass also localized native file management/monitor controls and selected learning/tutorial labels, using existing UI policy without changing task execution, paths, permission gates, raw status IDs or user content. No CI/Forge or regression run requested at this stage. Review matrix covers each governance category, but a full per-file defect-free claim is not warranted; remaining static findings and device proof are separately listed.
