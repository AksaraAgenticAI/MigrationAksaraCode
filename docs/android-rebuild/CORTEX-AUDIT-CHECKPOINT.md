# Cortex, OpenCode and terminal audit: checkpoint for an independent reviewer

Date: 2026-12-27. Pull request: #314 (draft). Baseline: `22b16b43` (`main`, Stable build 800).

This page is for whoever audits this work next. It says what was read, what was changed and why, how strong the proof of each claim is, and what is still unproven. Symbols are named instead of line numbers, because lines move. Compare with `git diff 22b16b43...claude/zen-clarke-npag5z`.

## Proof levels used here

| Mark | Meaning |
|---|---|
| REAL | Reproduced and re-checked with the real program: OpenCode v2.4.0 (x86-64) with a local stand-in model, the real shell script, or the terminal emulator the app uses |
| TEST | Covered by a test in this repository that runs the code |
| POLICY | Read from a published specification or platform policy, not reproduced |
| READ | Found by reading the source; the change compiles and the suites pass, but no test runs this path |

**Nothing here was run on a phone or on ARM64.** Cortex QA was not dispatched for this branch.

## Scope

Read: everything in `cortex-foundation/`, the Kotlin sources in `src/cortex/.../core/linux/`, `src/main/.../core/linux/`, and `feature/chat/Autonomous*.kt`, `EngineeringApprovalInbox.kt`, `EngineeringRoutePolicy.kt`.

Not read line by line: the terminal emulator library and native loader (upstream), the build scripts and workflows, `AutonomousHeadlessAgent` provider internals, long literal lines (XML templates, prompts) and the drawing half of `AutonomousScene.Renderer`.

## Permission from the owner

Workstation build inputs were locked. On 2026-12-27 the owner opened them where they can be improved. Three were changed: `aksara-pkg`, `aksara-setup-storage`, `aksara-native`. The OpenCode pin (v2.4.0), the Ubuntu image, the ELF loader, `gh`, `go` and `aksara-browser` are unchanged. No workflow was changed.

**Consequence:** `android-native/ci/workstation_cache_recipe.py` fingerprints those files, so the next release build cannot reuse the cached Workstation and has to build it. Expect a slower release. Existing installations receive the scripts from the app itself (`CortexPreviewRuntime.installFoundationScripts`).

## Findings and repairs

### OpenCode engine

| Fault and cause | Repair | Proof |
|---|---|---|
| An approval answered after the next poll was sent twice; the second reply got HTTP 404 and the task ended with exit 70. The event stream and the poll both announced it | `aksara_opencode_bridge.py`: one record per request | REAL, TEST |
| "Allow Once" and "Deny" were published with a hard link. Android gives apps no `link` permission on `app_data_file`, so the engine never hears the answer | `LinuxPublishOnce`, `aksara_approval_decision.py`: one lock, a check that the name is free, an atomic rename | POLICY for the fault; TEST (32 writers) for the repair |
| A failed turn gave no reason | Error type and HTTP status only, never the provider's message | REAL |
| Tool rows lost name, command or output; two calls of one tool overwrote each other | `aksara_agent_protocol.py`, `CortexTaskActivity` | TEST |
| Approvals expired after 90 s while a person was still reading | Expiry removed for watched tasks; the task ends when its client disconnects | REAL for the disconnect; READ for the expiry |
| Long tasks stopped at an 8 MB (Code) or 0.5 MB (Chat) event log | 64 MB and 8 MB; free space is still watched | READ |
| A cancelled install or test said "Outcome Unknown" | `CortexNativeAgentController` | READ |

### Terminal

| Fault and cause | Repair | Proof |
|---|---|---|
| White blocks after a paste: Bash 5.2 paints pasted text in inverse video and wrapped rows were filled with it | `aksara-signature-terminal`: that setting is off | REAL (`CortexTerminalPasteTest`) |
| No way back after Stop | `CortexPreviewScreen`: Start Cortex | READ |
| Commands in the user's own PATH were taken for agent tasks | The shell reports `path:$PATH`; `CortexComposerRoute` looks there | REAL, TEST |
| Stop released the busy state while the worker still ran | `CortexPreviewViewModel.stopSession` | READ |
| A tab in a typed line started completion | Sent as a paste | READ |

### Explore Cortex and helper scripts

