# Master Root Repair — audit implementation ledger

Baseline: merged dual distribution commit 5748c630306e02974c00b1ad9b6cd3d079b60e7c. Single draft PR #119. No new feature UI, model or engine; physical-device verification is owner-operated. The original 48 audit observations are not 48 confirmed bugs. Status below describes implemented source changes, not passing runtime evidence.

| Scope | Current evidence and remaining work |
|---|---|
| R01 | Derived vector/graph deletion on memory-off, session deletion and local erase; serialized cleanup. Verify failure and lifecycle cases. |
| R02 | Audius public client key is not its API secret (https://docs.audius.co/sdk/); public read can use app name. Actual deployment credentials are not inspected. Review other credential boundaries separately. |
| R03 | Manual skill data cannot enable tools/fallback; agent approval boundaries still need full reachability review. |
| R04 | Local legacy PTY error handling, JNI argument cleanup and waitpid handling changed. Cortex upstream remains pinned. |
| R05 | Isolated runtime cancellation scoped; Cortex/headless process-tree lifecycle still needs testing. |
| R06 | Manual Skill Plugins take precedence over overlapping automatic task guidance; generic cognitive and real attachment handling remain. |
| R07 | Separate native skillContext field, independent 64 KB budget and server validation. Legacy route retains compatibility; deploy updated gateway before testing updated client. |
| R08 | Serialize selected history without reranking, enforce 24-turn transport bound, rank original notes once with ledger and semantic topics. |
| R09 | Ranking prefilter corrected; canonical learned-skill storage migration not yet implemented. |
| R10 | One observed native provider runtime per warm process, avoid duplicate outer/router observation; circuit breaker remains transport guard. Not distributed state. |
| R11 | Existing MCP approval and Adaptive AI UI retained. Further consistency review pending. |
| R12 | Autonomous recovery/queue state machine pending. |
| R13 | Single-flight isolated runtime, request-owner cancellation and stale reply filtering. |
| R14 | One Android and one dependency block; benchmark and unique dependencies preserved. libtermux binary provenance still requires inspection. |
| R15 | Voice already filters retired lessons through NativeMemoryIntegrity.voiceNotes; verify remaining shared context boundary, not a duplicate new voice brain. |
| R16 | Derived index fingerprint only advanced after successful incremental indexing; graph and vector retrieval order retained. Distinct graph responsibilities still require audit. |
| R17 | Music player participates in Android audio focus and noisy-route handling; trusted controller boundary. Physical Bluetooth/Voice/media interruptions need tests. |
| R18 | Editor export owner, cancel/cleanup on disposal, IO MediaStore commit. Cross-transition support remains explicit unsupported behavior. |
| R19 | Research rank/evidence review pending. Citation coverage is not fact verification. |
| R20 | Cache timestamp uses actual fix time; permission rechecked after async fix. Offline map retention and saved-route policy pending. |
| R21 | No speculative deletion of legacy code. Reachability and packaging evidence pending. |
| R22 | Dual distribution/cache retained and draft branch admitted to Cortex CI without release publication. Reproducible apt rootfs inputs and licensing still pending. |

Do not mark all scopes done based on source checks alone. No APK publication from this branch.
## Additional repair commit
MCP lifecycle revocation covers in-flight discovery and approval snapshots; malformed tool names are rejected instead of truncated. Queue cancellation records durable pause and recovery kind is checked; started tasks are not replayed without a checkpoint. Research uses deterministic total ordering for incomplete rerank results. Structured skill ledger is authoritative at inference while the existing editable notes remain the compatibility projection; full storage schema migration is deliberately avoided pending a lossless migration test. Offline regions reuse matching fingerprints and permit at most five Aksara packs (new limit, no silent deletion). Permission revocation halts new/current downloads when observed; already saved maps remain explicitly retained. Physical/remote runtime tests, old legacy region cleanup, process-tree proof, release reproducibility and deployment credentials remain external verification items.

Process supervision: Cortex Python now uses the existing workspace-scoped supervisor rather than launching untracked descendants directly. Android cancellation allows the existing supervisor to settle TERM before forced parent termination; emergency service cleanup signals only owned handles and performs waits off Main. This does not prove cleanup on every kernel or for every third-party tool. Added regression fixtures for canonical learned-skill selection, queue recovery and explicit MCP approval snapshots. No new execution engine.

Release integrity: Cortex APK verification checks the exported local PTY provenance marker, preventing a legacy dependency copy from silently replacing the repaired JNI. Android source CI executes Knowledge Graph JVM tests for PRs rather than only historical feature branches. Native health now advertises skillContextRevision=1; the existing readiness smoke verifies the shared identity revision directly from source, and main release publication is gated on the deployed contract (not paid or quota-dependent inference). This requires deploying the matching gateway before release; a QA build on the repair branch remains unpublished. Workstation build inputs/cache recipe are unchanged. Rootfs byte reproducibility and complete upstream licensing remain unproven.

## Second-pass closure checks
- Memory OFF retries derived erasure at startup; vector insert errors no longer advance successful indexing. Private queries omit saved memory notes even when semantic selection is unavailable. The actual selected-history budget is 20–28k characters; the 60k serializer guard leaves room for migration labels, so no change to that guard is needed.
- Live Voice freezes the opening query for memory selection, while actual style, mode or memory-policy changes can still reconnect. It retains the low-latency dedicated socket, not an additional brain.
- Offline-map observers are detached when downloads settle or the map is disposed. Stale callbacks cannot stop a newly owned region. Existing saved packs and routes are retained intentionally.
- MCP discovery has a bounded page count, matches JSON-RPC errors to request IDs and does not expose remote error-message content.
- Ledger and editable notes are stored atomically in the same encrypted context record; ledger is canonical for inference, notes are retained as an explicit downgrade-compatible projection. No destructive storage-format migration is introduced. Legacy SD-Turbo and web Code Engine are not removed based on stale code-search results; the latter has an instrumentation test. These are deliberate retention decisions, not evidence of live reachability.
- External blockers remain: deployment credentials, actual production gateway contract, physical-device tests and independently reproducible Ubuntu package inputs/upstream license clearance. Do not report all as closed.

Additional lifecycle review: the isolated runtime client has a 15s end-to-end admission/binding/response timeout, independent of its 6s service watchdog. Destroying a service invalidates its owner and removes its watchdog, and a shell process published concurrently with destruction is terminated. No new service or runtime is introduced. Actual Binder lifecycle/device tests remain required.

## Third-pass credential, execution and inventory review
- Shared Device Link memory now respects the same sensitive-query exclusion as locally selected notes. This is a conservative heuristic, not a general DLP guarantee.
- Semantic image execution rejects additional explicit negative/instructional requests without removing supported natural-language generation. Cortex approval decisions publish via atomic no-replace hard-link creation in the existing private job directory; this preserves the first decision rather than allowing an atomic rename to overwrite it. It does not turn the guest into a security sandbox. Bearer log redaction runs before generic label redaction.
- Release inventory hashes ZIP entries and archive files in bounded chunks, rejects duplicate APK entries, and streams Zstandard Ubuntu tar payloads without extracting to disk. The Full job records actual dpkg package/version/source and available copyright evidence alongside its APK inventory. This is evidence, not legal clearance. No changes to the workstation recipe/cache inputs.

Dual Distribution closure: release-only retries must use the exact URL/tag embedded in Basic (source SHA and run ID are independently validated), not a newer release attempt. Release publication checks the manifest bytes and external archive size/hash against the APK. An incomplete draft for the same commit may be retried; published releases are never overwritten. Unit fixtures cover mismatched run IDs and corrupted payloads. This preserves the original Basic/Full delivery contract and verified cache.

Canonical learned-skill persistence: encrypted context has an additive skillLedgerRevision field. Existing records import from notes, while canonical records restore the editable projection from the structured ledger rather than reintroducing stale/deleted skills or resetting their revision/feedback. Explicit owner edits still use the existing sync path. Legacy overflow is preserved without promotion, new edits respect the 40-skill bound, and mismatched/corrupt canonical records fail closed rather than truncate non-skill notes. Downgrade clients can read the original fields and naturally return to legacy migration if they write without the revision marker. Added lossless migration/retirement/deletion/overflow fixtures. No new database or UI.

## Skill registry cross-check
Compared the complete pinned Kotlin catalogue (100 native + 50 external adaptations) with the Gateway catalogue: 150 IDs in identical order, no domain/title/guidance mismatches, external alias arrays also match. Added this comparison to the existing Node contract tests. Manual Skill Plugins suppress overlapping automatic playbooks before the four-item selection cap, retaining eligible cognitive and real document/media guidance. Android and Gateway enforce the same eligibility rule. No new skill, model or engine.

## Legacy and package evidence review
- CodeEngineWebRuntime is inactive in AksaraOverlay: early return for code/terminal/engines precedes the old CodeEngineContent case. The browser-runtime class has an instrumentation test. Retain as a compatibility/test surface, not a second active engine.
- Current Cloud Studio is active. LegacyStudioContent has no caller in default-branch search; LocalSDTurboEngine and LocalModelManager have no active callers observed, and Gradle excludes SD-Turbo JNI packaging. Retain inactive sources and user model data; code-search is not whole-program proof.
- Cortex #465 passed signing/parity, unit tests and both APKs with verified cache. Full inventory: 183270 regular APK/rootfs entries, 978 dpkg package records and 937 regular copyright documents. These counts do not establish legal clearance.
- Resolve copyright aliases inside the archive and cross-check actual installed versions against the checksummed build receipt. Publish package receipt and verification JSON. Exact version evidence is not reproducibility; apt snapshot pinning, build dates, npm integrity provenance and cold-cache byte reproduction remain unresolved. Workstation recipe/cache inputs unchanged.

## Owner-approved retirement of Local SD-Turbo (R21)
The owner confirmed the abandoned local diffusion project must be removed, superseding the prior retention decision. Pinned-tree and reference review found only the standalone Kotlin runtime/model manager, orphan C++/CMake, local-only StudioRules method and test, obsolete bundled upstream license and stale UI descriptions. Remove all four dedicated files and the obsolete method/test/copy. No active build dependency, upstream source checkout or model weights were found. Keep StudioEngine.LOCAL and the history-store compatibility test solely for existing records; no generation or download path remains. Preserve historical audit records and all on-device user data. Cloud Studio generation and independent native inference/speech/Termux builds remain untouched. Added source and APK absence guards.
