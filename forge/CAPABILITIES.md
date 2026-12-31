# Capability and frontier ledger
Status is deliberately conservative: foundation = executable routing/inventory/validation or documented procedures, existing = referenced repository capability, proposed = not implemented by this PR. No claim of frontier completion.

| Domain | Status / mechanism |
|---|---|
| Constitution, global governance, engineering memory, skills | Foundation: constitution, decision index, router, six reusable playbooks, three Aksara engineering skills (independent review, CI evidence, upstream adoption) and eleven optional [Replica workflows](replica/README.md) with exact file routes. Client discovery remains unverified. |
| Deep root audit, code intelligence, entropy | Foundation: Git inventory, exact-blob duplicates, size and UI-pattern candidate report; AST/call graph, reachability and historical analytics proposed |
| Advanced testing, visual/device, performance | Existing tests, visual parity, macrobenchmark and performance contracts; mutation, property, screenshot automation and device matrix proposed |
| Intelligence evaluation | Existing intelligence tests and neural benchmark evidence; unified holdout evaluation, provider budget and statistical metrics proposed |
| Formal engineering | Proposed: model checking and invariants, starting from real session and approval contracts |
| Security / supply chain | Existing SBOM, MCP tests, security contracts; further threat model and provenance checks proposed |
| Immune system | Foundation: evidence and regression policy; automated recurrence trend analysis proposed |
| Research, documentation, product, business | Foundation: research playbook and institutional memory; actual research, user studies and cost models task-dependent |
| Observatory | Foundation: JSON inventory; no aggregate score without validated metrics |
| Intelligent CI/CD | Foundation: reuse source-check gate, route recommendations only; no change to required checks or Workstation |
| Agent workflow and continuous evolution | Foundation: AGENTS entry, checkpoint/evidence and owner control; no autonomous agent service |

Frontier extensions (all proposed beyond procedure): meta-engineering via measured review outcomes; causal intelligence via controlled hypotheses; adversarial independent review when available; engineering digital twin via source-derived dependency/state model; automated hypothesis testing; counterfactual comparisons; sandbox algorithm evolution; epistemic evidence levels (foundation); capability discovery; institutional memory (foundation); agent performance evaluation; human authority governance (foundation).

Candidate tools after audit: Kotlin Analysis API, Tree-sitter, Android Lint, Detekt, Konsist, Semgrep, PMD CPD, Kotest, mutation tooling, Roborazzi/Compose screenshot, Perfetto, Macrobenchmark, LeakCanary, Promptfoo/Inspect AI, TLA+/Alloy/Z3, OSV-Scanner, CodeQL, Sigstore. None installed here. Check compatibility, licenses, cost and actual capability before adoption. Do not add parallel engines or ship Forge to Android.

## Source intelligence extension
Implemented executable lexical Kotlin import graph, literal Gradle project graph, SCC cycle candidates, reverse import impact candidates, bounded first-parent history hotspot report and observatory inventory metrics. These are deliberately not compiler AST, semantic call graph, full knowledge graph or validated causal analysis. Test fixtures cover alias/ambiguity, cycles, reachability, Gradle references and history parsing. Execution in repository CI pending at commit time. Advanced formal, visual and model evaluation remain open.

Report execution integrated into existing CI for Forge-changing PRs: audit, graph, history, observatory, job summary, short-retention JSON artifact. This does not add an Android build or change required check names. Execution on latest commit remains pending until CI confirms it.

## Verification extension
Executable evidence comparison, deterministic result scorer (exact/set/ordered, missing coverage, p95), bounded state-model exploration and deliberate mutant tests are implemented. These are initial verification tools; actual product evaluation, Kotlin model conformance, full application mutation testing, screenshot capture and independent agent execution remain unverified/open. CI run 48061317318 successfully executed prior inventory/graph/history/observatory reports and source/Android compilation; see ROOT_AUDIT.md. The new verification suite requires fresh CI.

## Kotlin parser extension
Standalone compiler-PSI analysis with declarations and named call sites, syntax error counts and exact commit input; developer-only Kotlin compiler artifact pinned to existing Android Kotlin version. CI execution and fixture pending. Compiler type resolution, overload/dynamic dispatch, reflection/JNI and complete semantic reachability remain separate; no claim of full call graph.

