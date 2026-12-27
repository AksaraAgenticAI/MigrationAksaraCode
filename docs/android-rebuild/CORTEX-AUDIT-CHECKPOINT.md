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
| Chat answered "Deny" for the owner after 70 s, although the engine itself waits | `AutonomousHeadlessAgent`, `ChatMcpApprovalCoordinator`: an agent's question stays until it is answered or its task ends. Connector and paid offers still expire after 120 s | TEST for the coordinator; READ for the loop |
| A Chat project was cut off after 30 min although its service allows 2 h, and any five-second dip in memory, Battery Saver or a battery under 20% ended a running build | 110 min of working time, not counting the wait for an approval; a running task stops only when Android itself reports low memory or severe heat without a break for a minute, sampled every five seconds. Battery still decides whether one may start | READ |
| A task whose model ended without a closing sentence was reported as unverified, although its tools had finished | Bridge, `aksara_agent_protocol.py`, `AutonomousOpenCodeProgress`, `CortexNativeAgentEngine`: a completed tool call counts. A turn that did nothing and said nothing still fails, and Test Connection still needs its exact reply | TEST |
| One slow answer to the once-a-second permission poll (15 s) ended a long task | Five in a row are needed; the poll only reads | TEST |
| Project turns: a command holding a dash, curly quote or other non-ASCII character was decoded as Latin-1. Its bytes became control characters, the approval was rejected without a word and the task waited for ever | `CortexNativeAgentEngine.completeLines` reads UTF-8. A question that still cannot be shown ends the task with that reason, here and in Code and Chat | TEST for the reader; READ for the ending |
| Project turns: only the first 1,024 lines were kept, so a long task lost its result (the last line) and said "Outcome Unknown"; the output limit was 0.5 MB | The last lines, and 16 MB | READ |
| A project answer over 64 KB made its finished task fail | Shortened, as in Code | TEST |
| A complete but damaged OpenCode download was kept for ever: the server answers 416 to every resume | `cortex_download_verified` replaces it | TEST with a stand-in `curl` |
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
| Clean Installer Cache could delete the output of a project task that was still running (introduced on this branch) | Only files from before this process are removed | READ |
| A held package counted as missing | `CortexPackagesPanel`, `CortexPanelProbe` | TEST |
| GitHub Disconnect failed: `gh auth logout` has no `--yes` | `aksara-github` | REAL (the message of `gh`) |
| Save Copy used the same hard link | `CortexArtifacts` with `LinuxPublishOnce` | POLICY, TEST |
| Refused `aksara-native` requests ended in a 20 s timeout | `CortexNativeCommandBridge.refusal`; the script also checks the length before sending | TEST; the script's check run by hand |
| `pkg install` on a new Ubuntu: "Unable to locate package", because the image has no package index | `aksara-pkg` runs `update` first, only while there is no index; also for `search`, `show`, `list-all` and `reinstall`. A partly filled or old index is left to `pkg update` | TEST with a stand-in `sudo`; not with APT on a device |
| `aksara-setup-storage` named a page that no longer exists | Text | READ |
| `aksara-agents project-python` refused versions and extras such as `pandas==2.2.3` | `uv` judges the requirement, markers included; only flags, URLs, `name @ …` and paths are refused | Check run by hand on ten cases |

### Decisions made from words

The owner's rule: protect the secret value, not the word. These places decided from a word:

| Place | Before | Now | Proof |
|---|---|---|---|
| `AutonomousAgentBundle.accepted` | Silently dropped any project file whose name contained "token", "secret" or "credential" (`tokenizer.py`, `design-tokens.css`), and every type outside a list (`.vue`, `.woff2`, `.apk`); an empty `__init__.py` failed the whole project | Exact private-file names (the rule Storage uses), key stores and build folders stay out. A file that holds an issued key or a private key body stays out. Everything left out is listed under `withheld` in the manifest and counted in the reply | TEST |
| `CortexClipboardHistory.eligible` | Any text with "password", "secret" or "bearer" was kept out of the history | `NativeSensitiveInput.protectedMaterial`, plus a value given to a flag or shell variable | TEST |
| Task file list in Code | Same as the first row | Same private-file rule | TEST |

### Autonomous tasks in Chat

- An automatically planned video always went to the silent local renderer, which then refused any request with sound, people or general 3D. It now takes the same engine as a typed video request (`AutonomousCore.parsePlan`). TEST for the choice, not for a real render.
- The planner can now answer `MEDIA` for a video that needs sound, people or footage. The silent renderer no longer refuses a step because of a word such as "voice"; its scene planner reads the request and answers UNSUPPORTED for what it cannot draw. TEST for the choices, not with a real model.
- One damaged JSON, image or Office file no longer fails the whole project export. It is delivered with its finding in the manifest and counted in the reply. The result is then marked partial. The export fails when no file with content passes. TEST for the finding and the summary, READ for the export.
- Malay sentences in the English interface were given both languages or put into English. READ.

