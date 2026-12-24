# Aksara Linux · Cortex Engine — V1–V7 QA

Baseline `main` stays unchanged. One persistent `development` branch. Upstream Cortex 1.29.1 (Apache-2.0), tag v1.29.1 at 8f0c2c9408738c95c31bb5fcf73a4d419f15b054, uses **Ubuntu 26.04** (not 24.04). Native glibc compatibility, no PRoot; Android 35 QA. Upstream source and release attestation must match the pinned commit; upstream SHA256SUMS verifies the APK before extracting its ARM64 runtime/assets. The upstream license is included in the preview APK; full Ubuntu component/source obligations and final distribution review are outstanding.

- V1: pinned upstream and isolated branch/QA workflow.
- V2: red/black/gold UI, real Termux renderer, command bar and quick access.
- V3: Cortex runner and native bootstrap code, actual shell probe required before Ready.
- V4: base rootfs bundled; explicit setuju, progress and retry. No claim of resumable network delivery: base is in the APK.
- V5: SAF import/export selected files, private home. No MANAGE_EXTERNAL_STORAGE.
- V6: explicit gh browser device flow commands, Git and SSH via packages. No tokens embedded or sent to AI.
- V7: APT toolkit install command; packages are not claimed installed until Doctor reports them. Not all packages are preinstalled.

QA: open Main Chat and verify Adaptive AI, swipe to terminal, type setuju, verify /etc/os-release and uname -m, run Doctor, install packages, test GitHub device login, clone a test repo, storage import/export, Python/Node/FFmpeg/GCC, Ctrl+C and exit/restart. Verify target SDK, app signing, no PRoot and real runtime on owner device. This is not a production release. Existing Kali/agent paths remain legacy; do not enable or advertise Cortex agent execution. No V8–V10 migration yet. Terminal processes share the Aksara app sandbox; do not run untrusted scripts.

## Termux-style GitHub workstation regression

Cortex keeps its private Ubuntu HOME as the Termux-style \`~\`; it must not pretend
that HOME itself is a Git repository. Bootstrap the persistent \`~/bin\`,
\`~/projects\`, \`~/tmp\` and \`~/storage\` directories without replacing existing
user content. When Android shared-storage access is granted, expose the usual
\`~/storage/shared\` and category links.

The GitHub CLI browser command must be the guest path
\`/usr/local/bin/aksara-browser\`, not the Android host path under
\`/data/data/.../files/cortex\`. The bridge queues only HTTP(S) URLs for explicit
Android confirmation. QA: open GitHub, select **Open Projects Folder**, run
\`gh repo clone OWNER/REPOSITORY\`, enter the cloned directory, then run
\`git status\`; verify \`gh auth login --web --git-protocol https\` opens the
device-flow confirmation without a host-path permission error. **Trust Current
Repository** must explain how to clone when the shell is not inside a repository,
rather than returning an opaque exit 1.
