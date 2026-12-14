# Single online Cortex distribution

Owner direction (2026-12-14): publish only Basic APK, using the existing online installer to deliver the complete Ubuntu ARM64 workstation. Basic describes delivery, not capabilities. The Full offline APK is retired for new releases. Existing signed installations and historical release assets are not deleted. The internal full-workstation manifest identifier remains a payload schema, not a second app edition.

CI builds the workstation once, uses the existing verified cache, pins the exact SHA-256 and length in the APK manifest, and publishes the APK only after verifying the corresponding payload and release asset set. Preserve signing identity, user files, installed runtimes, resume and interrupted-install recovery. The compressed workstation build budget is 2,100,000,000 bytes, below the GitHub release per-asset ceiling of 2,147,483,648 bytes. The GitHub release per-asset limit remains a real constraint; if exceeded, design and verify authenticated segmented delivery before publishing. Do not reduce essential workstation functionality solely to meet APK size.

## Terminal readiness scope

Anticipate actual developer, IT support, system administration and authorized security lab workflows. Inventory before adding tools. Prioritize secure archive and package extraction, SSH/SFTP, Git, build and language tools, network diagnosis, text processing, debugging, permissions and predictable child execution. Test real workloads, not only PATH lookup. Audit standard user journeys from clean setup to project execution and recoverable updates. Label Android kernel, sandbox, ptrace, raw socket and daemon restrictions accurately; never bypass Android security or start listeners implicitly.

Physical evidence: GNU tar 1.35+dfsg-4ubuntu0.4 fails nested extraction and openat2 returns ENOSYS 38. Existing healthy installs require a supported update/migration path for any repaired runtime binaries, without deleting HOME or project files. Validate the upstream secure fallback, preserve CVE protections, and prove archive/package roundtrips before SSH localhost and remote tests. The new single distribution is not proof of runtime compatibility.

New release APKs require the existing signing and publication gates. Physical-device verification and distribution-license review remain pending. Legacy local build and verification support are retained for compatibility until separately reconciled; the release workflow has no Full build option.

## Build #673 hotfix
APT exit 100: Ubuntu tar build dependencies request replacement of coreutils-from-gnu by coreutils-from-uutils. Compile the reviewed tar source in a separate CI-only disposable chroot from the same signed snapshot and development overlay. Inspect the dependency plan, permit only the observed removal inside the builder, transfer only the verified ARM64 tar package, keep the runtime --no-remove policy, check GNU Coreutils and held libc versions after installation and run the existing ENOSYS extraction/security workload. No new APK edition or runtime privilege. Actual cold build and device verification pending.
