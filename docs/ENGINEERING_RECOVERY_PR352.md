# PR #352 — Source Check and engineering infrastructure recovery audit

Audit snapshot: 2027-01-01, PR head `507d6b2d6b61e427f8461a888557f984a5db7fc9`,
base `5cdd3401ec6993c3894630f718f80d020f1857d9`. Source-run
[53081643937](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/53081643937)
tested the temporary GitHub PR merge ref `ee4523fa5c05c6619d461ec084b0d4cb499d48b1`
over that base. This is historical evidence for that snapshot, not a claim
that a subsequent commit or physical device is verified.

## Why Source Check was red

Actual job logs, not commit messages alone:

| PR snapshot | Actions run | Failing gate and mechanism |
| --- | --- | --- |
| `e9b1606` | 53064190539 | Root Node test inventory mismatch: tracked Stage 4 and Stage 5 suites were not in the explicit CI list. Existing tests were subsequently folded into scheduled files, rather than omitted. |
| `e1de674` | 53070114214 | The Shared Brain Dashboard section exceeded the existing 1,300-character bound (1,314), and two Dashboard footer source assertions still expected an obsolete button call. |
| `4bd3c88` | 53070937413 | Brain knowledge contract no longer named the removed Aksara HUB explicitly. |
| `f41eea5` | 53079105238 | The Forge canonical-persistence guard expected the old archive-save expression after the permanent chat change; later repair scopes the assertion to session deletion and tests three invalid mutations (early save, omitted summary save, wrong snapshot). |
| `3e719e2` | 53080427020 | Gateway test detected Android-generated Brain text differing from its canonical contract (byte-level equality, not merely equal parsed JSON). The generator now canonicalizes its input and checks both generated copies plus retrieval fixtures. |
| `507d6b2` | 53081643937 | Source Check passed: all 62 tracked root Node suite files scheduled exactly once; 647/653 executed test results passed, six reported skipped, zero failed; Forge 64/64; gateway 439/439. Full Kotlin PSI, mutation, symbol-index and evidence verification stages passed. |

The preceding Muse handover records an additional verified historical
Android/SBOM failure: corrupt upstream NewPipe patch hunk counts. That
patch was regenerated instead of weakening preparation. At `507d6b2`,
SBOM, Cortex preflight, Android debug/release builds and native engines
passed; only emulator suites 1 and 3 and the resulting aggregate failed.
Device recovery and newer product changes are tracked separately.

## Why Source Check took longer

The main branch baseline push
[52989463324](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/52989463324)
source job started at 15:20:14 UTC on 2026-12-31 and completed gateway tests
at 15:21:48 (~94 s). The PR source job started at 03:22:36 UTC on 2027-01-01
and completed gateway tests at 03:25:39 (~183 s). The PR activates the
pre-existing full Forge audit because files under `forge/` changed, whereas
the baseline main push skips that PR-only stage. Estimated wall time from
the logged transitions: full repository report/setup of Java ~4 s; Kotlin
PSI Gradle execution ~42 s; classpath/bytecode/type selftests plus targeted
real mutations ~26 s; uploads/indexing/mapping ~4 s. Ordinary source batch
times were comparable: the principal root test batch 11.33→11.82 s, Cortex
workstation suite 24.70→25.89 s, gateway 18.20→18.70 s. The
`.github/workflows` Git tree is identical in the two revisions
(`f95be5da30cf9b96bdb712eea9307395d05e3ab5`). This is expected additional
evidence, not a demonstrated duplicate-validation regression.

Keep the full audit. To avoid failed pushes, run the existing source inventory
assertion before pushing a new test file; either schedule it through an
authorized workflow edit or use the existing relevant scheduled suite.
Run the current Forge and Brain checks, applicable source tests and gateway
suite together before consolidating related commits. Do not omit the actual
gateway byte-equality check just because the generator check passed earlier.

## Skills, agents and reference integrity

