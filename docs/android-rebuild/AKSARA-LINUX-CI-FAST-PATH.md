# Aksara Linux CI fast path

- Same ARM64 packages, official signed Kali repositories, PRoot source pins and ABI/TLS verification; no APK rootfs embedding.
- Early Android preview unit tests before expensive Linux provisioning. Final APK build and tests remain mandatory.
- Exact PRoot cache includes script and validator hashes and NDK/API revision. Exact Kali cache includes all provisioning scripts, validator, branding scripts, and UTC ISO week. No broad restore keys. Cache entries contain no API keys. Cache saves immediately after successful verification; corrupt restores fail closed.
- Every cache hit is checked with SHA-256 and the archive is scanned again; manifest is regenerated for the new release tag, so prior APKs retain immutable payload URLs. Release still uploads a matching payload for each APK. Cache miss or new week provisions fresh signed packages. Dispatch refresh creates a separate fresh cache entry; next ordinary push uses the normal weekly key.
- Parallel pigz level 6 with gzip level 6 fallback, preserving gzip format. Compression ratio may differ. Native ARM runner not enabled because current NDK tooling is x86-host and availability has not been verified. Scheduled refresh occurs on the next build in a new week, not a cron on the preview branch. First build is cold; warm timings must be measured. All verification stays enabled.
