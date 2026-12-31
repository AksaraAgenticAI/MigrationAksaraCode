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
| 0 | Repository recovery / baseline | Implemented (this ledger) |
| 1 | Remove Video, Office, Learning, World | In progress |
| 2 | Engineering agents, skills, Replica | In progress |
| 3 | Comprehensive audit + verified fixes | In progress |
| 4 | Global colour & appearance | In progress |
| 5 | Unified Header | In progress |
| 6 | Open Source Journal in Core | In progress |
| 7 | Unified Scroll Edge Effect | In progress |
| 8 | Shared Brain & runtime awareness | In progress |
| 9 | Verification & release governance | In progress |

Evidence levels follow `forge/EVIDENCE.md`. Implemented, partially
implemented, automated tests passed, physical-device verified, blocked and
not implemented are reported separately. Green CI alone is not production
readiness, and physical-device verification is never claimed without
device evidence.
