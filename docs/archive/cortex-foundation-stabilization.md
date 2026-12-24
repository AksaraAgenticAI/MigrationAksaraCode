# Cortex Foundation stabilization QA

This commit keeps development isolated from main. Ubuntu's patched glibc and GNU coreutils must remain held; use individual compilers instead of build-essential. The Storage permission is optional special access, not a bypass of Android sandbox/SELinux. The browser queue is foreground-only and confirmation-based. Git trust is per explicitly selected repository; never use safe.directory=*.

Device acceptance checklist:
- Grant all files access, confirm Main Chat remains available after declining.
- Run aksara-doctor, check C compilation, Python/Node subprocesses, Go and FFmpeg.
- Test GitHub API, shell credential helper and authenticated git ls-remote; test push only with an approved test target.
- Test xdg-open https://github.com/login/device from shell, and gh browser launch separately.
- Verify storage list, import/export, and shared Download access.
- Test keyboard Enter, terminal swipe/session recovery and Main Chat/Adaptive AI.
- Go SIGSYS and Go-based direct subprocess restrictions are not yet fixed or certified by this change; the pinned upstream hook needs device investigation. Do not disable Android seccomp or claim Agentic readiness.
- QA package IDs are SHA-scoped; data and permissions do not transfer automatically. Keep prior working APK until QA passes.
