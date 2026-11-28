# Aksara Autonomous Core V5 — Android
Autonomous execution requires an explicit /agent prefix at the beginning of a user message.
Normal chat never enters Autonomous Core. Existing /agent native: read-only diagnostics remain unchanged.
Legacy /autonomous commands return a migration hint without execution.
A bare /agent or unsupported objective returns local help without running a task.
Commands with attachments or disabled Native Core are rejected locally.

## Commands
- /agent buat video promosi Aksara AI 20 saat 1080p (local fixed template)
- /agent buat PDF tentang Aksara AI
- /agent buat dokumen Word tentang Aksara
- /agent report: Rancangan ujian Android
- /agent buat skrip Python untuk animasi (source only; never executed)
- /agent buatkan fail mengenai seni bina Aksara (typed model classification)
- /agent guna Hermes untuk terangkan AI agentic (explicitly authorizes configured agent)
- /agent jalankan OpenCode untuk rancang kalkulator (explicitly authorizes configured plan agent)
- /agent buat PDF tentang Aksara guna Hermes
- /agent status
- /agent resume: <job UUID> (rerender video or export staged text, never rerun provider or agent)

## Boundaries
One job at a time, foreground service, bounded timeout and output. Native app selects a fixed artifact renderer; model output is never a shell command. PRoot is not a security sandbox. A named, direct execution request after /agent authorizes the installed agent CLI, which uses its existing configuration/provider and may access Kali. No model-authorized external agent execution. Output from agent is text only, not arbitrary generated files. Generated Python is not executed or syntax-verified. PDF and DOCX are simple text documents, not rich layout. Video is silent fixed branding, not arbitrary video or generated animation. Status journal and staged export content are private app data; stage removed after successful export. Process-death recovery is user-initiated, not automatic. Force stop cancels Android service; app task dismissal and low-memory behavior require real-device tests. No changes to Novel/Perpustakaan or provider configuration.

## Acceptance before merge
1. Android Gradle compile and unit tests for prefix, intent and plan boundaries.
2. Real ARM64 Kali: verify 5s/20s MP4 metadata and Play/Save/Share; verify cancellation from chat and notification.
3. PDF opens, DOCX opens, Markdown and Python saved as appropriate types.
4. Hermes/OpenCode with configured providers: one-shot run, timeout, no raw stderr displayed, no agent execution on model plan.
5. Process death during video and staged export, then status/resume. No repeated remote requests.
6. Normal messages about Hermes, OpenCode, videos and artifacts do not enter Autonomous Core. Legacy /autonomous, malformed /agent and attached-file requests must not launch a process.