No tracked Muse-specific executable configuration or runtime agent
registration was found. The 10 roles are documented boundaries, not ten
provisioned agents. The three added engineering skills are repository
guidance; the 11 Replica skills and their MIT attribution, pinned
`77c9436fb3d18c3d58169efb8caf4fe906b0dc51`, remain engineering-only
references. Automated discovery in Muse.ai is unverified.

The added exact routes selected existing playbooks but failed to include the
actual selected engineering skill in Forge's `relevant`, `sources`,
`changedContracts` and checkpoint fingerprint. This differed from the
Replica implementation and could reuse a checkpoint without the current
instruction. The narrow fix includes only explicitly selected, tracked,
matched operational skills as fingerprinted optional references, never as
authority. The added regression tests enforce source digest, altered-content
invalidation, exact route safety, and that ordinary tasks do not load all
three. Also restore the pre-PR executable bit on `forge/visual-ci.sh`,
lost in the snapshot transport (the existing CI invokes it with Bash, so this
was not the cause of the observed device reds).

Local validation in the isolated checkout: all 65 Forge Node tests passed,
14 Replica Python tests passed, Forge registry validation passed, canonical
Brain check for the audit head passed, and `bash -n forge/visual-ci.sh` passed.
No runtime/UI or code-generation changes are made by this repair.

## Permission-blocked workflow changes

The four proposed workflow diffs in the historical handover appendix still
apply cleanly to the audited remote tree (`git apply --check` only; nothing
applied). They are not currently published. The previous 403 is a GitHub App
permission boundary, not authorization to try another write path.

- `android-sbom.yml`: SEC-01 remains unresolved; PR build code runs in a
  job with `contents: write` and persisted checkout credentials. The
  proposed split puts build execution in a read-only job and publishes two
  allowlisted assets in a separate write job. Before approval, review both
  artifact paths and destination paths, including symlink ancestors,
  protected refs, exact head guard and trust-of-artifact boundaries. Green
  SBOM alone does not close this security finding.
- `android-source-check.yml` and `native-engines.yml`: explicit pinned
  prepare steps proposed, with all five integrated modules required for the
  Gradle setup marker checks. No observed latest failure requires them.
- `voice-model-evaluation.yml`: wheel-only, no-cache and pip-version-check
  flags proposed; hash-locked artifacts remain unimplemented.

Owner or repository admin must grant legitimate workflow permission or apply
and review the exact patch through an authorized channel. The historical
handover's temporary SBOM-disable suggestion is superseded: **keep the SBOM
gate enabled**. Do not use elevated tokens, disable tests, merge or deploy to
remove a blocker.

### Device evidence contract follow-up (2027-01-01, 12:43 MYT)

Exact candidate `aa50f32dbed8ae4b9fbab51cfc3b8090a60129c8` (Android run 53086673231) passed Source Check, Forge, native engines, Debug, Release, capture and suites 1 and 2. All 12 instrumented classes in suite 3 passed, including cold automatic ink restart and AdaptiveProvidersUiTest. Its final evidence packaging failed with FileNotFoundError for the retired `andromeda-music-swatch-restart.png`; the renderer now emits `automatic-ink-restart` and `automatic-ink-restart-icon`, as the owner-approved colours migration requires.

The manifest now checks the exact 46 current probe receipts and rejects obsolete names or significant blue ink in automatic restart probes, requiring the same measured contrast on every phase (4.5:1 text / 3:1 icons). The fixture independently derives all nine phases from the Android producer and rejects wrong phase, colour and contrast. Replaying the actual nonexpired CI suite-3 artifact 18381127523 with the corrected verifier succeeded: 46 foreground probes, 33 dashboard captures, Editor caption contrast, all ten cold restart probes recorded zero blue glyph pixels. No instrumentation, optical or source gate was disabled. Fresh CI on the corrective head remains mandatory; emulator evidence does not substitute for owner physical validation.
