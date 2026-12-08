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
