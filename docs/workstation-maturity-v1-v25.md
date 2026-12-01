# Workstation Maturity V1–V29 — locked implementation contract

This is the requested scope, not a claim of completed acceptance. Preserve the development baseline and keep this PR in draft until acceptance evidence is available.

## Acceptance matrix
| Version | Requirement | Current implementation status |
|---|---|---|
| V1 | Global color enforcement: separate icon and accent colors; preserve semantic colors and official raster logos. | Partial: shared outline provider icons and Today tutorial corrected; all surfaces need audit. |
| V2 | Today is a modal above the current workspace, with back, six cards, scrollable details, freshness semantics without Cache segar. Verify prayer and GitHub. | Modal implemented; device and data audit pending. |
| V3 | Shared spring motion, gentle transition without double-mounted destinations or TerminalView/Haze crossfade. | Shared selector implemented; content transition/performance pending. |
| V4 | Linux settings: Account, Keyboard & Input; Ubuntu, OpenCode, Hermes; Storage, Diagnostic, Runtime & Performance; About Cortex. Fixed root and scrollable children. | Navigation and provider profile panels integrated; device acceptance pending. |
| V5 | Regression navigation and appearance. | Source checks passed on 4bf41db; rerun after final integration. |
| V6 | Extra keys OFF initially; real terminal events, Ctrl/Alt and appropriate native agent controls. | PTY keys implemented; physical/IME tests pending. |
| V7 | Per-runtime BYOK provider/model selection, compatible env injection for shell tools. | Explicit profile routes added for Ubuntu, OpenCode and Hermes; fixed HTTPS provider endpoints and runtime testing pending. |
| V8 | Keystore-backed authenticated encryption, credentials never logged or sent to unrelated services. | Android Keystore AES-GCM vault implemented; device acceptance pending. |
| V9 | Audit actual provider and model compatibility; prove inference. | Selected-profile environment injection and isolated Hermes bridge added; pinned upstream preflight passed on 4bf41db; actual provider inference pending. |
| V10 | Regression testing, build and acceptance. | Pending. |
| V11 | Shared editable identity and avatar across Chat and Cortex. | Existing account reused in Linux and agent bubbles; device test pending. |
| V12 | Sessions survive workspace navigation, interruption recorded without replay. | Existing owner and metadata journal retained; new acceptance pending. |
| V13 | Real provider capability, inference/streaming/tool/rate-limit evidence. | Authenticated catalog observation and engine receipts added; real provider credentials and device verification pending. |
| V14 | Immutable Free Tier first/default using existing routes; independent additional profiles; no auto-paid fallback. | Encrypted separate profile lists, explicit selection, immutable Free Tier; device test pending. |
| V15 | Smart Clipboard uses the shared Aksara dialog; multiline paste into draft, no automatic command execution. | Cortex preview and explicit Paste implemented; device test pending. |
| V16 | Redacted event journal, no prompt or secret. | Bounded process-local, allowlisted metadata journal in Diagnostic; no private prompt/tool arguments. |
| V17 | Adaptive rendering without compromising design. | Existing governor plus pressure-aware optical and motion budget; frame timing on device pending. |
| V18 | Self-diagnostics, accurate runtime results. | Local checks for assets, storage, resource governor, ABI and observed runtime; no invented inference success. |
| V19 | Search: New Chat, active sessions, Manage Memory & Session; no default command clutter. | Default hierarchy restored; matched shortcuts retained only during explicit search. |
| V20 | Three exact-case capsules, existing Local Journey pathway. | Implemented, regression pending. |
| V21 | 30 updated identity Q&A. | Updated first 30; 10 legacy matches retained outside the sequence. |
| V22 | 30 Malay philosophy excerpts with source references. | Added; editorial/source and translation review pending. Camus omitted pending rights review. |
| V23 | 33 original poems from existing Aksara Hub assets. | Reused original lines, excluded the novel. |
| V24 | Main Chat/OpenCode/Hermes bubbles use uniform 22dp corners; no tail or static border. | Implemented; visual acceptance pending. |
| V25 | Guest/account identity left-aligned to right-aligned user bubble; common account. | Implemented; visual acceptance pending. |

## Global Design Parity (mandatory)
All new UI, including Smart Clipboard, uses shared Aksara Liquid Glass, matching motion, typography, padding, transparency, colors and icon strokes. No classic Android dialog, right chevron, decorative footer, redundant explanation, or generic replacement design. Use shared components. Keep ocean wallpaper, literary UI, core runtime and existing OAuth intact. No terminal appearance customization. Primary settings/dialog layouts fixed; entered details scroll. Do not confuse configuration with verified connectivity. Never label a fake or untested provider as ready. No automatic paid routing. Do not merge until source/build/runtime acceptance is complete.

## Additional locked appearance and session amendments (V26–V29)
- V26: Remove gold from selectable preset palette, replace it with black (#000000); default icon and accent #F4F7FB. Migrate legacy gold preferences to white; preserve official raster logos, semantic status, ANSI and protected literary palette. Black is an explicit choice; contrast needs device testing.
- V27: First setup instruction uses SETUJU in capitals; case-insensitive parser remains unchanged.
- V28: Who am i, Quote Filsafat and Puisi Gaya Bebas share the existing next-chapter capsule (37dp height, 11.5sp, content width; wrap on narrow screens).
- V29: Clear nextJourney on New Chat, suppress next chapter on empty session, invalidate in-flight local journey generation when clearing.

## Final integration evidence
- Commit 4bf41db: Android Source Checks #304 PASS; Hermes preflight #198 PASS. New commit reruns required.
- Provider catalog checks use fixed HTTPS endpoints and no redirects. They do not establish inference; actual engine receipts distinguish exit and observed text/tool events. Ubuntu is a shell, not an inference engine. Selected profile applies to new shell, and no automatic paid fallback is introduced.
- The event journal is bounded to the current process; durable agent recovery remains in the existing checkpoint. Profile IDs (not credentials) distinguish resume routes.
- No claim of successful APK compile or physical-device acceptance without evidence. Visual contrast, touch, live credentials, translation accuracy and performance remain manual acceptance items.
