# Liquid Glass V3 · Optical material replacement

Scope: all shared Aksara glass surfaces, including Main Chat, Cortex, Settings, Adaptive AI and Novel/Library. User explicitly unlocked visual styling of the literary UI. Original texts, navigation, reader progress, font sizes, engine routing, and native runtime are unchanged. Ocean image is unchanged.

The new renderer keeps the existing scene HazeState, avoids recursive tinted backdrop recording, uses low-radius scene sampling for AGSL bevel displacement, directional rim light and opposing shade, and applies a separate luminance-aware glare response. Floating controls and modals use optical rendering; content surfaces, bubbles and nested rows use lightweight material without a second blur. IME and Android 12 use a cheaper fallback. Legacy brush/blur arguments remain source-compatible but no longer define the shared V3 material. Status/selection outlines are reserved for explicit accents. Specialized screens with independently drawn content are not asserted to be completely redesigned.

## Acceptance (not yet run on device)
- Compare Main Chat, Settings, Adaptive AI, Thinking, attachments, Cortex, Novel and Library against iOS reference and build 128. Check at both bright and dark ocean regions. Refraction must be visible along rounded edges without blurring text. Verify shader compilation and live sampled pixels, not merely the presence of AGSL source. Check logcat tag AksaraOptics.
- Measure text contrast and keyboard/frame performance, including IME and terminal streaming. Confirm all provider/status controls and selected tabs remain distinguishable.
- Verify original literary contents and reading progress, and existing agent operations.
- Full APK Kotlin compile, AGSL runtime compilation and GPU visual comparison are pending. Apple's proprietary material is not available on Android; this is a native approximation, not a claim of pixel-identical fidelity.
