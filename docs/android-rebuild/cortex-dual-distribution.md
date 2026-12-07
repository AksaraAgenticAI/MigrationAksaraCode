# Dual Cortex distribution

Basic and Full are the same app and version. The only delivery difference is the sealed workstation archive. Basic downloads it after the existing SETUJU prompt, with an APK-pinned SHA-256 and size; Full extracts its bundled archive. Both keep the Cortex runner, PTY, developer overlay, repair assets and all other features. No new destination or controls.

CI builds the workstation once, reuses the existing verified cache, builds both APKs under the same application ID and signing identity, verifies package and certificate parity and compares archive content excluding signing metadata and the delivery descriptor/archive. A QA release is published only after both APKs and the matching archive are uploaded. Branch QA artifacts do not have a downloadable public archive until the corresponding release is published. The GitHub release asset limit is enforced; exceeding it fails publication instead of silently producing a broken download.

Existing healthy installations are not extracted again. New installs use the upstream Cortex extractor; interrupted downloads retain a checksum-keyed partial file for retry. A pending-install marker prevents extraction over an unrelated incomplete rootfs; recovery of an older damaged rootfs requires backup. This is not a new filesystem transaction or a promise of crash-proof extraction. User workspace data must be verified on a physical device.

Both editions remain QA builds until the physical tests and distribution license review are completed. Persistent upgrades across different builds require the existing configured Cortex signing key; without it, both APKs share the run-specific QA signing identity but are not an upgrade path across runs.
