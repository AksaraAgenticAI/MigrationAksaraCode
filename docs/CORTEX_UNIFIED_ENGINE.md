# Cortex Unified Engine — capability comparison (PR #257)

One Cortex: one Code environment with two views (**Tasks** for natural-language
engineering, **Terminal** for the Ubuntu ARM64 shell). OpenCode and Hermes remain
internal components behind the existing consent, vault and approval owners; they are
no longer user-facing selections. Ubuntu ARM64, the native ELF loader and the rootless,
PRoot-free design are unchanged.

## What changed

| Area | Before | Now |
| --- | --- | --- |
| Selector | Dropdown of Cortex Ubuntu / OpenCode / Hermes Agent + "Aksara Local" | One pill: **Tasks** / **Terminal** (+ Execution Environment) |
| Task routing | Keyword regex over the prompt (`EngineeringRoutePolicy.preferred(prompt)`) | Structural: coding agent by default; the general agent only for typed non-code autonomous jobs. No regex, no keyword list |
| Self-Diagnostic | Ubuntu / OpenCode / Hermes lines | Runtime / Coding agent / Task agent lines |
| Pinned sessions | Preserved | Preserved (`EngineeringRoutePolicy.select` pinned/eligible logic unchanged) |

## Capability parity (existing, evidence in tree)

Parity is verified by presence of the implementing component, not by a physical run.

| Capability | Status | Evidence |
| --- | --- | --- |
| Terminal / PTY / shell | Existing | `aksara-workstation`, `aksara-signature-terminal`, terminal views in `CortexPreviewScreen.kt` |
| Autonomous coding | Existing, now unified entry | `aksara_opencode_bridge.py`, `aksara_hermes_bridge.py`, `CortexNativeAgentEngine.kt` |
| Repo understanding, multi-file edit | Existing | `guest/project-files.py`, `guest/engineering.py`, `guest/workspace-skills.py` |
| Git / GitHub | Existing | `aksara-github`, `aksara-workspace` |
| Package management | Existing | `aksara-pkg` |
| Build / test, debugging | Existing | `aksara_python_debug.py`, `guest/debugger-source.py`, `guest/debugger-target.py`, `aksara-acceptance.py` |
| Background processes, supervision, recovery, cancellation | Existing | `aksara-supervisor.py`, `aksara-resilience`, `aksara_process_capture.py` |
| Skills / MCP / connectors | Existing | `guest/workspace-skills.py`, `aksara-capabilities`, `aksara-browser` |
| Approvals, consent, vault | Existing, untouched | `aksara_approval_decision.py`, `CortexSshManager.kt` |
| Diagnostics / health | Existing | `aksara-doctor`, Self-Diagnostic dialog |

## Removed legacy

- The user-facing three-engine selector and the "Aksara Local" row.
- The prompt-keyword regex gate in `EngineeringRoutePolicy`.

## Not done / remaining limitations

- Engine internals (separate OpenCode and Hermes bridges) are **not** merged into one
  process; parity with the single entry point is not yet demonstrated on a device, so
  they are kept.
- LSP/code-intelligence breadth, syscall coverage and loader compatibility were audited
  by reading, not extended in this PR.
- The Cortex flavor cannot be compiled in the development sandbox; it is verified only
  through the "Aksara Cortex Foundation QA" workflow.
- No startup/memory/footprint measurements were taken.

## Physical-device checks (owner)

1. Code opens on Tasks; a coding request routes to the coding agent and streams output.
2. Terminal view opens the Ubuntu shell; PTY input, resize and interruption work.
3. A pinned running session stays on its original agent when the view is switched.
4. Self-Diagnostic shows Runtime / Coding agent / Task agent states correctly.
5. No OpenCode/Hermes selector appears in the primary UI.
