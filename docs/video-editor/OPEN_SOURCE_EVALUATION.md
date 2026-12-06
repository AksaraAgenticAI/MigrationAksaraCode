# Aksara Video Editor: Open-Source Evaluation

Research snapshot: 2026-12-07

This document records candidates reviewed for the native Android editor. A feature list in a README is not proof of production reliability; every candidate still needs source review, license review, compatibility checks, and export/preview regression tests.

## Decision

Keep the existing AndroidX Media3 playback and Transformer stack as the initial platform integration. Build Aksara's project/timeline domain model independently and keep preview and export driven by the same render state. Do not embed another complete editor application or copy an engine until its code, maintenance, Android API requirements, performance, and license obligations have been reviewed.

## Candidate matrix

| Candidate | License / status | Relevant strengths | Aksara decision |
|---|---|---|---|
| AndroidX Media3 | Apache-2.0; already used by Aksara | ExoPlayer playback, Transformer export, clipping, effects, overlays, platform codecs | Keep as the current playback/export integration; validate its composition limits before relying on it for overlapping multi-track compositing |
| OpenCut (https://github.com/zaitxcode/opencut) | MIT; early-stage public repository | Android/Kotlin architecture, multi-track project model, source/target segment ranges, editor store, keyframes, shared preview/export renderer, MediaCodec/MediaMuxer export | Primary architecture and implementation reference. MIT permits reuse with required copyright/license notice if code is later copied. Do not import the whole app or its branding |
| Videomator (https://git.naxod.com/luca/videomator) | AGPL-3.0-only; F-Droid release 0.7.0 | Multi-track video/audio, waveform editing, voice recording, autosave, platform codec pipeline | Research reference only. No code reuse in Aksara unless the project's distribution and source-disclosure obligations are explicitly accepted |
| CapCraft Android (https://github.com/bearcraft-studios/capcraft-android) | License not verified in this review | Broad effects, transitions, captions, masks, chroma key, keyframes and audio tools | Excluded from implementation until a repository license and all bundled third-party notices are verified |
| Open Video Editor (https://github.com/devhyper/open-video-editor) | GPL-3.0 reported by repository indexes; verify upstream before use | Android editor using Media3 and Compose | Do not reuse code unless GPL compatibility is explicitly approved |

## Required architecture

1. Project model: project canvas, frame rate, tracks, assets, source ranges, timeline ranges, transitions, effects and keyframes.
2. Editor store: immutable mutations, undo/redo, split, trim, move, duplicate, ripple delete, track lock/visibility/mute/solo.
3. Preview renderer: one timeline clock; composite every active layer at the playhead, not just the selected source clip.
4. Export renderer: consume the same render plan as preview; produce frame-accurate timestamps and synchronized audio.
5. Asset management: persist access or copy imported assets into managed project storage; report missing media and never silently drop a track.
6. Audio engine: multiple audio tracks, waveform peaks, clip gain, fades, mute/solo, voice-over, ducking and synchronized mixdown.
7. Visual tools: per-clip color adjustments/LUTs, crop/transform, text/subtitle/image overlays, stickers, opacity/blend, masks and chroma key where the renderer supports them.
8. Animation: per-property keyframes with interpolation, scoped to the relevant segment/layer and evaluated against project time.
9. Export controls: H.264/H.265 where supported, AAC, resolution, frame rate, bitrate, audio quality, progress, cancellation, recoverable failure and storage validation.
10. Verification: unit tests for editing math and project round trips; golden-frame preview/export parity tests; device tests across supported Android API levels and hardware codec capabilities.

## Current implementation gap

The V6 timeline model is now connected to the editor's import and project-persistence path. Imported video and audio assets are probed for duration, inserted into typed video/audio tracks, shown as independent timeline lanes, and serialized with the V6 project model alongside the existing V5-compatible editor settings. Users can add video, audio, text, image, overlay and effect tracks, and control mute, solo and lock state. The playhead also evaluates a TimelineRenderPlan to report active visual/audio layers.

This is a real multi-track project/timeline integration, but not yet a professional multi-track compositor. The legacy ExoPlayer preview still plays the selected source clip; export still consumes the legacy clip sequence plus one background-music source. Track lane operations are not yet the single source of truth for split/trim/reorder/export. Waveform editing, multi-source audio mixdown, per-layer keyframe/effect rendering in the actual preview/export pipeline, and verified overlapping cross-dissolve remain unfinished. Do not describe preview/export parity or full V6 rendering as complete until those paths consume the same render plan and pass device-level golden-frame/audio-sync tests.

## License hygiene

- If MIT source is copied, preserve its copyright and license text in THIRD_PARTY_NOTICES.md and document modified files.
- Keep AGPL/GPL code out of the shipped app unless Aksara's distribution and corresponding-source obligations are deliberately accepted.
- Verify licenses for every transitive dependency, native binary, codec, font, LUT, sticker, sound effect and downloadable asset.
- Do not bundle FFmpeg builds or codec binaries based only on an SDK wrapper's license; inspect the exact build configuration and enabled codec libraries.
