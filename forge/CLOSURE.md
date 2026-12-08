# Forge completion and audit separation
Owner direction: finish Forge tooling before modifying application architecture. No new frontier scope until the agreed capabilities are implemented or transparently recorded as externally blocked. Do not silently lower the target.

## Acceptance track
| Work | Evidence needed |
|---|---|
| Core governance, routing, audit and parser | Current commit CI, validated registry, reproducible report |
| Source intelligence | PSI candidate graph and test map validated; compiler-resolved Kotlin call edges with measured resolution/uncertainty still open |
| Evidence observatory | Cross-report consistency and digests, verified artifact bound to checkout; trend baselines need comparable runs |
| Advanced testing | Existing tests plus actual behavioral property/mutation tests on authorized host fixtures; reference model alone is insufficient |
| Intelligence evaluation | Real version-bound result generation from existing deterministic product tests; model/provider tests need authorized execution/budget |
| Formal engineering | Reference model plus conformance tests against product transitions; asynchronous/device cases separate |
| Visual/device | Reuse android-native/visual-tests capture and compare, review current fixture and offline-only command; matching baseline and emulator/device needed for actual visual evidence |
| Security and supply chain | Reuse current SBOM, security tests, source CI and pinned dependencies; confirm Forge dependency provenance and no release footprint |
| Adversarial review and evolution | Negative fixtures, documented review and independently reproduced evidence where available; no simulated independent agents |
| Full root audit of Aksara | After Forge acceptance, reconcile findings with current application source and runtime; no refactor in this PR |

No approved merge is implied by CI success. Record latest commit and test results, unresolved work, reason and required external capability. Human/device checks cannot be synthesized by a host test. No automatic merge.

## Acceptance checkpoint (8 December)
Verified baseline: branch head 0fb59404bac839a32a50f7668e8ca30a41e31833; Actions run 48085265299 (both jobs) and SBOM run 48085265361 passed. Four evidence archives and eight manifest report digests independently verified. See F24–F28 in ROOT_AUDIT.md.

| Component | Acceptance status and boundary |
|---|---|
| Constitution / governance | Implemented and validated on baseline |
| Engineering memory / skills | Implemented and validated on baseline |
| Evidence integrity | Baseline passed; new negative parser fixtures and schema 2 bytecode summary pending CI |
| Test impact | Candidate mapping verified; no mandatory test selection bypass |
| Semantic code intelligence | Actual JVM invocation graph verified; exact declaration matching and resolution uncertainty report added, pending CI. Full Kotlin source-level compiler analysis, external classpath and virtual/dynamic dispatch remain open |
| Deep root audit | Reproducible audit tooling and baseline F09–F28 verified at their recorded evidence levels; separate product-wide audit not represented as complete |
| Advanced testing | Four real JVM cases and three targeted mutants verified; new multithreaded ownership case pending CI, no whole-app mutation claim |
| Formal verification | Bounded reference model and sequential product conformance verified; eight-thread ownership test added (4 rounds, 1,024 IDs/round), pending CI; no exhaustive concurrent or persistent-state proof |
| Intelligence evaluation | Offline MCP routing, protected requests, proposal validation and actual session recall tests added, pending CI. Live model quality needs a provider, isolated credentials, authorized budget and independent evaluation data |
| Visual/device | Offline capture runner implemented and shell syntax validated; requires isolated emulator, APK/test APK and approved golden baseline to produce actual evidence; physical sensors require physical devices |

Do not treat the verified baseline as evidence of the newer commits. Do not infer signed provenance, full source semantic resolution, model quality, complete product-wide audit, or device acceptance from host CI. No merge or new release requested by this checkpoint.
