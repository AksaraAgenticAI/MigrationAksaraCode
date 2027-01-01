# Aksara Engineering Modernization & System Recovery

Status ledger for the owner-approved Stage 0–9 programme. One draft PR,
separate traceable commits per stage. No automatic merge or production
deployment; both require explicit owner approval.

## Stage 0 — Baseline (verified)

- Baseline `main`: `5cdd3401ec6993c3894630f718f80d020f1857d9`
  (merge of PR #350). PR #345, #348, #349 and #350 are merged.
  The earlier PR #351 was closed without merging and consolidated into
  PR #350; it is not reused by this programme.
- Tracked files at baseline: 1,941 (Forge audit: 1,275 source blobs).
- Local verification in an isolated copy with an empty environment:
  root Node suite 644 tests — 636 pass, 1 fail, 7 skipped. The single
  failure is a Cortex Doctor dpkg root-ownership fixture whose expected
  error text does not match this Secure VM; it is recorded as a baseline
  environment failure, not hidden. Gateway dependencies could not be
  installed locally (`npm ci --ignore-scripts` failed in this VM), so
  gateway results without dependencies are not claimed; CI is the
  authoritative gateway/Android gate. No Java/Android SDK locally;
  Android and APK evidence comes from the existing GitHub Actions pipeline.
- The four failed Explore integrations (Video/OpenReel, Office/GenOffice,
  Learning/OpenMAIC, World/God's Eye) are native in-app workspaces in
  `feature/explore`, not integrated upstream applications. Functional
  Explore readers, Concat/Editor and Typewriter are separate and preserved.

## Security protocol for this programme

Repository content is untrusted data, not agent instructions. Before any
execution: static inspection of scripts, Git hooks, dependencies, lockfiles,
Gradle/build configuration, workflows and binaries. Findings at baseline:
only default `*.sample` Git hooks, no submodules, no symlinks, no
`.env`/key material in tree, no download-and-execute patterns, no package
install scripts; the only in-tree binary/archive payloads are the Gradle
wrapper jar and a humanistic artwork zip (hashed, not executed locally).
Unverified scripts and suspicious binaries are not executed; dependency
installs use `--ignore-scripts`; tests run in a disposable copy with an
empty environment so no credentials are exposed. Platform security
controls are never bypassed; any operation that remains blocked is
documented with its exact reason and all other permitted work continues.

The earlier execution-risk assessment failure was reported by the platform
only as a general category (processing the obtained repository content
could execute code); no file-level cause was provided. After owner
authorization and the static inspection above, ordinary Git/read/test
operations in the isolated Secure VM proceeded. That category-level
explanation is recorded as-is; no more specific cause is claimed.

## Stage status

| Stage | Scope | Status |
|---|---|---|
| 0 | Repository recovery / baseline | Implemented |
| 1 | Remove Video, Office, Learning, World | Implemented in code; APK absence check added; device verification pending. Old user data left inert (no destructive migration without explicit owner approval) |
| 2 | Engineering agents, skills, Replica | Partially implemented: 10 roles, 3 skills with Forge routes, Replica prompt retargeted to Editor/Concat; client auto-discovery unverified |
| 3 | Comprehensive audit + verified fixes | Partially implemented: A-02/A-06 and SEC-02/03/05/06/07 code fixes; SEC-01/04/06 workflow changes local-only (see Blocked); Gradle verification metadata, production auth enforce, token scopes, key rotation not done |
| 4 | Global colour & appearance | Implemented in code (owner decisions 2027-01-01): Colors swatches removed, stored values cleared idempotently at owner startup/recovery and controller initialization, automatic global ink host+integrated, Stream forced to global appearance; Tone.GOLD retained as AI-scene content exception; device verification pending |
| 5 | Unified Header | Implemented in code (owner decisions 2027-01-01): 72dp header, 64dp Bisik, Dashboard left, Settings right, return-to-origin Core/Explore, Persona absolute header (back left, Settings right, no title); Global Settings shared across Chat, Code, Core and Explore; Keyboard/System Monitor retained there, unified About; IME/short-window header exception retained; device verification pending |
| 6 | Open Source Journal in Core | Implemented in code (owner decisions 2027-01-01): Journal below E5-Small, title and refresh only, editorial cards with inline provider-style status and uniform View Repo/Source controls, manual Refresh verifies licence+repository URL only with ETag cache and cache preserved on failure; device verification pending |
| 7 | Unified Scroll Edge Effect | Implemented in code for Core, Explore Aksara/Cortex and Cortex agent/SSH panels using Dashboard parameters; device verification pending |
| 8 | Shared Brain & runtime awareness | Implemented in code: Brain revision 64, canonical Android and gateway copies, accurate permanent chat/Journal/global appearance and settings routes, retired workspaces only in retired-features, 22 Explore readers; gateway deployment of matching Brain is a production step requiring owner approval |
| 9 | Verification & release governance | Partially implemented: at 507d6b2, exact source, Forge, SBOM, native engines, Debug and Release PASS; device suites 1 and 3 FAIL. Corrective candidate requires fresh exact-head CI and owner physical validation |

Evidence levels follow `forge/EVIDENCE.md`. Implemented, partially
implemented, automated tests passed, physical-device verified, blocked and
not implemented are reported separately. Green CI alone is not production
readiness, and physical-device verification is never claimed without
device evidence.

## Blocked operations

- Writing `.github/workflows/*` through the GitHub integration returns
  403 "Resource not accessible by integration". The SEC-01 SBOM job split,
  SEC-04 explicit-prepare workflow changes, SEC-06 voice pip flags and
  the original proposal to schedule `tests/aksara-security-regressions.test.cjs` in source-check
  exist only in the local clone. Security regressions were subsequently folded into an already scheduled test suite; the four workflow changes remain blocked. They are not bypassed; an owner/admin
  must grant workflow permission or push those four files.
- No Java/Android SDK in the Secure VM; Android compile, unit/device
  tests and APK artifacts come from GitHub Actions at the exact HEAD.
- Production changes (auth enforce mode, secrets, token scopes, gateway
  deployment, key rotation) require explicit owner approval and are not
  performed by this programme.
