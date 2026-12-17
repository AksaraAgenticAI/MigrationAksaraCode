# Main Chat — Full Performance, Full Visual Fidelity

Status: scope and initial source audit only. Separate from PR #237 (local inference). No runtime changes yet.

## Owner physical report (17 December 2026)
After removal of the dark tint, main-chat keyboard transitions feel less smooth; owner suspects rendering rather than general device lag. Screenshot shows a straight horizontal boundary at the top of a partially visible assistant bubble and another at the bottom of the viewport. A still image cannot establish temporal jank or distinguish expected viewport clipping from an optical sampling artifact.

## Initial audit
At main baseline df5f3aa4df6ec8ac8b443904b57219557faaf077:
- AksaraScreen.kt places the wallpaper outside the IME-aware content column; chat viewport uses imePadding and LazyColumn, with a visibility-transition scroll collector and separate message-follow effect. Audit concurrent composer resizing/scroll/measurement and actual insets/coordinates before changing.
- AksaraDesign.kt samples live backdrop through Haze for bubbles and adds a graphics-layer refraction effect for optical roles. Both parent and sampling surface clip to shape; audit clip coordinates and effect bounds with partial visibility. IME state is read by the shared surface and affects elevation and some blur branches; measure actual invalidation, do not assume this is the root cause.
- Preserve all intentional visual tokens; distinguish normal list clipping from erroneous sampling or stale frames.

## Locked requirements
- Maximum rendering performance without sacrificing any existing visual fidelity or functionality.
- No restored dark tint, reduced blur/resolution, disabled shader/refraction, opaque substitute, IME-specific visual degradation or arbitrary resource-saving gates.
- Stabilize wallpaper coordinate space, glass sampling bounds, clip/compositing order, IME viewport and composer animation; eliminate redundant recomposition, allocation, layout/scroll and GPU work only where measurements or source evidence justify changes.
- Preserve Liquid Glass, wallpaper choice, transparency, typography, animation, message rendering, keyboard behavior, scroll position and auto-follow, all themes and accessibility settings. Respect user/system accessibility settings. Keep unrelated systems unchanged.
- Verify physical frame timing (FrameTimeline/Perfetto or equivalent), repeated keyboard open/close, long and short conversations, partially visible bubbles, streaming and scrolling. Compare actual baseline and candidate with identical visual settings; record jank and p95/p99 frame times if measured. No claims of physical success from CI alone.
- Follow consolidated source/build/regression verification and retain reversible changes.

No implementation or benchmark improvement is claimed by this scope commit.

## Owner refinement and first implementation batch
- Compact simple operations by intrinsic content width, centered within the original full-width slot; long text can occupy the available width and ambient/expanded/detail presentations retain full width. Preserve existing progress/timer/stop, 14sp status, Sara owner, shared Liquid Glass and spring animation. Compact vertical padding is 4dp; wide presentation retains 8dp. No changes to actual operation state.
- Avoid subscribing Bubble/Modal/Row/Content glass to IME changes that cannot affect their visible rendering; Floating retains its existing IME-dependent behavior. This is a source optimization, not a proven keyboard-jank fix.
- Added Android instrumentation geometry regression for short/long/ambient, plus existing single-line timer/stop coverage. Physical frame timing and screenshot artifact root cause remain unverified. Full local checkout/build and Forge commands are not available via this connector session; required CI remains mandatory.

## Source audit and second implementation batch
- Confirmed Main Chat previously requested high frame pacing with keyboard visible but also required !keyboardOpen, making that branch contradictory. Main Chat now requests the existing Android high frame rate category during foreground keyboard/streaming work, while Android retains actual refresh/power/thermal control. Other destinations retain their existing policy.
- The earlier conditional IME read was incomplete because LocalFluidityIme was static; use reader-tracked compositionLocalOf. Remove unused thinking-popup coordinate state/callbacks; the actual popup already uses its own IME-aware bottom-aligned viewport. Historical message rows no longer attach a dormant entrance layer; actual entrances are retained.
- Consolidate competing IME and message-tail scroll effects into one collector. During IME animation, insets/layout own movement; at the target inset, follow actual tail overflow once, also responding to streaming/message changes and respecting manual drag. No per-pixel scroll. Update obsolete helper tests to target the actual production path.
- Bubble sampling previously clipped the same shape both on the sampling node and parent. Keep exact parent shape and 3dp filter, avoid the redundant inner shape layer for bubbles. Floating/Modal refraction path remains unchanged. Avoid allocating a lazy lens for non-optical roles. Shared role changes require Code/theme regression even though no intentional visual change is made there.
- Root-owned wallpaper already lies outside the IME content subtree; no wallpaper asset, resolution, tint, shader, typography or actual operation changes. Screenshot boundaries coincide with partially visible list items; ordinary viewport clipping is expected, and stale Haze sampling or GPU timing cannot be distinguished from a still image. No fade/mask or dark tint workaround.
- Existing real-device macrobenchmark AksaraMacrobenchmark.chatKeyboardMotion uses FrameTimingMetric; use identical baseline/candidate installs and wallpaper/transcript, verify repeated IME transitions and partially visible bubbles, timer/stop/progress, accessibility and Light/Dark. Physical measurement and full build remain outstanding; do not report FPS or root-cause confirmation from source alone.

## Owner minor UI refinement
- Main Chat welcome footer: center the original three items with up to 16dp between them, using remaining measured width on compact viewports rather than shrinking existing text further. Retain existing 11.5sp base, existing fit calculation, weight 500, icons, 4dp icon/text gap and routes. Single-line physical fit remains to be checked.
- Message dialog recent-session preview/count: 12sp / 550 with proportional 16.8sp line height. Preserve title typography, color, search, New Chat and other routes. Added targeted source regression assertions. No physical verification claimed.

## Owner-approved appearance and navigation polish
- Shared Wallpaper/Colors preview uses the current idle composer layout, glass role, radius, attachment/mic vectors and placeholder. Local preview wallpaper is its own Haze source; no real editor, voice permission or fake operation status. Header icons and all wallpaper choices retained.
- Main Chat and Cortex Settings rows and dialog headers display About (Tentang when Malay UI selected); existing internal routes and logos retained. Center Cortex description only, preserve all About copy.
- Aksara HUB Literature and Library header replace Sastera and Perpustakaan AKSARA; search shortcuts follow the new names. Original titles/poem text, protected layout and routes unchanged. Updated affected source assertions and instrumentation expectations.

## Wallpaper integration and CI repair
- Integrate main 3c8ef7ce (only incoming file is owner-uploaded the_quiet_between_tides.jpg) as merge parent. New asset first/default, remove old Where the Ocean Breathes binary and all active registry/renderer/thumbnail/palette/knowledge references. Invalid retired selections resolve to and persist the new default, valid existing choices and imported photos stay unchanged. No material or image processing changes.
- Previous head CI run 50049212270 failed seven source assertions and one JVM test (1073 total) expecting pre-approved About/Sastera labels. Align those exact tests to the approved UI without disabling checks or altering routes. Previous SBOM passed. New CI and physical test required.
