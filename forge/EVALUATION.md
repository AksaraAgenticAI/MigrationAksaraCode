# Evaluation and experimental engineering
Use existing Android/Gateway test infrastructure to exercise actual implementation. Do not score a simulated answer as product intelligence. Existing tests include McpChatToolsTest (selection and approval), AutonomousQueueRecoveryTest (durable recovery), UnifiedContextEngineTest and ContextContinuityRegressionTest. See domain contracts before adding fixtures.

## Deterministic result evaluator
`node forge/forge.cjs evaluate cases.json results.json`
Cases: JSON array of {id,domain,kind,expected}; kind exact (primitive), set or ordered (string arrays). Results: JSON array of {id,actual,latencyMs?}. Generate results from an authorized harness running the actual version. Record case-set hash, model/provider version, config, source commit, environment, repeated samples and token budget separately. Never put private conversations or credentials in fixtures. Keep independent holdout sets; do not tune on them. Report missing cases and sample counts. This scorer does not judge open-text factuality or reasoning.

## Bounded model and adversarial checks
`node forge/forge.cjs model-check` explores a reference state machine for permission revocation and single finalization. A deliberate unsafe mutant is rejected in tests. This is a formalized specification experiment, not proof of Android code. Conformance against Kotlin transitions, asynchronous cancellation, persistent recovery and independent reproduction are separate work. For actual app mutation testing, use an isolated checkout, reversible changes and a test that observes behavioral failure; do not mutate production or weaken gates. Track killed/survived/equivalent mutants.

## Visual/device validation
Reuse VisualParityTest, VisualHostLifecycleTest, WorkspaceTouchRegressionTest and physical QA evidence. Establish screenshots on pinned device/API, theme, wallpaper, density, locale, font scale and motion settings. Compare pixels and accessibility semantics, then review intentional changes. Device capture, golden baseline approval, real camera/sensor and performance results are not available from a host compile. Keep sensitive screenshots out of the public repository.

## Evidence comparison
`node forge/forge.cjs compare before-audit.json after-audit.json` reports per-file/rule candidate count deltas, not visual defects. Revalidate exact line evidence and scanner versions. Do not use delta to bypass existing changed-source UI checks. No automatic rewrite, release or merge.
