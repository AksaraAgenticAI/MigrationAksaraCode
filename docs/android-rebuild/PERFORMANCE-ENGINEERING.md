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
