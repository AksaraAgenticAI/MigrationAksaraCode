# Phase 6 — Performance Engineering

Baseline: main 31de1f76de2e83f9805ffecbcbdea85731edfaeb (merged PR140). Reuse performance-v2.md, macrobenchmark module, performance-contracts.py, existing debug frame metrics, Forge evidence and canonical runtime. No UI redesign, removed capability, provider policy changes, cache bypass or fabricated hardware numbers.

## Execution order
1. Chat context: reduce repeated allocations/scans; retain exact ranking, privacy, cancellation and history.
2. Response pipeline: trace first token, rendering, persistence and post-response summary/reflection (P05); do not detach maintenance until canonical ownership and cancellation tests demonstrate parity.
3. Startup and Liquid Glass: measure cold/warm startup, frame timing, IME and wallpaper; preserve spring and optical design.
4. Local inference and E5: RAM admission, model load/unload, CPU, thermal, throughput, cancellation and resource contention. No new runtime.
5. Cortex/Workstation: separate runtime startup from build/cache performance; P32 remains separate strict reproducibility work. Preserve offline repair cache.
6. APK/dependencies and release build: compare enabled APK and installed footprint; never remove required functionality to shrink size.
7. Automated regression and physical acceptance: existing Forge/JVM/emulator checks; real device macrobenchmark and Perfetto, no artificial numeric gate before measured baseline and variance.

## Checkpoint 1 — source-supported recall changes
- NativeEpisodicMemory: immutable scope/status regexes/sets instead of per-user construction. Sparse recall rejects zero-overlap candidates before expensive cloud-history/private-text checks. Every eligible hit still passes original guards; adjacency, scoring, rank, deduplication, exclusion and cancellation checkpoints unchanged.
- ContextPolicy: reuse compiled Unicode token pattern and Malay locale, preserving 12,000-character and 72-token boundaries, aliases and ordering.
- New regression fixtures: 600 irrelevant pairs plus relevant, local and sensitive pairs; rank/privacy/cancellation, repeat bilingual explicit boundary and public-command matching.
- This is a reduction in repeated source-level work, not a measured handset speedup. Privacy guard and all existing CI must pass. Device benchmarks and all further work remain open. No new CI or app UI.


## Locked execution strategy (owner, 9 Dec 2026 MYT)
Batch implementation first, final CI and Forge evidence second; repair and retest after the complete implementation candidate. Keep PR141 as the single integration PR. Stage changes on a separate branch without opening a second PR; advance the PR head only when the batch is ready. Preserve all existing workflows, cache/release safety gates, and owner physical-device acceptance. Intermediate staging source edits are not a pass certificate.

## Checkpoint 3 — staged implementation, not yet integrated
- Wallpaper feather uses drawWithCache with unchanged color stops, blend mode, radius and layout. Optical Haze, shader and Spring Glass retained; visual comparison pending.
- E5 direct-buffer mean pooling avoids a second full hidden-state float array, preserving accumulation order, masking and finite-value rejection. At the configured 256 × 384 output, that removes a 393,216-byte Java array per token-output embedding, not a measured heap reduction; ONNX's floatBuffer may itself allocate. Regression covers nonzero buffer position, masked NaN, active NaN and no active tokens.
- Local UTF-8 stream avoids concatenating an empty carry with callback bytes; strict decoder, bounds, cancellation and final agreement remain. Immutable validated APK model manifest cached; installed model state and full SHA-256 verification on every load remain unchanged. No retained model or new runtime.
- Single fresh native resource sample for optional-work/embedding admission; thresholds remain 384/768 MiB, power, thermal and low-battery policy preserved. Session title normalization reuses compiled whitespace regex.
- Cortex foundation scripts compare exact streaming asset bytes and regular-file 0555 mode without following final symlinks. Unchanged scripts skip temporary writes/replacement; missing, changed or incorrect-mode files use original atomic replacement. Bounded comparison JVM fixture added. Same-UID guest mutations remain outside sandbox claims; physical ARM64 integration must be verified.
- Opt-in Android async trace slices for post-response indexing, summary, reflection and encrypted archive/context writes. Static labels, no prompt or IDs; same coroutine ownership, no detached maintenance or changed timeout. Actual P05 measurements remain open.
- Existing Workstation workflow already verifies source-matched cache/artifact, pins recipe and validates offline repair; this batch does not modify that contract. APK inventory tooling already exists; no payload deletions without comparative evidence. Existing provider client is shared. Further adaptive transport/persistence/startup profiling, build/size evidence, and all exact-head CI remain open.