| Fault and cause | Repair | Proof |
|---|---|---|
| Storage closed or gave no result during import and export | `CortexStorage`, `CortexDialogs` | READ |
| A held package counted as missing | `CortexPackagesPanel`, `CortexPanelProbe` | TEST |
| GitHub Disconnect failed: `gh auth logout` has no `--yes` | `aksara-github` | REAL (the message of `gh`) |
| Save Copy used the same hard link | `CortexArtifacts` with `LinuxPublishOnce` | POLICY, TEST |
| Refused `aksara-native` requests ended in a 20 s timeout | `CortexNativeCommandBridge.refusal`; the script also checks the length before sending | TEST; the script's check run by hand |
| `pkg install` on a new Ubuntu: "Unable to locate package", because the image has no package index | `aksara-pkg` runs `update` first, only while there is no index | TEST with a stand-in `sudo`; not with APT on a device |
| `aksara-setup-storage` named a page that no longer exists | Text | READ |
| `aksara-agents project-python` refused versions and extras such as `pandas==2.2.3` | Names with `[extra]` and version limits; flags, URLs and paths stay refused | Pattern run by hand on ten cases |

### Decisions made from words

The owner's rule: protect the secret value, not the word. These places decided from a word:

| Place | Before | Now | Proof |
|---|---|---|---|
| `AutonomousAgentBundle.accepted` | Silently dropped any project file whose name contained "token", "secret" or "credential" (`tokenizer.py`, `design-tokens.css`), and every type outside a list (`.vue`, `.woff2`, `.apk`); an empty `__init__.py` failed the whole project | Exact private-file names (the rule Storage uses), key stores and build folders stay out. A file that holds an issued key or a private key body stays out. Everything left out is listed under `withheld` in the manifest and counted in the reply | TEST |
| `CortexClipboardHistory.eligible` | Any text with "password", "secret" or "bearer" was kept out of the history | `NativeSensitiveInput.protectedMaterial`, plus a value given to a flag or shell variable | TEST |
| Task file list in Code | Same as the first row | Same private-file rule | TEST |

### Autonomous tasks in Chat

- An automatically planned video always went to the silent local renderer, which then refused any request with sound, people or general 3D. It now takes the same engine as a typed video request (`AutonomousCore.parsePlan`). TEST for the choice, not for a real render.
- Malay sentences in the English interface were given both languages or put into English. READ.

## Please challenge these

1. **The hard link.** Confirm on a phone: does "Allow Once" now reach the engine, and did build 800 really fail there?
2. **`AutonomousVideo.needsMediaAgent` still reads words** to choose an engine, and so does the silent renderer's refusal inside a multi-step project. The first only picks a more capable engine. The second refuses a video step that mentions, for example, "voice recognition". A better answer is for the planner to state whether sound is needed.
3. **`AutonomousAgentBundle.requiredFormats`** reads "csv" and "png" from the request. It only checks that a promised file exists.
4. **`NativeSensitiveInput.credential`** scans project files for known key shapes. It does not look inside archives, media or Office files, and does not know every vendor's key format. Example keys in documentation can be withheld; they are named in the manifest.
5. **`accepted` no longer has a list of types.** The importer never runs a file, but a shared project ZIP can now contain programs. Is a visible note needed when it is shared?
6. **`context_fingerprint`** compares file size and time, not contents. A same-size edit within one timestamp step is missed.
7. **Personal keys for OpenAI, Google Gemini and Mistral.** Requests were seen to go to each provider. No real inference was made.
8. **One damaged JSON, image or Office file still fails the whole project export.** It is a deliberate check that predates this work. Withholding only that file may be kinder.

## Checks to run

```sh
node --test tests/*.test.cjs
node --test $(git ls-files 'forge/*.test.cjs')
node scripts/global-ui-audit.cjs
python3 android-native/ci/test-cortex-opencode-bridge.py
python3 android-native/ci/test-cortex-agent-verification.py
python3 -m unittest discover -s android-native/ci -p test_workstation_cache_recovery.py
cd android-native && ./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin
```

Results for the exact commit are in the pull request, not here.

## On a real phone

1. Code: give a task that needs approval, wait ten seconds, choose Allow Once. The command runs once. Repeat with Deny.
2. Explore Cortex: open a source file, change it, Save Copy. A second file appears.
3. Terminal: paste a long line that wraps at the bottom. No white blocks.
4. Stop, then Start Cortex.
5. On a new Ubuntu, `pkg install jq` works without `pkg update`.
6. Install a tool in `~/.local/bin` and type its name in the command bar. It runs in the shell.
7. Update from build 800: Ubuntu, projects and profiles are kept, and `pkg` behaves as in step 5.
8. Chat: ask for a small Python project with a `tokenizer.py` and an empty `__init__.py`. Both are in the ZIP.
