# Aksara AI repository CI audit

Audit baseline: `main` at `f91e92404f18c83fe1f9f4842bbc60b2f530438d` (2026-12-02).

## Intended build ownership

- **Workstation**: build and verify the ARM64 workstation payload.
- **Cortex**: consume the payload, compile the Android APK, run JVM tests, verify APK contents and signing, and publish a run-bound artifact.
- **Kali Linux**: retain the in-app runtime and its payload workflow for explicit manual maintenance only. It must not run automatically on normal pushes or own the main APK pipeline.

## Findings

1. The repository's branches were unprotected and the repository had no rulesets at audit time. This cannot be enforced by workflow YAML alone. Configure a `main` ruleset in GitHub Settings with pull requests required, force-push/deletion blocked, and required checks `Android Source Checks / source-check` and `Android Source Checks / android-compile`.
2. Before this audit branch, pull requests ran source tests but had no Android compile job. A source-only green result therefore did not prove that Kotlin/Gradle could assemble the app. The PR workflow now adds a no-emulator Android compile and JVM test job.
3. The main Cortex workflow performed the expensive ARM64 Workstation job on every manual dispatch, even when its Cortex job would be skipped. Manual dispatches are now limited to main, development, and `fix/cortex-*` for that job.
4. Workflow linting exposed four existing ShellCheck findings in Cortex/Kali validation blocks. The unsafe checksum glob and negated test commands have been rewritten explicitly; actionlint is being used to verify the complete workflow set.
5. The Workstation cache is validated with checksums and smoke markers. One edge case remains: an exact cache hit that fails validation cannot be overwritten under the same immutable cache key. If this occurs, bump the cache namespace/key version after preserving the failure evidence.
6. The Cortex QA artifact is produced after APK content, payload digest, package metadata, and APK signature checks. The separate GitHub QA pre-release job is currently restricted to `development` and `fix/cortex-hermes-toolset-contract`; a main push does not create a GitHub Release. This is recorded as current behavior, not silently changed into a public release.
7. The live Native Gateway readiness probe in the Cortex job is explicitly non-blocking (`continue-on-error: true`). It is diagnostic only and must not be described as a hard release gate.
8. Several dedicated-gateway workflows are migration/preflight utilities, not part of the normal Android release path. Keep them manual or restricted to their migration branch; their live acceptance tests call production endpoints and can consume provider quota. The production-facing gateway acceptance workflows now share one concurrency group so manual probes cannot overlap.
9. Third-party GitHub Actions are currently referenced by version tags (for example `@v4`). Dependabot is now configured to surface GitHub Actions, Gradle, and gateway npm dependency updates. SHA pinning remains a separate security-hardening decision because it requires verifying each upstream action commit and maintaining those pins.

## Workflow inventory

- `aksara-cortex-preview.yml`: primary Workstation → Cortex APK QA pipeline.
- `aksara-kali-on-demand.yml`: manual Kali payload maintenance; not the main APK pipeline.
- `android-source-check.yml`: fast source, contract, gateway regression, workflow lint, and PR Android compile/JVM checks.
- `cortex-hermes-preflight.yml`: focused Cortex/Hermes host-contract checks.
- `dedicated-gateway-*.yml`: migration-specific gateway import and live acceptance utilities.
- `official-skills-audit.yml`: licensing and generated skill-bundle validation.

## Recent CI evidence inspected

- Cortex run `#320` on main: Workstation job was still running at audit time; no successful APK/release claim is made.
- Android Source Checks `#409` on main: passed.
- Android Source Checks `#410` for an open PR: passed.
- Previous source-check failure `#403`: provider test regressions included an undefined `shouldRetryZaiHealth` symbol; a later source-check run `#407` passed.
- Hermes preflight run `#251`: failed while fetching the pinned upstream source after repeated HTTP 429 responses. This is an external rate-limit failure, not proof of an application regression. The preflight now retries transient HTTP failures and falls back to the authenticated GitHub Contents API for the exact same pinned commit.
- Cortex run `#318`: Workstation smoke failed because the expected `aria2` executable was missing. The one-line correction exists in open PR #49; run `#319` on that PR branch passed all three jobs. It is not yet part of the audited main commit.

## Remaining manual repository settings

The connected GitHub operations available during this audit can read branch protection/rulesets but cannot create or update them. An owner must enable the main ruleset and required status checks in repository settings. Do not claim branch protection is active until GitHub reports it as enabled.
