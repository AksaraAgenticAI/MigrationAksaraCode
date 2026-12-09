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


## Checkpoint 4 — adaptive health, startup and measurement
- Adaptive health metadata parsing now runs on Dispatchers.Default; Gemini slot counts use one pass. Actual HTTP round-trip clock remains before parsing, latest-request gate and status semantics retained. Existing probe supersession and failure tests must pass.
- MainActivity restores vault flags without rewriting the unchanged preference; explicit toggle still persists. Launcher shortcut registration moves to lifecycle-owned IO; original splash animation and permission gating untouched.
- P3 topic-link matching reuses immutable patterns and truncates each user turn once. Reflection audit/cultivation preparation moves to worker dispatcher on captured context/archive, checks request ownership and unchanged context before proceeding; no change to cloud review policy or detached maintenance.
- Existing APK verifier adds ZIP compressed/uncompressed group totals and 20 largest entries without extracting the payload. Exact existing catalog/JNI/no-GGUF gates retained. Forge synthetic inventory test added; installed footprint and actual baseline/candidate APK comparison remain separate.
- Build report helper reads recorded GitHub job logs and extracts timestamped log spans, genuine reuse receipts and Gradle build timings; Forge fixture exercises absent data, echoed commands, successful and failed durations. Run manually with exact commit and run ID plus three downloaded job logs. No new build job, cache key or release workflow change.

### Observed production-build baseline
PR140 main commit 31de1f76de2e83f9805ffecbcbdea85731edfaeb; Cortex APK QA run 48251535317 (success), 9 Dec 2026. Job logs independently retrieved: workstation 148122858831 (97.275 s log span), cortex 148123675955 (688.987 s), release-apk 148129129767 (141.938 s). Workstation output: "Workstation reuse source: artifact; valid=true"; full rebuild skipped. Cortex Gradle reported BUILD SUCCESSFUL in 7m 14s and a subsequent 5s build. Log spans are not billed duration, queue delay or cold-build timing. This is a warm/reused payload baseline only; no fresh performance delta claimed.

### Remaining integration/measurement
Staged implementation remains unverified. Review source contracts and final candidate against canonical behavior; native runtime source changes need explicit host/native CI, Cortex changes need Cortex-enabled compile/integration, not just default Android tests. Use same-device controlled A-B-A measurements with pinned base and candidate APKs for startup/frame/heap, and trace post-response maintenance. Compare real APK inventories and source-matched build runs; no forced cache misses or fabricated metrics. Physical CPU, thermal, battery, inference quality and strict visual acceptance remain external. Do not merge before required evidence and approval.


## Checkpoint 5 — final batch validation candidate
- Earlier PR141 head 9dd6e8629e2ebc01c96803c8e6aedfb8d7a67706 passed Android Source Checks 48253446688 and Dependency SBOM 48253446722. These are not evidence for later staging changes.
- Cross-review strengthened reflection ownership after the cloud suspension: stale context cannot be published over a newer canonical snapshot.
- Enabled existing llama.cpp ARM64 host smoke/cross-compile/ELF gate for the performance PR. Full candidate-model downloads and source license re-audit remain on the original model qualification workflow; no native C++ or pinned models changed in this phase.
- Added PR-scoped Cortex-enabled compile and comparator JVM test using the existing pinned, attested upstream preparation. This is compile-only verification; not Workstation delivery or on-device runtime integration.
- Added PR-scoped paired measurement job: rebuild immutable PR140 baseline and PR candidate with same debug flags, verify identical instrumentation fixture, preserve both APK/test SHA-256s and inventory receipts, use a fresh API35 x86_64 emulator in loopback-only host namespace for A-B-A startup, frame, GC and memory measurements. Existing driver checks both baseline passes have identical APK identity and reports actual APK byte delta and installed footprint separately. This is a newly wired harness; no measurement result yet, and no hardware/battery/provider speedup claim.
- Existing Forge, SBOM and native regression checks remain enabled. No production cache, Workstation payload, release settings or UI styling changed. Final batch will fast-forward the original PR once. Any failing checks must be repaired against the final head; no automatic merge.
- Remaining after integration: actual CI and artifact inspection, paired comparison and any indicated repair; P05 trace/real phone benchmarks, live Adaptive provider latency, physical ARM64 and strict visual acceptance; production build/APK comparison when matching evidence exists. APK/build measurement is not itself proven shrinkage or acceleration. P32 cold reproducibility and issue #139 remain separate.
