# Evidence and closure
E0 hypothesis; E1 documented; E2 source verified; E3 automated test executed; E4 integration test executed; E5 relevant runtime executed; E6 relevant physical device or production verified; E7 independently reproduced. These levels are descriptors of evidence, not guarantees; state evidence per claim and test type. E7 requires separate reviewer/environment or reproduction evidence, not the implementing agent relabeling its own output.

## Finding record
- ID, severity (critical/high/medium/low or candidate), status (open/mitigated/verified/deferred/rejected), baseline commit.
- Observed behavior, expected contract, exact source path/line or run reference, root cause and affected call/data/lifecycle chain.
- Alternative hypotheses, counterexample, risk/compatibility and proposed test.
- Repair commit, test command and result, exact environment, artifacts/checksum when relevant, remaining uncertainty and owner decision if needed.
- No closure based solely on code existence; new regression protection when practical.

## Checkpoint / PR
Record task, base/head, scope, canonical contracts, skills, findings, decisions, tests executed and not executed, evidence levels, remaining work and next concrete action. Keep this in PR description or a task-specific document; no shared mutable checkpoint that agents overwrite. Preserve privacy and strip secrets. Record explicit approved exceptions with scope, rationale and review date. No synthetic performance or intelligence scores. Distinguish actual, simulated and unavailable measurements.

## Risk-based execution
Run mandatory existing gates unmodified; suggested routing can add tests but never skip required ones. Use stable fixtures, pin inputs, separate holdout data, measure noise and use a representative environment. Device QA and external provider/model evaluations remain separate. Review the patch against the root cause and test failure modes before marking ready.
