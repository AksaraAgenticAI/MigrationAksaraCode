# Aksara Forge
Frontier AI-native engineering infrastructure. Development-only; no application UI, runtime dependency, model, provider, telemetry or extra release pipeline.

## Start here
1. Read [Constitution](CONSTITUTION.md).
2. Run `node forge/forge.cjs plan android-native/app/src/main/java/...` or pass actual changed paths. Read the returned playbooks and canonical contracts.
3. Use `node forge/forge.cjs audit` for repository-wide inventory and investigation candidates. Use `node forge/forge.cjs validate` and `node --test forge/forge.test.cjs` to check the harness.
4. For cross-system work, follow [root audit](skills/root-audit/SKILL.md); use [evidence and checkpoint](EVIDENCE.md).
5. Read [baseline findings](ROOT_AUDIT.md), [decision ledger](DECISIONS.md), and [capability ledger](CAPABILITIES.md). Revalidate historical observations on current source.

The machine-readable routing and canonical references are in [registry.json](registry.json). The existing UI contract remains authoritative for visual rules. Existing CI, tests, SBOM, runtime and performance infrastructure remain authoritative for their domains. The router is a deterministic recommendation, not an AI orchestrator or proof of coverage. No agent auto-discovery is assumed; AGENTS.md explicitly points here.

## Frontier target
Level 7 is a target, not a certified achieved maturity. Add capabilities only with demonstrated value, compatibility, cost and evidence; use existing tools first. Runtime/device tests, independent review, external model benchmarks and continuous monitoring require real execution environments and explicit budgets. Never fabricate scores or silently close open findings.

## Source intelligence and observatory
- `node forge/forge.cjs graph`: lexical Kotlin exact-import graph and literal Gradle project references, cycle and ambiguity candidates.
- `node forge/forge.cjs impact android-native/app/src/main/java/.../ActualFile.kt`: reverse import reachability, not a full call graph.
- `node forge/forge.cjs history`: bounded first-parent Git hotspot candidates.
- `node forge/forge.cjs observatory`: machine-readable measured inventory counts; missing runtime metrics are explicitly unmeasured.
- `node --test forge/*.test.cjs`: complete Forge fixture suite.
Run on a complete checkout at the reviewed commit. Graph analysis can take longer than the fast CI registry gate; no external services or tokens are needed. Exact imports cannot prove reachability or safety.

Forge-changing PRs run the full read-only reports in the existing source-check job and publish seven-day JSON evidence plus a GitHub job summary. Unrelated PRs skip the heavy report; existing required checks are never skipped by Forge. Reports contain source paths, symbols, hashes/counts and candidate metadata, not source bodies or credentials. CI checkout commit in each report is authoritative (PR merge ref may differ from branch head).

## Verification tools
See [evaluation](EVALUATION.md): `compare` compares audit candidates between commits; `evaluate` scores deterministic externally produced results with coverage and latency; `model-check` explores a bounded reference model. These do not certify the app or replace actual integration/device tests. The verification fixture suite includes deliberate mutant detection.

## Compiler parser (development only)
`./android-native/gradlew --no-daemon -p forge/kotlin-ast run` uses Kotlin compiler PSI 2.1.21 (matching Android's pinned compiler) in a standalone Java 17 Gradle project. Outputs commit-bound syntax declarations and unresolved call sites to forge/kotlin-ast/build/ast.jsonl; CI generates it only for Forge changes. This is a real syntax-tree parser, not resolved type or call-graph analysis. It is not included by android-native/settings.gradle.kts or packaged. Initial compilation/fixture/whole-tree run must pass before claiming E3.

## Syntax symbol index
`node forge/forge.cjs symbol-index <ast.jsonl>` builds a commit-bound candidate symbol graph, per-function span, named call-site and branch-site metrics, and hotspot lists from the enhanced PSI report. Distinct functions use source path plus offset; overloads are not silently merged. Name candidates are explicitly unresolved, not a semantic compiler call graph. Older AST artifacts without function spans/owner offsets must be regenerated. CI generates this report for Forge changes.

## Test impact and evidence integrity
`test-map <ast.jsonl>` maps existing JVM, instrumentation, Node and Python test files to candidate Kotlin references. `test-impact <map.json> <path...>` selects candidate tests and the existing skill plan; it never skips required checks. `evidence-manifest <dir>` checks nine reports (manifest schema 2) against the exact checkout and writes a SHA-256 manifest (redirect to manifest.json); `verify-evidence <dir>` checks archived bytes and consistency, including historical schema 1 manifests. These run in existing CI. Candidate test links are not measured coverage, and a manifest is not a signed attestation.

## Current verification handoff
Use [CLOSURE.md](CLOSURE.md) as the current acceptance ledger; older sections of CAPABILITIES.md are historical snapshots. The existing Android Source Checks workflow now captures compiler-resolved IR call/constructor symbols, JVM invocation and type graphs, actual product JVM conformance, selected provider mutations and the durable finite-state model. The bytecode summary validates the type graph's commit, class count, edge counts and scanned-target membership before publishing. The compiler plugin is developer-only and opt-in for Forge changes; no app dependency or new release workflow.

For live model tests and device capture, follow the exact commands and prerequisites in CLOSURE.md. Synthetic evaluation fixtures and header/semantics parser fixtures are not evidence of real model intelligence or device behavior. Provider spending, physical-device tests and the separate full product root audit are not automatic. Do not expand the scope or merge on the strength of historical green checks alone.
