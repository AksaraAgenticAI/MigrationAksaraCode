# Cortex engineering recovery — 2026-11-29

The P0 Kotlin failure is repaired without reverting Cortex. Baseline commit `5425a65` passed [Cortex APK QA run 46238935194](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46238935194), including compilation, APK assembly, app unit tests, upstream payload preparation, APK asset checks and signature verification. Subsequent workstation changes require the final build evidence recorded in `VALIDATION.md`.

**This is not a claim that all 40 engineering domains are functionally complete.** There is no attached Android device (`adb devices -l` returned an empty list), no installed ARM64 Cortex runtime on this x86_64 host, and no configured OpenCode/Hermes inference providers here. All 46 requested device acceptance cases are **BLOCKED** in [acceptance.json](acceptance.json). Host tests, fixtures and source inspection do not substitute for those cases. The exact owner-device Hermes products failure and the no-response inference failure remain unconfirmed until their runtime logs are collected.

## Scope and dependency map

Reviewed the Cortex implementation, its six foundation scripts, preparation/build/signing workflow, Cortex-only JVM tests, host regression contracts and relevant V1–V60 Git history. Traced shared terminal, foreground service, storage and Gradle dependencies. Reviewed the actual pinned upstream source rather than assuming a generic Linux/container contract. No unrelated feature source was modified.

```mermaid
flowchart TD
  UI[Existing gold Liquid Glass UI / three fixed sessions] --> VM[CortexPreviewViewModel]
  VM --> TERM[Termux TerminalView / TerminalSession / PTY JNI]
  VM --> CONTROL[Native agent controller]
  CONTROL --> ENGINE[Structured event bridge]
  ENGINE --> ADAPTER[CortexAgentRuntime fixed argv / stdin]
  TERM --> ELF[APK libcortex-exec.so]
  ADAPTER --> ELF
  ELF --> LD[Ubuntu ARM64 glibc dynamic linker]
  LD --> HOOK[Pinned Cortex hook / path and child-exec compatibility]
  HOOK --> UBUNTU[Persistent Ubuntu 26.04 application-owned rootfs]
  UBUNTU --> AGENTS[aksara-agents / session and installation locks]
  AGENTS --> OC[OpenCode v2.4.0 official JSON run interface]
  AGENTS --> H[Hermes pinned official staged installer and stream-json]
  AGENTS --> SUP[Owned-process supervisor / project lock]
  H --> PM[PM-selected Python and dependencies / UV / Node / pnpm]
  H --> PRODUCTS[Launchers / TUI / web / maintenance / SQLite verdict]
```

The native loader maps ELF segments in userspace; it is neither PRoot nor an Android root grant. Child execution depends on the upstream hook and the program's execution/syscall path. Termux supplies the terminal renderer and actual application PTY; importing Cortex PTY source/payload does not mean the UI uses `PtyProcess`. The root filesystem, agents and projects remain app-owned persistent data. Main, OpenCode and Hermes retain separate PTY identities and explicit launches.

Upstream revisions inspected:

