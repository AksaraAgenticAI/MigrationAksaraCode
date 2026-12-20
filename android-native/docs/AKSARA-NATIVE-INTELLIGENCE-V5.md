# AKSARA Native Intelligence V5 · implementation increment

Based on PR336 native-enabled 8c5b8ba. V4 remains independently buildable. V5 is an incremental development branch; not yet deployed or device-tested.

- Cognitive: bounded native strategy enum (direct/repair/continuity/analysis), output budget, explicit correction guidance, existing hypothesis/cross-review. No fabricated reasoning trace.
- Memory: latest structured entry wins; preserves free-form notes; rejects prompt delimiters in retrieval; native context budget and synonym-aware history retrieval; existing encrypted episode/session, semantic opt-in, procedural ledger and summaries remain. Does not implement a claim-level temporal database.
- Learning: ranked curriculum from observed skill feedback and usage; local isolation check; existing reflection, rollback, validation and retirement. Not model training or fully autonomous skill transfer/generalization.
- Research: no phrase or command prefix starts a search. A provider with a native web tool uses it directly; any other provider proposes `web.search`, `web.read`, `web.crawl`, `live.weather` or `live.prayer` through the gateway's structured intent call (function call, or a hidden text proposal for providers without function calling). The gateway validates the proposal (privacy, owner Web Search switch, `webDenied` veto, SSRF-checked URL taken from the user's own message) and runs it. The explicit `/umum` command remains an isolated public query carrying no history. Relevant evidence is only the source actually returned.
- Runtime: native-only warm process observations/cooldown; provider order adapted from observed success/failure/latency; isolated model registry no Web scoring; bounded output; existing watchdog, stream recovery and resource governor. No persistent predictive latency model.
- Laboratory: measured daily quota and existing observed sample bars; no fake IQ.
- Defense: latest-entry consolidation, prompt delimiter filtering, private routing and existing encrypted skill revision recovery.
- Voice: independent Native assets for Native Core; legacy assets/build contract unchanged; preserve token broker, audio routing and Aoede. Device voice QA required.
- Task Engine excluded; Novel/Library/Alpine unchanged.

Remaining: full held-out model quality validation, genuine claim/source entailment, factual temporal revision, expanded cross-provider arbitration, richer telemetry, complete curriculum/skill transfer and full device QA. These must not be claimed complete.

Second increment: explicit `masa fakta` displays last owner revision metadata and deletes it when the owner forgets the fact; values are not duplicated. `pindah kemahiran: asal => sasaran` requests a bounded Gemini procedural adaptation, validates the target and quarantines the output for explicit approval. P90 latency uses actual samples. Model-based transfer is not automatically activated or objectively graded. Remaining: model quality validation on held-out tasks, real factual entailment, independent multi-provider arbitration and physical QA.

V5 Full Alpine owner workflow has a separate concurrency group, runs native source tests, and compiles the real APK. Distribution is withheld until live native revision 5 health/JSON/NDJSON smoke succeeds. Review calls now observe cancellation. Existing V4 build and its deployment remain unchanged. No native-only APK for V5.