## Please challenge these

1. **The hard link.** Confirm on a phone: does "Allow Once" now reach the engine, and did build 800 really fail there?
2. **`AutonomousVideo.needsMediaAgent` still reads words** when the planner has not said `MEDIA`. It can only pick the more capable engine or ask the scene planner; it refuses nothing.
3. **`AutonomousAgentBundle.requiredFormats`** reads "csv" and "png" from the request. It only adds "no usable CSV file was found" to the reply; it no longer stops an export.
4. **`NativeSensitiveInput.credential`** scans project files for known key shapes. It does not look inside archives, media or Office files, and does not know every vendor's key format. Example keys in documentation can be withheld; they are named in the manifest.
5. **`accepted` no longer has a list of types.** The importer never runs a file, but a shared project ZIP can now contain programs. Is a visible note needed when it is shared?
6. **`context_fingerprint`** compares file size and time, not contents. A same-size edit within one timestamp step is missed.
7. **Personal keys for OpenAI, Google Gemini and Mistral.** Requests were seen to go to each provider. No real inference was made.
8. **`CortexTaskEvidence.expected` still reads file formats from the prompt**, only for a note beside the result and in the queue. A structured contract of promised files does not exist yet; the engine reports none.
9. **An approval in Chat can wait four hours.** The running notification says so, but nothing alerts a user who has left the app.

## Independent review 01

Codex reviewed `92d2685f`. Every finding was accepted. The first two bridge rows were reproduced with tests that failed on that commit.

| Finding | Repair | Proof |
|---|---|---|
| CX03 The bridge counted code points and Android UTF-16 units, so a long request with emoji was refused by the app and ended the task | The bridge counts UTF-16 units and refuses half characters; the app also checks characters above U+FFFF | TEST on both sides, at 8,000 and just above |
| CX04 A second decision was accepted once the first had been read and removed | The decision file stays until the task ends. The end removes the job and its decisions under the lock the publisher takes, and the publisher checks the job under it | TEST for a late duplicate and for one after the end. The app does not take that lock |
| CX01 A task that finished tool calls without a sentence or a changed file still stopped the queue | A completed tool call is enough (`CortexTaskOutcome.run`) | TEST |
| CX02 Words about file formats decided success, the queue and the export | They only add a note; see items 3 and 8 above | TEST for input only, negation and mixed language |
| CX05 After Stop, a log above 8 MB was not read to its end | The same 64 MB limit | Source check only; not run at 9 or 64 MB |
| CX06 An empty file could carry an export of damaged files; at most 200 left-out files were counted | Empty files are kept but do not count as a result; damaged files make it partial; the total is stored | TEST for the summary and the partial mark; READ for the export |
| CX07 The service's two hours included approval time | `AutonomousWorkClock`: two hours of work, and at most four hours of approvals beside it, within Android's six-hour limit for the service. Memory pressure uses Android's own signal instead of 384 MB | TEST at the limits, with 55, 60 and 65 s of pressure and a break |

Not done: `context_fingerprint` still compares size and time (item 6). Reading every byte of a project at the start and end of each turn costs more on a phone than the case it catches.

Not run: Cortex QA on ARM64, and every phone check below.

## Independent review 02 (GA01 to GA12)

A second review covered the whole app. It was compared with `82e25ad6`, and the owner then asked for all of it to be repaired here. "TEST" has an automated test; "READ" follows from the source only.

| ID | Verdict | Repair | Evidence |
|---|---|---|---|
| GA01 | Confirmed: a password in earlier turns, notes, the summary or ideas went to every pool provider | The phone and the gateway both take recognised values out before a shared request. Such a conversation still never reaches a public endpoint. A provider chosen by name gets the text as it is | TEST |
| GA02 | Confirmed | A heading such as "password: reset workflow" and a named version such as "build 20261227" are ordinary. Unlabelled long numbers stay protected for connectors | TEST, shared cases |
| GA03 | Confirmed | Each request keeps the key revisions it was sent with; an answer for a replaced key is ignored | TEST for the memory, READ for the request |
| GA04 | Confirmed | Atomic updates of `networkActive` | TEST |
| GA05 | Partial: the window exists, but a newer push cancels the older run | The license step writes nothing when the branch has moved on. The write token still stays in the checkout of this job | READ |
| GA06 | Confirmed | A check gives way to Android's open question and to its answer | TEST |
| GA07 | Confirmed | Files that changed while they were saved are counted and named in the result; Stop ends `tar` | TEST for the counts, READ for Stop |
| GA08 | Confirmed | A conversation that both have is completed. Earlier messages that only the backup has become their own conversation, so names and pins stay. A replaced answer can come back beside the new one | TEST |
| GA09 | Confirmed | `enforce` without a usable secret answers 503; an unknown mode counts as `enforce` | TEST |
| GA10 | Confirmed | The upload function checks the installation token and the app sends it. An upload given up before its receipt is deleted with its own ticket | TEST for the gateway, READ for the app |
| GA11 | Confirmed | A probe that ends without a line is reported as failed | TEST |
| GA12 | Plausible | A recogniser that stops writing during 8 s of further speech, 10 s after its last words, hands over to the built-in engine | TEST for the rule only; needs a phone |

