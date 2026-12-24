# Multimedia Performance Revolution — implementation checkpoint

Owner locked one separate PR for Music Player and Video Editor with zero-setup music discovery. Base main 0c2a86cde1108a055e6111c48c9276c23b2a5ef2. PR #242 is separate and remained unmerged at branch creation.

## Music Player
Discover opens first. Six genre queries resolve actual audio via Wikimedia Commons MediaWiki API, accepting public-domain/CC0/CC BY/CC BY-SA metadata and HTTPS Wikimedia upload URLs. Source and license links are displayed; no user account, credentials, provider selector or invented recording. Search and continuation paging, playlist queue, next/previous, repeat all/one, shuffle, independent local/radio queue, retained MediaSession background playback and playback errors. Local selection survives navigation/reopen when persistable URI permissions exist. Poll position only on the playing screen. Actual live catalog contract, regional licensing, content relevance and Android decoder behavior remain unverified; catalog is not mainstream streaming. Do not label placeholder fixtures as real songs.

## Video Editor
First video sets canvas from display-oriented source metadata rather than forcing a default 1080p canvas. Existing saved projects retain stored dimensions. Remove arbitrary project dimension/frame-rate admission where numeric representation is valid; actual encoder/GL limits remain. Verify unchanged original-aspect/rotation output dimensions before publishing. Single audio input avoids automatic stereo/48kHz conversion when not required; mixing still normalizes for the current Media3 pipeline. No lossless, exact FPS, bitrate or HDR claim. Remove half-second trim and quarter-second split admission (millisecond clip API still applies). Full selected waveform range retains 64 display bins with progress-aware stall guard and bounded decoder concurrency. Ruler adapts tick spacing; multi-file import rebuilds preview once.

## Outstanding
- Confirm actual Commons API query results, audio playback, licenses/attribution and default catalog availability on physical device; improve genre relevance as needed. Mainstream catalog requires a lawful playback contract, not scraping.
- Full performance audit/paired physical evidence; native codec capability, frame rate/bitrate, HDR, transitions and multi-input audio formats. Existing explicit unsupported crossfade error remains. Remaining timeline history/zoom/effect limits need technical review rather than indiscriminate removal.
- Review pinned libraries, current compatibility and complete native packaging. No version changes claimed because live upstream verification unavailable.
- Exact-head Android source/compile/Forge, APK and physical regression required. Keep draft until complete.


## Codex handoff — 18 Dec 2026 (continuation)
PR #243, branch aksara/multimedia-performance-revolution. Previous exact head a8f69f51dae62ac24302b88a3c695f1af53d9b2e: Android compile PASS, Dependency SBOM PASS, source-check FAIL (one outdated import assertion in tests/aksara-hub-media-modules.test.cjs). Replaced the assertion with the real batch-import signature and retained the import/preview gate. Commit ed2852d6d785f5bc5a57f036e787c390151f3364 contains the fix and following changes; its CI was in progress at observation.

### Additional source implementation
- Pre-group/sort compositor keyframes once; ordered binary-search interpolation reused by per-frame color and per-sample gain callbacks. Double precision for source/timeline arithmetic; prevent move beyond Long timeline end. Added JVM equivalence test, not yet verified at final head.
- GainProvider no longer declares an interpolated ramp unity until its next keyframe. Existing gain range and multi-input stereo/48kHz contract retained, not claimed unrestricted.
- Remove UI undo history fixed 30-entry cap. Retain latest snapshot and clear older history only on measured system or Java heap pressure. Core store's separate configurable history limit remains; evaluate duplicate history ownership next.
- Verify actual encoded video MIME before publishing, in addition to original-aspect display dimensions. No silent H.265 -> H.264 claim. Encoder incompatibility fails explicitly and retains source project. FPS/bitrate/HDR still not verified; image-frame-rate and multi-input cadence semantics require actual Media3 compatibility review.
- Commons search results respect returned search order; continuation appends to the MediaSession queue only if it exactly matches the previous playlist, and rejects a repeated cursor. Empty filtered pages with continuation remain navigable. Local and radio queues remain independent.
- No dependency versions changed. No external audio live endpoint or physical stream tested.

### Resume order
1. Check current PR HEAD and exact-head Android Source Checks/SBOM. Repair real failures; run JVM, Forge and APK gates, do not remove checks. Earlier compile success is not final-head evidence.
2. Verify Commons API response/search syntax/genre relevance and playback on actual device. Check artist, source and license correctness, empty pages, repeated cursors, seek/next/repeat, background audio, audio focus, local import and radio. If catalogue is insufficient, select another genuinely licensed zero-setup source; no fake catalog or scraping bypass.
3. Review latest compatible Media3/decoder/encoder libraries and package actual required ABI payloads/licenses. No invented version upgrades.
4. Finish output quality contract: source FPS/VFR, bitrate, HDR/SDR and color, audio sample rate/channel layout and mixed tracks, hardware codec capability, frame dimensions for cropped/rotated output, storage/cancellation, crossfade and long projects. Test actual codec/format support. Current crossfade rejection is a real implementation gap, not a permission gate to delete.
5. Physical paired benchmark: startup/buffering, background playback, dropped frames, timeline responsiveness, preview rebuild, export latency, RAM, thermal, battery and quality. Verify undo under pressure and project reopen. PR remains draft until engineering and physical gates close.
