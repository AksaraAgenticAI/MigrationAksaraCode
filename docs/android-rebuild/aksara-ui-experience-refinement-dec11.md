# Aksara UI & Experience Refinement · 11 Dec 2026

Owner-locked twelve-scope change after PR #164 (baseline 002b2773d67e758fe6e67935a5a60de3f439bf69). Keep existing Liquid Glass, typography metrics, wallpaper, palette, provider branding, runtime and storage. No additional speech engine.

1. Adaptive-only Gauge Thinking Mode at the shared provider icon size; BYOK/Hybrid retain inference settings without a redundant row.
2. Remove repeated Memory overview and Summary title; the status/count remain in Memory Summary.
3. Global Automatic/Manual communication-device selector, using actual Android available communication routes (coupled input/output, not fabricated independent choices).
4. Access Lock enabled and unlocked permits capture; locked, biometric authentication, protected background and sensitive credential entry block capture. Recents snapshots suppressed while vault enabled. 
5. Vault uses existing theme, wallpaper, glass surface, typography and motion.
6. Enable/Disable use the shared selector and only commit after biometric/device credential authentication; Lock Now only when enabled.
7. Microphone composer uses shared accessible icon controls and actual RMS history.
8. Listening Mode is a direct composer control; no extra persistent bar. It reads completed assistant messages, not ambient microphone capture.
9. Regression tests include pure Kotlin capture policy and source-level checks; device acceptance remains separate.
10. Speech input retries equivalent language without regional tag when unsupported, and provides explicit per-request Android system speech fallback disclosure; no silent online recognition. Live Translation shares that recovery.
11. Voice Notes phase-specific icon controls, real sampled amplitudes and media playback progress, pause/resume, stop and confirmation before discarding.
12. Global typography and native Markdown use shared subtle theme/ink-aware text shadow (20–35% opacity), adapted by a bounded 8×8 wallpaper luminance sample once per wallpaper revision. Text metrics and glass optics are unchanged. Values still require visual review; this is a wallpaper-level estimate, not a per-glyph or per-pixel glass contrast guarantee.

Physical acceptance: capture in unlocked/disabled and deny locked/authentication/secret forms; test cold launch, manual lock, background timeout, cancelled authentication, recents, two themes and custom wallpaper. Verify Android Malay/English on-device and explicit fallback, denial/cancellation, translation, Voice Notes record/pause/resume/play/discard, microphone ownership, Dynamic Island lifecycle, and narrow/wide composer layouts. No physical evidence or CI pass claimed at authoring.

## Owner-locked additions (13–18)
- Inspector: translate display-only legacy routing IDs, preserve unknown metadata and provider/model truth.
- User bubble: size against profile name and message; ellipsis only when viewport cannot fit the name.
- Quote attribution: separate the body and right-aligned source footer, preserve original message and link.
- Dashboard: reserve BTC/ETH/SOL positions even on partial feeds, reuse existing secondary market feed; no fabricated price or percent. Existing accessible semantic direction remains.
- Calendar: use location-specific state holiday repository rather than generic device calendar, prefer today, then future date; no guessed state when permission/location unavailable.
- Retire legacy gaming subsystem, including native/WebView hosts, engines, resources, build tasks, release payloads, product knowledge and corresponding tests. Preserve unrelated WebView/media/avatar functionality and past release obligations. No rewrite of Git history or deletion of existing published license/source companions. Do not clear unrelated user storage. Existing on-device historical game preference files are not automatically erased by this source removal.

Source changes and regression contracts, not a claim of successful APK or physical QA.