Before the gateway is deployed: check that `AKSARA_AUTH_MODE` is empty, `off` or `observe`, or that `AKSARA_AUTH_SECRET` has at least 32 characters. An `enforce` that did nothing until now will start to refuse. With `enforce`, builds up to 800 cannot use large uploads, because they do not send the token there.

Not changed: the provider ranking lets only slow measurements drift back to neutral. A fast one is used and so measured again, which corrects it.

## Independent review 03 (GA13 to GA22)

Compared with `efd14353`.

| ID | Verdict | Repair | Evidence |
|---|---|---|---|
| GA13 | Confirmed | A session file that cannot be deleted is emptied; a rebuild takes the generation written last; erasing everything fails when text is left | TEST |
| GA14 | Confirmed | The in-memory conversation and drafts are cleared before their files, so no later save can write them back | READ |
| GA15 | Confirmed, dormant (no provider is registered) | A request that was sent is always read to its answer; one accepted after Cancel or Delete is cancelled at the provider. No retry while it is open. After a restart the text says that the provider may have accepted it | TEST with a fake provider |
| GA16 | Confirmed, dormant | History this version cannot read is kept beside the new one; the index is replaced in one step | TEST |
| GA17 | Confirmed, dormant | The 20 MB limit works while reading, and an unfinished file is removed | TEST |
| GA18 | Confirmed | The picture is deleted before its entry. What stays is still listed and the page says so | TEST for video, READ for images |
| GA19 | Confirmed | A result whose manifest cannot be read is "not verified"; after a restart a partial result is still called partial | TEST for the heading, READ for the restart |
| GA20 | Rejected | `AutonomousDownload.requested` already cuts the text at "User-provided document data" before it looks, and the owner's words come first | READ, no change |
| GA21 | Confirmed | After writing a decision Android checks the job again; if it has ended the decision is removed and not acknowledged | TEST for the check; the race itself needs ARM64 |
| GA22 | Confirmed | An export that is too large to import is still whole, and the app says to use Backup | TEST for the limit |

## Independent review 04 (TD01 to TD06)

Compared with `fb54d76c`. GA01 to GA12 were repaired in `efd14353`, GA13 to GA22 in `fb54d76c`; GA20 is withdrawn by both sides.

| ID | Verdict | Repair | Evidence |
|---|---|---|---|
| TD01 | Partly confirmed | None. The owner decided to leave the emulator scope as it is. `MusicNotificationTest` and `StreamSavedStateDeviceTest` do exercise the `mochy` and `newpipe` integrations, and a change there does not start them. No device test covers `browser`, `look` or `concat`, so an emulator run for those would prove nothing | READ |
| TD02 | Confirmed | A model or tokenizer that differs from its SHA-256 is removed, its runtime is closed, and the next preparation copies it from the APK again. The hash is still required | TEST for the check and the copy, READ for the runtime change |
| TD03 | Confirmed | Search by meaning never installs. The installation is one job outside the callers' time limits, stops with its owner, and hashes each file once instead of up to three times | TEST for stopping, READ for the job. Hashing and inference inside the first embedding still cannot be interrupted |
| TD04 | Confirmed as an invariant; no failing pause is known | A capture whose start fails is given back | TEST |
| TD05 | Rejected | ART's `GetStringUTFChars` sets `kUtfUse4ByteSequence = true` in `runtime/jni/jni_internal.cc`, so an emoji reaches `execvp` as standard UTF-8 | Upstream source, not run on ARM64 |
| TD06 | Not a defect | The EGL display is shared, so not terminating it is right. Long GPU runs need a phone | READ |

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
8. Chat: ask for a project that needs approval and wait more than two minutes before answering. It goes on with your answer.
9. Chat: ask for a small Python project with a `tokenizer.py` and an empty `__init__.py`. Both are in the ZIP.
10. Code: Stop a task whose output is above 9 MB, then start another. The first ends as Cancelled.
11. Code: start a task, leave the app during an approval, return and answer.
