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
