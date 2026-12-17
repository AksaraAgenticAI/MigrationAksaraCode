# Codex engineering handoff — Camera Vision, Music Player & Video Editor

Owner decision, 18 December 2026: PR #242 and #243 will be merged separately by the owner after CI repair. This independent, documentation-only draft preserves outstanding work. Do not reimplement merged patches. Begin from actual latest main after both merges, reconcile any merge conflicts, inspect AGENTS.md and Forge contracts, and take ownership of the remaining engineering work. No dependency version upgrades were made in the prior session.

## Source checkpoints

- PR #242: Camera Vision & Experience, branch aksara/performance-experience-revolution, last pushed HEAD eb798bc23b39095162395ca3013784371a8e8667. Previous HEAD 0d0b20cebccb33205239ff232f2f7819041387d5: source-check PASS, dependency SBOM PASS, Gradle compile/unit tests/assemble completed successfully; android-compile job failed at APK verification because LibRaw source archive was absent at expected asset path. Fix: package identical upstream gzip bytes with opaque .tar.gz.bin suffix and verify their original SHA-256; CI on the fix not yet confirmed.
- PR #243: Multimedia Performance Revolution, branch aksara/multimedia-performance-revolution, last observed HEAD 54f0394f55492427c25ecb1f8193f5b500d53536. Exact-head source-check PASS, Android compile and SBOM in progress at last observation. Earlier compile/SBOM passed; older source assertion failure repaired.
- Detailed implementation history lives in android-native/docs/CAMERA-VISION-ULTIMATE-AUDIT.md and android-native/docs/MULTIMEDIA-PERFORMANCE-REVOLUTION.md in their respective PRs; read merged versions on main. These two branches are based on the same earlier main and both modify tests/aksara-feature-refinement.test.cjs; reconcile both sets of regression assertions if a conflict occurs. Do not discard either feature.

## Batch 01 — Camera Vision remaining closure
- Verify exact-head build, APK model/LibRaw archive hashes, ABI packaging, JNI symbols, ELF alignment, full notices, host depth inference. Verify Cortex delivery manifest and checksum-bound camera payload evidence.
- Research current upstream releases and compatibility for CameraX, Media3, OpenCV, MediaPipe, ONNX Runtime, ZXing, ARCore, LibRaw, NCNN and Halide; review native ABI and model assets. Use pinned verified releases/hashes, not guessed versions. Preserve existing features.
- Audit actual working-set estimates and allocation failures; GPU/Vulkan/Halide/NNAPI, RAW full-resolution demosaic, neural upscale/restoration, full-resolution photo effects, burst/fusion, depth and cinematic export. Review JNI cancellation, hardware availability, HDR/SDR and encoding fidelity, duration and storage. Keep real permission, thermal, memory, codec and storage safeguards; no fixed quotas without technical justification.
- Physical paired evidence: preview stability, FPS/dropped frames, shutter latency, output processing latency, memory, temperature, output dimensions/quality, audio, long video, RAW and all acceleration modes. No claimed speedup without measurement.
- Retest Beyond the Code, Voice & Audio, Android-first speech/Whisper fallback, tick/composer, Cortex setup, dashboard and build identity from #242. Preserve locked UI and previously physically verified paths.

## Batch 02 — Music Player
- Owner requires zero-setup: Discover opens with actual playable playlists, no user credentials, login, API key or provider setup. Existing Local Music and Radio remain. Current candidate is Wikimedia Commons licensed recordings (not a mainstream YouTube Music catalogue); exact live API, genre relevance and actual Android streaming were not verified in previous session. Verify search syntax, metadata, allowed licenses/attribution, direct playback, pagination, empty pages and playback errors. Improve catalog if insufficient using an authorized free playback source. Never fabricate tracks or bypass service access controls.
- Audit playback/session ownership, background audio, audio focus, queue continuity, local persistent URI permissions, network buffering, gapless capability, decoder/native format support and battery/performance. No forced audio quality loss. Preserve MediaSession and Dynamic Island.

## Batch 03 — Video Editor
- Review native decoder/encoder capability, selected codec, source dimensions including cropped/rotated outputs, source FPS/VFR, bitrate, HDR/SDR and color, storage/cancellation, audio sample rate/channel layout and multi-input mixing. Existing crossfade rejection is a real unimplemented rendering contract, not a gate to remove blindly. Verify crossfade implementation and preview/export parity before claiming it.
- Audit remaining timeline zoom, history ownership (UI memory-aware vs core configurable limit), effect and speed bounds, precision, long projects, import batching, waveform and keyframe performance. Preserve project persistence/backwards compatibility and true constraints.
- Review pinned Media3/decoder/encoder versions, actual required ABI payloads and notices; verify newer versions and compatibility. No unverified upgrade.
- Physical paired benchmark: buffering/startup, timeline responsiveness, dropped frames, preview rebuild, export latency, RAM, temperature, battery, source/output codec, dimensions, FPS, bitrate, audio and quality. Do not mark untested items passed.

## Acceptance
One consolidated implementation PR may follow this checkpoint after #242 and #243 are merged. Work in batches, preserve existing scope and UI, complete CI/Forge/Android compile/JVM/APK/payload verification and separate physical evidence from source checks. Record exact head, tests and known gaps. The checkpoint PR itself is documentation only and must not be interpreted as completion or authorization to merge implementation.