- [Cortex v1.29.1 / 8f0c2c9](https://github.com/ssfuisu/cortex/tree/8f0c2c9408738c95c31bb5fcf73a4d419f15b054): `cortex-exec.c`, hook execution/path/identity code, PTY setup, `Environment`, bootstrap/development overlay, device test procedures.
- [OpenCode v2.4.0](https://github.com/anomalyco/opencode/tree/v2.4.0): `packages/cli/src/run/{run,noninteractive}.ts`, standalone selection, session events, final reasons, model and structured tool output. Its JSON CLI emits text records at upstream-defined boundaries; Aksara does not promise token-level streaming when upstream emits completed text parts.
- [Hermes 8fc0374](https://github.com/NousResearch/hermes-agent/tree/8fc0374447313e276f6b9a2764bfc750190c966a): `scripts/install.sh`, `pm/environments.py`, launcher publication, `source_completion.py`, `source_build.py`, `update_cmd_maint.py`, SQLite verifier, parser/query-file and stream-json implementation/tests.
- Termux terminal-view remains pinned to `0.118.0` through the existing dependency. Input delegates hardware/IME keys to its terminal client, uses its emulator for paste, and writes Return separately for agent TUIs. Real Android IME/alternate-screen tests remain blocked.

## P0 root cause and PR #3 six-file audit

[Failed run 46236927053](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/46236927053), commit `2965372`, failed at `:app:compileDebugKotlin`. `CortexPanelProbe.kt` contained four copies of trailing declarations inside a damaged dpkg format string. Kotlin then parsed declarations in the wrong scope, resolved `Result` to `kotlin.Result`, and lost `fullInventory`, `github` and `doctor`. Those caused the screen's unresolved references and cascading type errors.

The byte pattern matches JavaScript replacement-string expansion: `$'` inside Kotlin `${'$'}` inserts the replacement target's trailing source. A host reproduction using `String.replace(search, replacementString)` produced the same repeated suffix; a callback replacement preserved the literal. The historical editing command is not committed, so its exact tool origin cannot be proven. The repair uses literal file edits, one shared `PACKAGE_FORMAT`, one query builder and compiled JVM tests.

| PR #3 file | Finding / disposition |
|---|---|
| `CortexPanelProbe.kt` | Confirmed repeated source/interpolation corruption. Restored one object and each probe once; retained `bind9-dnsutils` query and alias. |
| `CortexPreviewScreen.kt` | No duplicated source. Its probe reference errors were downstream of the malformed object. Retained initialization wording, emulator paste/Return separation and raw-to-native stop behavior. |
| `CortexNativeAgentEngine.kt` | No source corruption. Retained ordered installer output, expanded private logs and nonzero failure classification. Further lifecycle/completion improvements described below. |
| `CortexNativeAgentController.kt` | No source corruption. Retained bounded View Logs. Added safe recovery metadata and private journal restoration. |
| `CortexNativeAgentPanel.kt` | No source corruption. Retained simplified logs/progress and removal of live-events/compatibility/dependency UI rows. No redesign. |
| `assets/cortex-foundation/aksara-agents` | Shell parses. `PIPESTATUS` preserves installer and tee failures. Added executable orchestration regression and corrected recovery/heartbeat/source-verification order. |

## Confirmed defects and changes

1. **dpkg alias and Kotlin corruption:** the queried DNS provider and shared literal format now compile. JVM tests cover exact argv/format, direct package precedence, installed provider alias and absent provider. Alias detection is based on dpkg installed status, not a success banner.
2. **Hermes false dependency invalidation:** missing/broken command publication after a successful products receipt previously invalidated `python-deps`. It now invalidates products onward, preserving verified earlier checkpoints. A missing legacy `.venv` is still not treated as proof of a broken PM installation.
3. **Installer code provenance order:** the cached downloaded installer is compared with the exact pinned Git checkout before the upstream prerequisites stage executes. The source pin, UV/OpenCode checksums and attested Cortex payload remain intact.
4. **Heartbeat child leak:** cancelling only the heartbeat subshell left its `sleep` holding output pipes. The heartbeat now traps termination and reaps its own sleeper. This was reproduced by the orchestration regression before repair.
5. **Hermes completion verification:** an additional diagnostic uses official `project_python` selection, dependency activation, upstream SQLite runtime verification, CLI import, source product freshness receipts and the generated launcher. Required installation completion is withheld if that verification fails; products/complete receipts are invalidated while dependencies remain. It does not rebuild/skip products or fabricate success. `aksara-doctor --hermes` exposes the same evidence; `--sqlite-only` isolates the upstream SQLite check.
6. **Shared-project collisions:** a canonical-path project lock now surrounds headless operations. Different agents writing the same native workspace receive exit 75; different projects remain independent. Locks are advisory, not a sandbox. Manual shells and independently launched upstream tools must cooperate with the supervisor; uncontrolled external writers cannot be prevented by this lock.
7. **Signal and executable status loss:** the supervisor forwards the requested signal, not always SIGTERM, and preserves missing-executable 127 / permission-denied 126. Tests execute real host process groups and verify independent cancellation.
8. **Lost recovery context:** private SharedPreferences store validated workspace/mode/model/provider/session identifiers and whether a task was interrupted. They never store/replay prompts, transcripts, pending consent or credentials. A restored session is `Interrupted` or `Idle`, never falsely `Active`/`Verified`.
9. **Ephemeral diagnostics:** per-agent bounded private journals retain chronological diagnostic lines/stages/exit evidence across process recreation and restore into existing View Logs. They exclude structured prompts, assistant responses and tool payloads. Raw non-protocol logs retain best-effort redaction; review logs before sharing. Each agent retains a current and previous journal; cache process-output files are removed after execution.
10. **Artificial resource restrictions:** removed fixed 384/768 MiB launch gates, automatic thermal-pressure cancellation and the 30-minute cap on ordinary native agent tasks. Android pressure is reported, and cancellation remains available. Removed fixed aggregate output-byte termination; disk exhaustion is checked against actual available cache space. Startup/test/install stage deadlines and per-event parsing/display bounds remain explicit protection against hangs/memory exhaustion.
11. **Artificial transfer cap:** SAF import/export streams through 64 KiB buffers without the 256 MiB policy. Imports publish only completed files and remove temporary files on failure. Provider/Android I/O and storage capacity still apply. A destination provider may retain a partial export if it fails; no successful export is reported for that failure.
12. **OpenCode premature completion:** an intermediate `tool-calls` or unknown step can no longer prove success. The final accepted step must have official `stop` reason, nonblank assistant output, no engine failure and process exit 0. Existing failure precedence is preserved.
13. **Reproducible validation:** bundled acceptance runner refuses host-as-device substitution, produces all 46 statuses and retains real workload outputs. CI includes new orchestration/locking/guard tests, Cortex JVM regressions and shared runtime/voice/chess tests; publishes unit-test XML, APK signature/metadata and source commit with checksums.

## Hermes and inference investigation limits

At the pin, `stage_products` calls `hermes_cli/source_completion.py`. It selects PM's interpreter, publishes launchers, builds relevant TUI/web products, and performs maintenance independently. `complete_source_checkout` returns false if any required step is owed or SQLite is unsafe. Maintenance can print `✓ Install complete!` before that aggregate return. Thus the banner is not a receipt, and overriding exit 1 would hide a real failure.

The pinned source's tests verify failed product completion, unsafe SQLite verdicts, stream JSON and literal query-file transport. They passed on the host after supplying their test dependencies. That establishes the upstream contract, **not the specific owner-device failure**. Capture `$HOME/.local/state/aksara-agents/hermes-products.log`, the selected-runtime diagnostic and exact failed command/exit before claiming a device root cause. The existing nonzero code, ordered stdout/stderr and retained checkpoints remain observable. Desktop Electron/system-service functionality is not certified for Android and is not silently counted as installed.

OpenCode's native bridge uses documented JSON events and feature-detected standalone execution. Hermes uses `--in`, `chat --oneshot --format stream-json --query-file -`, with literal stdin and official resume IDs. No TUI scraping, synthetic answers, provider key injection, `--auto` permission bypass, simulated tools or successful empty turns were added. Real provider responses and upstream interactive approvals remain device/provider acceptance gates. No credentials were available to reproduce the reported no-response turn here.

Additional existing capability gaps remain open. The Hermes installer still passes its pre-existing `--skip-browser` and `--skip-computer-use` bootstrap options; this work did not prove those optional runtimes compatible with Android or enable them. Their later upstream installation/operation must be tested before claiming maximum agent capability. The OpenCode v2.4.0 checksum pin governs new downloads; the existing fast path preserves a working detected executable rather than silently upgrading every existing version. The continuation consolidates the legacy CLI verification path onto official structured events and context-bound readiness receipts, as detailed below. These limitations are not closed by the host parser tests or the successful APK build.

## All 40 engineering domains — disposition

“Reviewed” means source/contract inspection; it does not imply device PASS. “Implemented” refers only to the named changes. Remaining device work is not closed by documentation.

| Domain | Evidence / implemented work / remaining gate |
|---|---|
| 01 Repository audit | Cortex, preparation/CI, relevant shared paths, six PR files and V1–V60 history inspected. Unrelated modules left untouched; no blanket full-product certification. |
| 02 Upstream audit | Exact Cortex, OpenCode and Hermes sources/contracts inspected; terminal dependency retained. Device comparison still required. |
| 03 Root causes | Compiler corruption and heartbeat reproduced; completion/recovery defects corrected. Exact Hermes device command and inference cause remain blocked. |
| 04 ELF engine | Retained pinned native loader and glibc argv contract. ARM64 dynamic/static/nested execution requires device. |
| 05 ABI | No Android/Ubuntu binary mixing introduced; physical agent root spellings retained. Native extensions require actual rootfs. |
| 06 Kernel interfaces | Upstream hooks/PTY/signal paths reviewed; no root/security bypass. Full syscall/device matrix remains blocked. |
| 07 Process engine | Real host process-group/signal/exit regressions pass; device Python/Node/C++ workloads provided. |
| 08 Filesystem | Canonical project locks, atomic receipts/checkpoints, symlink-safe storage retained. Android filesystem/PM physical paths remain device gate. |
| 09 Ubuntu integrity | Ubuntu 26.04 pin, overlay, rootfs/environment/DNS/CA preservation retained. Initialization gate is a real process probe. |
| 10 Packages | Literal dpkg query/provider aliases tested; APT lock/recovery/no-remove contracts retained; device APT remains blocked. |
| 11 PTY | Termux emulator/PTY contract retained; no alternate terminal redesign. Real curses/TUI/resizing/alternate-screen tests required. |
| 12 Keyboard | PR paste-vs-Return and emulator input preserved; IME overlap/literal-arrow reports not reproduced on this host. |
| 13 Interactive TUIs | Official raw fallback retained for all supported CLIs; vim/nano/tmux/htop/REPL/device tests blocked. |
| 14 Networking | No restrictions added; acceptance exercises glibc/Python/Node DNS/TLS and loopback on-device. IPv6/UDP/WebSocket/fault tests remain open. |
| 15 Local servers | Loopback Python/Flask/Node workloads supplied; default bind is 127.0.0.1. Android browser/Vite/FastAPI acceptance remains open. |
| 16 Git/auth | Existing gh helper and private credentials preserved; no credential logs/dumps. Real authenticated operations/SAF gate remains. |
| 17 OpenCode install | v2.4.0 ARM64 checksum/publish-after-exec retained. Actual device installation not executed. |
| 18 OpenCode TUI | Raw interface and terminal bridge retained. Actual prompt/provider/tool interaction blocked. |
| 19 OpenCode bridge | Official JSON/standalone/session contract inspected; terminal `stop` proof added; JVM parser/argv tests. |
| 20 OpenCode capabilities | Upstream permissions/plugins/MCP/subagents remain available through CLI; no automatic bypass. Native UI is not full upstream parity. |
| 21 Hermes installer | Correct source verification order, products checkpoint retention, heartbeat cleanup and selected-runtime verification. Device failure still requires log. |
| 22 Hermes runtime | PM-selected Python/SQLite/CLI/product diagnostic implemented. UV/native imports/subprocess/pnpm need Android execution. |
| 23 Hermes products | Relevant products remain required; no skipped web/TUI builds. Source freshness and launcher execution now verified before final receipt. |
| 24 Hermes capabilities | Existing skills/memory/profiles/config retained; upstream CLI owns gateway/schedules/MCP/tools. Android feasibility not falsely certified. |
| 25 Hermes bridge | Actual result/exit/session/stream-json contract and upstream tests; real inference/native streaming gate remains. |
| 26 Workspace engine | Existing shared project discovery retained; headless same-project writes now excluded by canonical lock. |
| 27 Interoperability | Explicit handoff via common project path remains possible; no automatic recursive delegation added. Real coordinated workflow blocked. |
| 28 Supervisor | Requested signal/exit propagation and per-project ownership tested with actual host process groups. SIGKILL/reparent/device restart limits documented. |
| 29 Lifecycle | Safe session metadata recovery and private diagnostic history added; no command replay. Foreground service retained; Android lifecycle tests blocked. |
| 30 Persistence | No rootfs reinstall/migration or profile deletion. Atomic native metadata/journal changes are additive. Upgrade data preservation needs same-signature device test. |
| 31 Storage | Removed transfer byte cap while retaining SAF/private-file boundaries. Actual large provider transfers/export require device. |
| 32 Performance | Removed rigid RAM/thermal/task-time/output gates; retained bounded parsing/rendering. No measured speed/battery/thermal claims. |
| 33 Runtime access | Restriction classification below; Android/upstream authorization preserved. No root/remote/PRoot substitution. |
| 34 Integrity | Pins/checksums/attestation/signing and archive/credential boundaries retained; installer verified before execution. Distribution-wide license audit remains open. |
| 35 Doctor | Real selected-Python/SQLite/product/launcher evidence added; full acceptance command bundled. No binary-exists ⇒ full-operation inference. |
| 36 Recovery | Targeted product invalidation, earlier checkpoints and user data preserved; no stale-lock deletion/destructive recovery. |
| 37 Updates/rollback | Verified managed OpenCode publication, prior-binary backup, explicit update/rollback and interrupted transaction journal added. Existing explicit Hermes upstream update/profile backup retained. Transactional rollback for every runtime/tool is not implemented. |
| 38 Observability | Exit-backed completion, durable chronological diagnostic tail, source/metadata/signature evidence. Simplified View Logs UI preserved. |
| 39 Testing | Host process/orchestration tests, JVM tests, upstream unit contracts, actual BLOCKED matrix and on-device workload runner. Physical acceptance remains required. |
| 40 Build/delivery | P0 successful Cortex workflow; final build/report/artifact in VALIDATION.md. ARM64/SDK35/signing/source obligations preserved. |

## Restriction classification and platform limits

| Restriction | Classification / decision |
|---|---|
| Android app UID, SELinux, scoped storage, runtime permissions | Platform/security boundary; retained. Linux identity translation does not grant kernel privileges. |
| glibc loader/hook and physical/logical root prefixes | Runtime execution requirement; retained. Not every direct-syscall program is necessarily compatible. |
| Upstream provider authentication, approvals, pinned package/runtime verification | Upstream/security requirements; retained. Headless operation cannot answer all interactive approval prompts. |
| RAM 384/768 MiB gates, severe-thermal forced cancellation | Redundant fixed application policy; removed in favor of observable pressure and user cancellation. Android may still kill processes. |
| Ordinary task 30-minute limit / fixed total captured output cap | Redundant aggregate policy; removed. Startup/test/install deadlines and real disk exhaustion remain explicit. |
| SAF transfer 256 MiB limit | Redundant file-transfer policy; removed. Streaming memory remains 64 KiB. |
| Workspace/session locks, archive traversal/symlink defenses, secret-file export filters | Concurrency/integrity/credential boundaries; retained. Workspace lock is advisory and not a filesystem isolation layer. |
| Event size, visible logs/history, storage listing bounds | UI/parser resource limits retained. They are not a claim of complete arbitrary-event compatibility; raw CLI remains available. |
| Profile archive byte/entry limits | Existing extraction/resource protection retained; no unrestricted archive restoration introduced. |

A rootless app cannot supply kernel namespaces, privileged mounts, systemd as Android PID 1, unrestricted `/proc`, host-root operations, kernel modules or a guaranteed daemon lifetime. Upstream userspace identity translation supports package workflows but does not create Android root. Electron desktop, service-manager/gateway scheduling, protected ports/device interfaces and toolchain syscall coverage must be assessed individually. Android/OEM background policy and SIGKILL can terminate sessions; restoring an ID does not restore a killed process. The supervisor tracks its own descendants across nested sessions using Linux subreaper adoption, visible ancestry and PID start times. It preserves an upstream-owned shared Hermes gateway identified by its live ownership record. Android may deny process inspection or terminate the supervisor with SIGKILL; complete cleanup cannot be guaranteed then. The shared lock cannot prevent an unrelated manual writer.

## Reproducible device verification and evidence

Install the final APK without uninstalling an existing compatible signed package. Initialize Ubuntu with the preserved consent flow. Install developer packages and agents separately, configure providers in their official CLI, and keep credentials out of shared reports. In Main Session:

```sh
aksara-doctor
aksara-doctor --network
aksara-doctor --hermes
python3 /usr/local/bin/aksara-acceptance.py --output "$HOME/cortex-acceptance.json"
# Explicitly authorize test-only installs and two provider verification requests:
python3 /usr/local/bin/aksara-acceptance.py --output "$HOME/cortex-acceptance-full.json" \
  --packages --dependencies --install-agents --inference
```

The runner uses new private project directories and retains compiler outputs, test projects and media. It tests actual C linking/output, threaded C++, Cargo tests/run, Flask HTTP/dependency/subprocess and Node npm/file/child/HTTP projects, DNS/TLS through independent clients, a localhost server, installed package detection and relevant agent/runtime operations. No provider keys are read into the report. It does not mark manual UI/storage/lifecycle/agent-coding cases passed. Reports and raw diagnostic output are private; review before export. Nonzero exit 1 means a failed probe, exit 2 means incomplete/blocked acceptance; only a fully passing matrix could return 0.

Complete remaining manual cases and attach actual screenshots/log timestamps/artifacts:

- U11/O02/O03: launch each listed TUI; resize, arrows, Ctrl+C/D, Backspace, Tab, Unicode, IME composition, hardware keyboard, paste and alternate screen. Verify the separate command dock and terminal both render correctly. Literal `^[[A` must be traced with `stty -a`, TERM/terminfo and the receiving application's actual mode before changing line discipline.
- U12/O07/H06: clone/fetch/push a disposable authorized repository; configure each provider/model through official UI; test SAF import/export and credentials remain private.
- O04–O10/H07–H12: perform a real prompt, observe streaming arrival, coding/file edits, authorized shell commands and tests, session resume and cancellation in both native and official raw interfaces. For the coding workload ask OpenCode in Build mode to create a Python API project with tests and repair an intentional failing test; inspect the generated files and test exit. Then ask Hermes in the same workspace to review/run tests and produce `review.md`. Check outputs independently in Main Session; do not infer success from tool messages alone.
- H01–H05: retain full ordered product-stage log, selected interpreter/SQLite/product results and installation receipt. On failure capture the exact failing command and exit; never replace it with a successful banner. Desktop-only features are separately unsupported until demonstrated.
- I01–I05/I09: run all three slots; different projects can run concurrently, same native project must reject a second headless writer with 75. Cancel one agent and verify the others persist. Interrupt an installer; retry only failed work and confirm earlier dependency receipt/user memory remain.
- I06/I07: run Flask/Node/Vite/FastAPI as needed on loopback; open the actual port in Android browser. Verify `sample.mp4` with ffprobe and export through Storage Manager, then compare its hash after export.
- I08/I10/I11/I12: background, lock/unlock, recreate activity, kill/restart app, restart device, interrupt network, perform sustained workloads, then upgrade with the same signing certificate and increasing version code. Compare package database/project/profile/memory/skill hashes and verify unrelated modules manually. Never replay an interrupted command automatically.

## Installation, signing, compatibility and licenses

No application ID, target/min SDK, native source pin, rootfs location, user profile format or signing key was changed. Development push publishing remains unchanged. Manual Cortex feature-branch runs build artifacts without merging or creating a release. The final artifact's actual package/certificate/version evidence determines upgrade compatibility; see `VALIDATION.md` and the included APK metadata/signature.

When stable signing secrets are absent, the existing workflow creates a SHA-scoped preview package with a CI debug certificate. Such a package is a separate sandbox and **cannot** upgrade a differently identified/signed installation in place. Do not uninstall an existing runtime or claim migration occurred. Stable same-package upgrades require the existing certificate and increasing version code. Device preservation is BLOCKED until tested.

Cortex license/upstream source references and Stockfish corresponding source remain in the workflow delivery. Ubuntu package sources remain available through upstream distribution channels. This repair does not certify every transitive binary's complete redistribution/license compliance; the complete distribution license audit remains a release gate.


## Continued engineering after the first APK candidate

The user confirmed that **no Android device connection is available yet**. The following changes have real host regression coverage; Android installation, gateway control and inference remain BLOCKED, including the exact device-specific Runtime Products exit-1 failure.

- **Truthful legacy verification:** `aksara-agent-verify.py` consumes official OpenCode/Hermes structured events through the actual headless launcher. A banner, plain `AKSARA_OK`, intermediate tool step, blank reply, malformed exit code or earlier error cannot verify a runtime. Readiness receipts bind executable metadata, configuration contents, provider-environment hashes, workspace and runtime facts. Only hashes, not credentials, enter receipts; old empty markers and changed contexts become stale. Native settings changes invalidate prior verification immediately.
- **Managed binary updates:** `aksara_binary_transaction.py` stages and probes the actual executable before atomic publication, backs up the preceding binary by SHA-256, persists a durable transaction journal and restores after a failed post-publication probe. Explicit `aksara-agents update opencode` targets the known compatibility pin; `rollback opencode` validates the backup and refuses to overwrite independently changed commands. Existing profiles, projects and agent memory remain untouched. This is OpenCode binary rollback, not universal environment rollback.
- **Reliable acceptance subprocess capture:** `aksara_process_capture.py` retains complete private output, bounds only the displayed summary, preserves actual exits and gracefully terminates owned descendants on deadlines. Reproduction showed that Python `subprocess.run(timeout=...)` could SIGKILL the supervisor while leaving its child running; the replacement gives the supervisor time to perform cleanup. Private full logs may contain agent/tool content and must be reviewed before sharing.
- **Actual shared-project workload procedure:** the opt-in `--agent-workloads` runner asks OpenCode to repair a seeded defect and create tests, independently runs the produced Python project in Ubuntu, asks Hermes to inspect a hidden review token and produce a review artifact, and checks session continuation using an earlier-turn marker absent from the follow-up prompt. Tests require actual files, command exits when exposed, independent test results and matching session identities. Host fixtures exercise rejection of fabricated success; they are not real agent workload PASS results.
- **Owned process trees:** the supervisor adopts orphaned descendants, tracks PID start times and handles nested `setsid` processes. A SIGTERM-ignoring detached fixture reproduced the former leak; tests now verify cleanup. An upstream-owned detached Hermes gateway is explicitly retained with its subtree, so cancelling one viewer cannot kill other sessions. Exit 76 reports incomplete kernel cleanup rather than claiming cancellation.

### Hermes gateway ownership and scoped cancellation

Source inspection of the pinned upstream found a separate integration defect: Hermes CLI is a viewer of a persistent gateway authority. `gateway_client.py` and `gateway_chat.launch_from_args` explicitly allow accepted work to continue after the viewer closes. The original JSON emitter binds the real session internally but normally exposes it only in the final result; the native UI therefore lacked early identity and could report Cancelled while the task continued.

`aksara_hermes_bridge.py` uses upstream `_launchers.runtime_command` and `hermes_bootstrap` to retain the selected managed Python/dependency generation. A narrow pinned `GatewayChatView` adapter preserves the original CLI and submits each prompt exactly once. It emits the actual bound session and returned admission ID immediately, and stores only those control identities in private job metadata. Cancellation calls official `prompt.cancel(session_id, admission_id)` and polls `prompt.receipt`; it never sends a broad session interrupt or shuts down the shared gateway. Only a terminal receipt with outcome `cancelled` confirms cancellation. An already completed/failed task is reported as such; transport uncertainty remains unknown.

The Android native engine requests this admission-specific cancellation before stopping its local viewer. The controller displays Cancelling while stopping and only displays Cancelled with positive evidence. Metadata survives interruption without replaying prompts. The normal official interactive CLI remains unchanged; closing that viewer may detach while accepted work continues. These control paths are covered by host RPC fixtures and JVM parser tests, **not yet by a real Hermes gateway on Android**.

Project locks cover supervised headless client lifetimes. An upstream gateway admission whose outcome is unknown can outlive that client; its task lease is not yet extended across independent manual tools or detached gateway work. Check/resume that recorded session before starting another writer in the same workspace. The current advisory lock is not a complete distributed write-coordination system.

### Reproducing the added device checks

Inside the real Main Session, after configuring providers through the official tools:

```sh
python3 /usr/local/bin/aksara-acceptance.py --output "$HOME/cortex-acceptance.json" \
  --packages --dependencies --install-agents --inference --agent-workloads
aksara-doctor --hermes
aksara-doctor --updates
```

The flags authorize real package/dependency installation and provider requests in newly created test directories. Review the private JSON evidence and logs, generated source/tests and review artifact independently. Cancellation must additionally be tested while a real admitted task is queued and executing, with a second Hermes session active; confirm only the requested admission stops and the shared gateway/other session survive. Interrupt networking during cancellation and verify the native UI reports unknown rather than Cancelled. No acceptance result is promoted to PASS by these instructions.
