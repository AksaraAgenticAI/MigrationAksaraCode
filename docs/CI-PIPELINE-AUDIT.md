# CI pipeline

How the repository builds, checks and releases Aksara. Signing and the owner's release steps are in [Release signing](RELEASE_SIGNING.md).

## Ownership

- **Workstation** builds and verifies the ARM64 workstation payload.
- **Cortex** consumes that payload, compiles the release APK, runs JVM tests and verifies the package. It never sees a signing secret.
- **Release** signs, checks the signed file again and publishes. It runs only on `main`.

| Workflow | Runs on | Purpose |
|---|---|---|
| `aksara-cortex-preview.yml` | manual | Workstation, Cortex, Release. Never rename it: its run number is part of the version code |
| `android-source-check.yml` | push, pull request, manual | Source contracts, gateway and Forge tests, workflow lint, UI audit, and Android compile, JVM tests and package checks |
| `native-engines.yml` | called by the two above | The Editor engine and Sherpa: kept while their inputs stay the same, built otherwise |
| `cortex-hermes-preflight.yml` | pull request | Cortex and Hermes host contract |
| `mcp-public-runtime.yml` | pull request, manual | Public MCP runtime contract |
| `android-sbom.yml` | pull request, manual | Dependency inventory |
| `voice-model-evaluation.yml` | pull request, manual | Voice model evaluation |
| `p2-native-arm64.yml` | manual | Native runtime checks on ARM64 |
| `workstation-reproducibility.yml` | manual | Independent cold build of the workstation |

`main` requires `source-check` and `android-compile`. The second one only collects results: `android-debug` compiles and
runs the JVM tests, `android-release` packages the release and runs the upgrade check, and `android-device` runs the
captures and the interaction suites on four emulators. They run side by side. A push to `main` runs the first two as well,
which writes the build cache that every pull request starts from.

## Things worth knowing

- **Workstation cache.** The key is a hash of the recipe inputs, and a hit is verified with checksums and smoke markers. An exact hit that fails verification cannot be overwritten under the same key: keep the failure evidence, then change the cache namespace.
- **Build caches.** GitHub keeps 10 GB per repository and evicts the oldest entries. Only `main` writes the Gradle cache, and every pull request reads it. A copy per pull request used to push the others out within minutes.
- **Native engines.** The Editor engine (Rust, FFmpeg) and Sherpa are workflow artifacts named after a hash of their inputs, kept for 90 days. `ci/native_engines.py` checks where a build came from and every file in it. A run on `main`, and so every release, accepts only what `main` built itself.
- **Workstation inputs.** Only files that end up in the Ubuntu image rebuild it. The application installs its other Cortex scripts itself.
- **Gateway probe.** The live readiness probe in the Cortex job is diagnostic. The release check that compares the deployed gateway's identity revision is a gate, so the gateway has to be deployed before a release that raises the revision.
- **Pinned upstream sources.** Hermes preflight retries transient HTTP errors and falls back to the authenticated GitHub API for the same pinned commit. An HTTP 429 there is an external limit, not a regression.
- **Actions** are referenced by version tag and updated by Dependabot. Pinning them by commit is a separate hardening decision.
- **Branch evidence.** A run on another commit, a source-only success or a skipped job is not evidence for the merged result.
