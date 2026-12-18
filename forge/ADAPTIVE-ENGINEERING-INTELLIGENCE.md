# Aksara Forge — Adaptive Engineering Intelligence

Status: founder-authorized architecture specification; implementation and verification pending.
Owner: Shaiful Ridhwan. Architecture and skill design: ChatGPT. Engineering implementation: Codex. Final acceptance: founder.
Pinned starting commit: cd510179142826a44fafe1060b5c56108340be49 (draft PR #186).
Delivery: stacked draft PR targeting forge/unified-intelligence-system-master, followed by reconciliation onto main after #186 is approved and merged. Never force-push or modify #186 from this task.

## 1. Mission and constraints

Increase verified engineering outcomes per unit of effort through the existing Forge harness. Audit → Reuse → Optimize → Extend → Evaluate. Complete → Consolidate → Verify → Report. Apply AGENTS.md, CONSTITUTION.md, EVIDENCE.md, EVALUATION.md, CLOSURE.md, the engineering orchestrator and the visual-refinement skill. This specification does not supersede locked policy. Development-only; no Android app changes, APK dependencies, provider calls, telemetry, paid agents, new release workflow, weakened gates, automatic merge, or automatic modification of authoritative policies. Sara evolution, Askesis #185 and long-term Memory Intelligence are out of scope.

## 2. Audited baseline

Read at pinned commit: AGENTS.md, forge/README.md, CONSTITUTION.md, registry.json, forge.cjs, forge.test.cjs, EVIDENCE.md, EVALUATION.md, CLOSURE.md, evidence-manifest.cjs, verification.cjs, validation/UI-device playbooks, and both repository .agents skills.

- Existing registry v1 has six domain skills; path-prefix routes accumulate matches. plan() unconditionally seeds root-audit and broad routes also include it. This can over-recommend a skill for routine work, despite the scope-proportional contract. The orchestrator already says to load root audit only when justified, so distinguish a recommendation from actual invocation; no measured overhead is asserted. Existing tests expect accumulated IDs and safe fallback: preserve coverage and make any changed recommendation semantics explicit.
- Registry validation checks IDs, domains, references, routes and reachability; no explicit dependency graph or versioned context-loading contract in the reviewed implementation. The two .agents skills are explicitly referenced via governance; they must not be silently treated as duplicate domain skills.
- Existing Forge CLI includes graph, history, impact, observatory, AST/symbol indexing, test mapping, compare/evaluate/model-check and evidence-manifest/verify-evidence. Reuse them. Source and lexical candidates are not proof of runtime or coverage.
- Existing evidence manifest checks commit binding, cross-report consistency and digests, supports historical schema 1 and current schema 2. It is not signed provenance. Do not duplicate this integrity layer.
- Existing evaluator scores deterministic exact/set/ordered fixtures with coverage and latency. Existing checkpoint, risk-based reasoning, token economy and visual governance are written contracts. Operationalize these rather than copying prose into new skills.
- Baseline inspection is targeted, not a full Forge execution audit. Codex must verify actual checkout, all relevant implementation entrypoints and tests before changing behavior. Historical green results are not current verification.

## 3. Architecture

One existing Forge CLI and registry remain the authoritative development entrypoint. Extend the smallest compatible modules behind them. Proposed flow:

Task envelope (scope, actual paths, intent, risk, HEAD, available capabilities)
→ authority and existing path routing
→ deterministic skill resolution and dependency validation
→ progressive context plan with evidence-linked reasons
→ existing agent execution under owner authorization
→ existing test-impact/required gate selection
→ commit-bound evidence, checkpoint and outcome
→ offline evaluation and proposed learning changes.

This is an advisory harness, not a competing agent, autonomous runtime, permission broker or model scheduler. No dynamic code execution from skill Markdown. No network by default. Agents remain responsible for interpreting authoritative contracts. Tooling never upgrades an untrusted document into a policy instruction.

## 4. Thirteen domain implementation contracts

| ID | Domain | Reuse and required improvement | Minimum acceptance |
|---|---|---|---|
| 01 | Skill Discovery | Extend registry and plan: task class, actual paths, risk, explicit audit authorization, unknown-scope fallback; deterministic reasons for selection. Separate mandatory authority from advisory playbook. | Routine docs/edit does not imply deep audit; high-risk or explicit audit selects it; unknown/ambiguous paths fail safe; legacy compatibility documented and tested. |
| 02 | Adaptive Skill Loading | Add progressive context manifest (mandatory authority, relevant skill, required reference, optional escalation), deduplicate exact references; defer irrelevant files, not required policy. | Stable ordering, dependency closure, reasons and escalation triggers; critical contract cannot be omitted by budget; unchanged context can be reused only with valid fingerprint. |
| 03 | Context Intelligence | Reuse graph, impact, symbol-index and test-map. Identify actual relevant paths, bounded snippets/references, unresolved edges and changed contracts; keep source retrieval under agent control. | Tests for nested paths, unknown files, changed contract, unresolved symbols and stale evidence; no false call-graph claims. |
| 04 | Reasoning Governance | Operationalize existing Low/Medium/High/Extra High guidance as task-level advisory recommendation with reasons, escalation/de-escalation triggers and owner-selected constraints. | Mechanical vs concurrency/privacy cases; no model switch, paid invocation or invented platform settings; conservative uncertainty handling. |
| 05 | Token Economy | Reuse content fingerprints and context references; record optional measured input/output tokens, context bytes, reads, repeated checks and user interventions; no token guesses presented as telemetry. | Missing metrics remain null/unmeasured; measured and proxy fields distinguished; efficiency cannot remove required context or tests. |
| 06 | Checkpoint Intelligence | Extend EVIDENCE.md checkpoint contract with versioned, task-scoped portable checkpoint and deterministic resume validation. Preserve existing PR/task records. | Detect changed HEAD, dirty changes, stale evidence, changed contracts and task/branch mismatch; no reset/overwrite; resume remaining authorized work or flag conflict. |
| 07 | Evidence Intelligence | Extend existing manifests/test-impact with dependency-aware evidence reuse decision; explicit provenance, environment, command, input/config/tool digests, test type and status. | Invalidate affected evidence on changes, unknown dependencies or environment mismatch; never reuse failed/skipped/pending as pass, never waive required gates or conflate source and runtime. |
| 08 | Multi-Agent Coordination | Task-specific handoff schema, branch/base/head, ownership scope, allowed changes, findings and dependency conflicts; existing Git and PR workflow remains authority. | Detect overlapping scopes or stale base; no shared mutable global checkpoint, lock bypass, background workers, automatic pushes or simulated independent review. |
| 09 | Visual Governance | Integrate existing visual-refinement skill through explicit discovery and authoritative UI contract references. Keep approved reference provenance and source/compile/render/device distinction. | UI risk invokes relevant contract and existing gate; unrelated work does not require a UI redesign or device proof; visual evidence cannot be synthesized. |
| 10 | Engineering Learning | Structured failure records with evidence, root cause, correction, regression and proposed improvement; deduplicate recurring cases. Use existing decisions/evidence ledgers. | Unverified cause stays unknown; no raw private logs; no automatic policy edits. Initial five cases below and negative fixtures. |
| 11 | Recursive Harness Intelligence | Offline propose → evaluate → compare → review → owner-approved apply loop for harness changes, inspired by Harness²; reuse evaluator and mutant testing. | Separate candidate and baseline, holdout and budget, reversible change, rejection when quality/gates regress; no self-certification, self-modifying agent, automatic adoption or imported external runtime. |
| 12 | Engineering Benchmark | Extend existing evaluate workflow with paired engineering task records, comparable environment metadata, quality constraints and optional resource metrics. | Report per-task results, coverage, missingness, repeated samples and paired differences; fixtures and actual-agent outcomes clearly separated; no causal claim from historical quota. |
| 13 | Engineering Skill Compiler | Extend existing registry validation and plan using a bounded declarative schema (see below); one compiled skill/context manifest, no separate orchestrator. | Reject cycles, missing/unsafe references, duplicate IDs, inconsistent version/schema and invalid dependencies; stable output; no network, script execution or policy rewriting. |

## 5. Skill compiler and planner contract

Use current registry as the single canonical domain index. Prefer an additive schema migration with explicit compatibility/version checks; do not change the current v1 schema silently or force every historical artifact to regenerate. Discover the two repository .agents skills through a bounded explicit reference/metadata mechanism; keep their authority distinct from routed domain playbooks. Record any implementation choice about schema and CLI compatibility in DECISIONS.md or equivalent existing decision ledger.

Proposed metadata per skill: id, path, declared version or source digest, role (authority-reference, operational, domain), domains, refs, dependsOn, applicable task/risk conditions. Required policies always come from AGENTS.md and authoritative contracts, not inferred from natural-language skill bodies. Use stable topological ordering, cycle detection, duplicate checking and tracked-repository safe path resolution (including symlink escape checks where files are read). Unknown dependency/authority or malformed schema fails closed with actionable diagnosis. Do not attempt to prove arbitrary natural-language instructions consistent: surface explicit metadata conflicts and contradictory policy candidates for human review.

Plan output must keep existing useful paths, unmatched and skills fields or provide a documented compatible migration. Add schema version, source HEAD/fingerprint, selection reasons, mandatory refs, relevant refs, optional escalation, unresolved scope, recommended verification and limitations. Route matching must be deterministic; preserve safety-oriented fallback and mandatory checks. Root-audit selection should be proportional to actual authorized scope/risk, not blindly removed from all routes. Avoid adding new commands unless existing command extension is unsuitable. Never interpret Markdown as executable code.

## 6. Evidence and checkpoint invariants

Evidence records reference actual source revision, relevant input digests, test/command identity and version, environment, status, artifact reference and existing E0–E7 descriptors. Current required gates execute as mandated. An evidence reuse recommendation is not a replacement for a current required gate. Unknown impact invalidates a reuse recommendation. Different CI merge refs and branch HEADs must be labeled correctly. Historical manifest formats remain verifiable.

Task checkpoints record task ID, owner/agent, branch/base/head, authorized scope, tracked changes, findings, decisions, current evidence, pending/blocked/deferred work and next concrete action. Validate on resume, redact secrets, never reset work or alter another agent's branch. Use existing task-specific docs/PR records; no shared global mutable checkpoint or new database.

## 7. Engineering Learning Ledger — initial cases

Source: founder-supplied Codex progress and closure report for #186, culminating in cd510179. These are reported observations, not independently reproduced by this specification. Codex must inspect relevant commits and test evidence before claiming verification.

| ID | Reported failure | Candidate engineering lesson | Acceptance fixture |
|---|---|---|---|
| EL-001 | Ledger row parser counted rows but failed to insert a status column; regression caught mismatch. | Inspect actual structure and validate transformation postconditions. | Four-column table, malformed rows, missing status; preserve all 35 domain rows; verify schema and count. |
| EL-002 | Stale source assertions expected pre-normalized MCP/Ambient routing. | Trace affected semantic contracts and update assertions only with evidence that intended behavior changed. | Old vs normalized route fixture; positive and negative permission/dispatch paths; mutation must fail. |
| EL-003 | Heavy offline Hermes fixture timed out at 30s under contention; local duration reported 29.4s; ceiling raised to 60s. | Separate timeout budget from behavioral correctness and performance regression. | Record durations, environment and rationale; preserve assertions; flag repeated slowdowns and avoid automatic timeout inflation. |
| EL-004 | Compose CompositionLocal read inside non-composable click callback; source checks passed but Android compile failed. | Framework-aware validation and compile evidence are distinct from source tests. | Candidate compile fixture capturing action in composition vs invalid callback read; actual Android compile required to claim fix. |
| EL-005 | Visible Sara persona prefix interfered with task/MCP/memory/research/local intent classification. | Keep presentation/persona context separate from semantic dispatch; preserve authorization and transcript identity. | Normalized/unnormalized request, provider transcript context and owner dispatch; negative authorization checks. |

Do not recreate product bugs in production. Use isolated fixtures or actual existing regression tests. If a case cannot be reproduced, mark reported-only and retain its limitations. Add new lessons only when meaningful; no per-error SKILL.md churn.

## 8. Benchmark protocol

Baseline A: pinned Forge at cd510179. Candidate B: exact implemented branch commit. Use identical task fixtures, initial repository state, model/version/effort when applicable, available tools, execution limits, environment and evaluation criteria. Pin case-set and config digests. Separate development cases from holdout; EL-001–005 are development examples, not independent holdout. Run deterministic fixtures on both versions, then optional real-agent paired tasks only with explicit budget and execution access; reset to clean independent worktrees and alternate/randomize order where appropriate. Record sample count and variability. No external paid evaluations are authorized by this PR.

Primary quality: task success, expected required skills/refs, correct escalation, policy compliance, regression detection, evidence validity, successful checkpoint recovery and no required-gate omissions. Efficiency: observed context bytes, redundant reads, wall time, calls, commits, human interventions and actual tokens/quota only when available and comparable. Historical #186 quota percentages (96/87/86 reported by founder) are anecdotal, not a controlled baseline. Report missing as unmeasured; never convert bytes to actual token usage. Report per-case deltas and aggregate paired outcomes; do not claim statistical significance without sufficient data.

Acceptance gate: mandatory policies and checks unchanged; all deterministic candidate acceptance fixtures pass; no known safety/quality regression against baseline; demonstrate at least one measurable relevant deterministic improvement (e.g. fewer unnecessary skill recommendations or duplicate refs) without loss of mandatory coverage. If real-agent samples unavailable, report that boundary and do not claim token savings or agent intelligence gains. Preserve baseline artifacts and permit reproducible evaluation. Do not change thresholds after seeing results merely to pass.

## 9. Implementation sequence and handoff

A. Audit existing registry, tests, actual workflows, .agents references, evidence and checkpoint owners; inventory overlap and record baseline command results. Resolve concrete planner/contract mismatch.
B. Implement compatible registry/skill compiler and adaptive plan, context selection and reasoning advice; extend fixtures.
C. Extend evidence reuse, checkpoint, coordination and visual governance using existing owners; negative tests for stale revisions, invalid paths and missing gates.
D. Add learning ledger and paired benchmark fixtures/reports; evaluate candidate vs baseline; propose improvements, no autonomous policy mutation.
E. Consolidate affected tests, run node forge/forge.cjs validate, node --test forge/*.test.cjs and applicable existing required CI/Forge gates. Inspect workflow impact rather than modifying release/cache or running unrelated audits. Document exact HEAD, status, source-vs-runtime evidence, baseline/candidate results, unresolved limitations, changes and merge readiness.

Codex owns implementation. Do not stop at another plan; execute all authorized feasible work and report once only external checks or founder decisions remain. No source changes to #186. Keep both PRs draft; #186 may continue separate verification. After founder approval and #186 merge, reconcile #187 onto main, verify its actual diff and exact-head gates again. No merge without explicit approval.
