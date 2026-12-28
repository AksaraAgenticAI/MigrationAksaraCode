# Aksara Video Editor: Open-Source Evaluation

> **Historical record.** Forge still reads this file, so it stays here, but it is not updated. The decision was replaced: the Video Editor is now built from Concat, see the [upstream registry](../integrations/UPSTREAM_REGISTRY.md). The source code and [Features](../FEATURES.md) decide what is true.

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

## Current implementation status

The V6 timeline is now the source used to build the Media3 render composition. Each visual or audio segment is represented as a sequence with a timeline-offset gap, so segments on separate tracks can overlap in project time. The export path builds its Composition from V6 tracks and segments rather than the legacy flat clips list and single audioUri path.

The same composition factory is used to prepare a Media3 CompositionPlayer preview and a Media3 Transformer export. The preview is configured with MultipleInputVideoGraph.Factory for multi-input visual compositions. The renderer consumes video, image, overlay and sticker assets; audio tracks and optional original video audio are mixed into the output audio track. It evaluates per-layer position, scale, rotation and opacity keyframes, per-segment visual effects, audio volume keyframes, track mute/solo/visibility, global canvas/rotation/filter/color/motion settings, title/subtitle overlays, speed, audio gain and music fade-in. Audio sources are normalized to 16-bit PCM and stereo before composition.

Locked tracks remain visible in render output but reject content edits. Split, trim, duplicate, move and ripple-delete operations are now connected to the V6 store; undo/redo snapshots include the timeline project.

## Remaining limitations and verification

- Media3 Composition does not support overlapping audio/video crossfades. V6 transition metadata is rejected at export rather than silently ignored. The existing Fade through black option is a per-clip brightness fade, not a cross-dissolve.
- CompositionPlayer is still an experimental/early-preview API. Multi-video-sequence preview is actively being developed upstream; the app configures MultipleInputVideoGraph.Factory, but real-device validation is required before claiming reliable multi-layer preview/export parity.
- Text and effect tracks are currently structural lanes. Text rendering uses the existing title/subtitle overlay controls; effect lanes with arbitrary segments are not yet mapped to a dedicated effect engine.
- Waveform visualization/editing, audio recording, ducking, audio keyframe UI, masks, chroma key and advanced blend modes are not implemented.
- Imported assets remain content-URI references rather than project-managed copies. Projects can fail to reopen if the user revokes access or a provider removes the asset. Image imports currently use a five-second default duration.
- Export progress reporting, cancellation and recovery from interrupted exports still need completion. Codec support depends on the device hardware/software encoders.
- JVM tests cover timeline operations, render-plan evaluation, project JSON and source contracts. A device build, multi-input preview test, multi-track export test, audio synchronization test and golden-frame preview/export comparison are still required.

## License hygiene

- If MIT source is copied, preserve its copyright and license text in THIRD_PARTY_NOTICES.md and document modified files.
- Keep AGPL/GPL code out of the shipped app unless Aksara's distribution and corresponding-source obligations are deliberately accepted.
- Verify licenses for every transitive dependency, native binary, codec, font, LUT, sticker, sound effect and downloadable asset.
- Do not bundle FFmpeg builds or codec binaries based only on an SDK wrapper's license; inspect the exact build configuration and enabled codec libraries.