## Verified baseline and symbol index
Actions run 48064047699 succeeded at branch head 4cb0e85d7e1414168896c6d81cd67287a287be2f (merge checkout 4093a45732f789748c92a267cfa43c1d8f6bacae). PSI parsed 317 Kotlin files, 12,093 declarations and 45,081 named call sites, zero reported syntax errors. Bounded reference model explored 14 states and 70 transitions. New symbol index, distinct function identities and measured syntax hotspots are implemented with fixtures; fresh CI pending. This is not compiler type resolution or proof of application behavior. Do not declare frontier completion on a successful source check alone.

## Verified symbol index and evidence closure extension
Run 48071943170 passed symbol index and both existing required jobs. Artifact 16172683419 inspected; counts and limitations in F23. Added executable candidate test map/impact routing, cross-report consistency checks and SHA-256 report manifest with negative fixtures. New CI results pending. Test references do not prove coverage or execution. Existing visual lab discovered at android-native/visual-tests (compare.py, compare-native-preservation.py and run-emulator.sh); reuse rather than build a competing image comparator. The old emulator script includes live backend instrumentation; do not run it wholesale under the no-production-probes constraint. Actual device capture, semantic compiler type resolution, application-level mutation/conformance and independent verification remain open.

## Closure continuation: real product evidence (8 December)
Run 48074166849 passed Android Source Checks at branch head 276486b3af0460eda76fb8ce062b86d36df7719b, including candidate test mapping and evidence validation. This does not establish completion of the whole product audit.

| Requested component | Current mechanism and remaining acceptance |
|---|---|
| Constitution and Global Governance | Implemented constitution, global rules and owner-controlled merge; retain existing required checks |
| Engineering Memory and Skills | Implemented decision ledger, evidence/checkpoint protocol and six routed skills |
| Evidence Integrity | Eight-report SHA-256 manifest and consistency checks passed prior CI; new independent product/mutation/bytecode artifacts require fresh CI and artifact inspection; no signed attestation |
| Test Impact Analysis | Candidate test map and route selector passed prior CI; not actual coverage or permission to skip tests |
| Semantic Code Intelligence | PSI and symbol index passed prior CI; added ASM JVM invocation graph using compiler-emitted owner/name/descriptor for compiled app classes; fresh CI and inspection pending. Source-level Kotlin Analysis API, virtual dispatch, reflection and JNI remain unresolved |
| Deep Root Audit | Inventory, dependency/history/entropy candidates and initial findings F09–F23 exist; full current product root audit follows Forge acceptance, no app refactor in this PR |
| Advanced Testing | Added deterministic JVM property tests over real provider health, refresh ownership and session archive behavior; added isolated real Kotlin provider mutation runner with three explicitly selected mutants; fresh CI pending, not whole-app mutation coverage |
| Formal Verification | Existing bounded reference model and new sequential implementation conformance tests; no proof of concurrent or full application correctness |
| Intelligence Evaluation | Added commit-bound JUnit result collector for four actual product contracts; no live model/provider reasoning evaluation, holdout or budgeted benchmark executed |
| Visual and Device Verification | Added opt-in offline emulator capture for four viewports via existing VisualParityTest, with PNG/obstruction metadata checks; actual device run and approved matching golden comparison remain external prerequisites |

New evidence commands: `python3 forge/product-evidence.py <junit-xml> <report.json>`; `./android-native/gradlew -p forge/kotlin-ast writeCompilerClasspath bytecodeGraphSelfTest` followed by `python3 forge/provider-mutation.py forge/kotlin-ast/build/compiler-classpath.txt <report.json>`. After the real Android compile, `bytecodeGraph` takes explicit commit, class directory and output properties. CI publishes these three evidence artifacts separately from the eight-report manifest.

Offline visual capture: use a fresh disposable emulator with host-enforced network isolation, airplane mode on, Wi-Fi and mobile data off; supply app/test APKs built from the recorded commit and a nonexistent output directory. Run `FORGE_DISPOSABLE_OFFLINE_EMULATOR=yes bash forge/visual-offline.sh emulator-PORT app.apk test.apk NEW_OUTPUT_DIR`. Capture does not certify pixel equivalence. Stage the resulting captures for the existing comparator only with an approved matching baseline and keep personal data out of evidence.

No production network probes, provider spending, app runtime modifications, Workstation cache changes or merge. Fresh CI is required for every new check; a green earlier commit does not establish the new implementation.
