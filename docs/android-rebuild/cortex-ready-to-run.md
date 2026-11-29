# Cortex Ready to Run — integration acceptance

Combined PRs #9, #10, #11. Ubuntu's existing one-time consent and real shell verification remain. Agent Install & Verify is a single explicit action; the existing install lock checks missing official Ubuntu tools, installs only missing dependencies, and runs bounded real version checks before continuing. Existing checkpoints and profile credentials are retained. If a provider is needed, use Configure Provider or the official wizard directly in the agent tab. Antigravity remains an experimental opt-in; consumer plan terms prohibit third-party integration. Provider inference is not implied by installation. New agent tasks are never replayed automatically. Hermes approval policy remains the operator's explicit choice.

## Gates
- Source and host contracts, full Android assemble and JVM tests on integration branch. Do not skip tests.
- On-device: fresh Ubuntu, existing Ubuntu, cold restart, agent install, interrupted install resume, shell and native launcher parity, free OpenCode model discovery, Hermes provider login, AKSARA_OK, tool calls, exact prime output, actual MP4 via ffprobe, artifact storage, session restoration, switching provider and optional OAuth. Check native /agent device prompts from PR #9.
- Verify storage and signing before claiming in-place APK upgrade. A preview package with commit-specific suffix may need reinstall; stable signing is governed by existing CI settings.

Known limitations: no remote model or OAuth success is guaranteed; actual Cortex ARM64 shell and inference require a physical device. No automatic billing, account creation, OAuth consent, blanket approval or destructive gateway restart. Python optional dependencies use explicit isolated project environments. The main session path normalization patch is not yet a device-proven permission fix.
