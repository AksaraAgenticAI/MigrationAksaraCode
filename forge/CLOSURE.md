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

## Implementation continuation: remaining four capabilities

| Component | New implementation | Acceptance still required |
|---|---|---|
| Semantic code intelligence | Read-only compiler IR plugin captures actual bound call/constructor symbols, source offsets and classifier signatures during the app's opt-in compile; separate JVM type/hierarchy graph records compiled descriptor and instruction dependencies. Local K2 1.9 overload fixture passed; CI builds with pinned 2.1.21. | Pinned compiler fixture and actual app report, coverage/uncertainty review. Generic types/nullability, full engine/variant scope and dynamic dispatch not established. |
| Formal verification | Exhaustive finite durable reference protocol (two owner generations, cancel/revoke/crash/recover), three unsafe mutants and actual JVM recovery/ordering contract tests. Local equivalent model cross-check found 24 states, 192 transitions and counterexamples for all three mutants. | CI execution of the checked-in model and product tests. Real persistence transactions/process death and multi-task liveness remain device/integration scope. |
| Intelligence evaluation | Explicitly authorized external adapter harness, eight synthetic deterministic cases, separated development/holdout labels, call cap, timeout, redacted results, dataset/config/adapter digests and adversarial/missing-evidence fixtures. | No provider called; actual model quality evaluation requires a trusted adapter with network/token/spend policy, isolated credentials and genuinely unseen data. |
| Visual/device verification | Offline instrumentation capture validation expanded to 44 screenshot/semantics pairs, critical tag clipping checks, provenance and hashes, existing native-preservation comparator invoked against a caller-approved matching baseline in a temporary staging directory. | Real isolated emulator and APK/test APK, baseline approval, actual pixels/semantics; physical camera and TalkBack require appropriate device testing. |

Manifest schema 2 adds the durable report as a ninth required evidence file; schema 1 historical verification remains supported. No new production dependencies, APK runtime changes, external API calls or full product audit. The current implementation is not evidence of successful CI until the current checkout's reports pass. Do not merge before acceptance and owner authorization.

### Reproduce

- `node forge/durable-model.cjs` generates the finite-model report (from a Git checkout); `node --test forge/*.test.cjs` runs fixtures.
- `./android-native/gradlew -p forge/kotlin-ast writeCompilerClasspath`; `bash forge/kotlin-ir/build.sh forge/kotlin-ast/build/compiler-classpath.txt NEW_BUILD_DIR`. The opt-in init script takes `-PforgeIrPlugin=ABSOLUTE_JAR` and `-PforgeIrOutput=ABSOLUTE_NEW_REPORT` for `:app:compileDebugKotlin`; the existing CI runs it only when Forge changes. `python3 forge/ir-summary.py RAW_JSONL SUMMARY_JSON` validates report counts.
- `FORGE_ALLOW_EVAL_ADAPTER=yes node forge/eval-runner.cjs forge/evaluation-cases.json CONFIG_JSON ABSOLUTE_TRUSTED_ADAPTER NEW_OUTPUT_JSON`. Config keys: split, maxCalls, timeoutMs, provider, model. Adapter receives a JSON request on stdin and returns one JSON object with actual. Harness does not enforce provider token billing; adapter owner must do so.
- `python3 forge/visual-evidence.py CURRENT_CAPTURE_DIR NEW_REPORT_JSON --approved-baseline BASELINE_CAPTURE_DIR` reuses the existing pixel comparator; omit baseline to validate capture evidence only. The redesigned Dashboard requires a separately approved matching `dashboard` capture; historical `portal` images are not an equivalent baseline and must not be renamed.
