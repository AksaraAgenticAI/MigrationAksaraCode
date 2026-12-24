# CI pipeline

How the repository builds, checks and releases Aksara. Signing and the owner's release steps are in [Release signing](RELEASE_SIGNING.md).

## Ownership

- **Workstation** builds and verifies the ARM64 workstation payload.
- **Cortex** consumes that payload, compiles the release APK, runs JVM tests and verifies the package. It never sees a signing secret.
- **Release** signs, checks the signed file again and publishes. It runs only on `main`.

| Workflow | Runs on | Purpose |
|---|---|---|
| `aksara-cortex-preview.yml` | push to `main`, manual | Workstation, Cortex, Release. Never rename it: its run number is part of the version code |
| `android-source-check.yml` | push, pull request, manual | Source contracts, gateway and Forge tests, workflow lint, UI audit, and Android compile, JVM tests and package checks |
| `cortex-hermes-preflight.yml` | pull request | Cortex and Hermes host contract |
| `mcp-public-runtime.yml` | pull request, manual | Public MCP runtime contract |
| `android-sbom.yml` | pull request, manual | Dependency inventory |
| `voice-model-evaluation.yml` | pull request, manual | Voice model evaluation |
| `p2-native-arm64.yml` | manual | Native runtime checks on ARM64 |
| `workstation-reproducibility.yml` | manual | Independent cold build of the workstation |

`main` requires `source-check` and `android-compile`. The second one only collects results: `android-debug` compiles and
runs the JVM tests, `android-release` packages the release and runs the upgrade check, and `android-device` runs the
captures and the interaction suites on two emulators. They run side by side.

## Things worth knowing

- **Workstation cache.** The key is a hash of the recipe inputs, and a hit is verified with checksums and smoke markers. An exact hit that fails verification cannot be overwritten under the same key: keep the failure evidence, then change the cache namespace.
- **Build caches.** A pull request writes its own Gradle cache, readable by that pull request only; the first run of a new one is slower. The native Rust builds are saved right after the build, so a later failing check does not discard them.
- **Gateway probe.** The live readiness probe in the Cortex job is diagnostic. The release check that compares the deployed gateway's identity revision is a gate, so the gateway has to be deployed before a release that raises the revision.
- **Pinned upstream sources.** Hermes preflight retries transient HTTP errors and falls back to the authenticated GitHub API for the same pinned commit. An HTTP 429 there is an external limit, not a regression.
- **Actions** are referenced by version tag and updated by Dependabot. Pinning them by commit is a separate hardening decision.
- **Branch evidence.** A run on another commit, a source-only success or a skipped job is not evidence for the merged result.
