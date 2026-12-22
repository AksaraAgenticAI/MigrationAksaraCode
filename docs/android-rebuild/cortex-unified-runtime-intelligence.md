# Cortex Unified Engineering & Runtime Intelligence

Engineering owner Codex · Product owner Shaiful Ridhwan · Architecture and UI coordination ChatGPT.

Base `5add7b7d3087367925d741e85be18f95cd662d30`, the fetched and GitHub-confirmed `main` tip after [PR #190](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/190). [PR #178 and its file inventory](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/178/files) document the earlier project integration. The [pinned workspace handoff](https://github.com/AksaraAgenticAI/MigrationAksaraCode/blob/5add7b7d3087367925d741e85be18f95cd662d30/docs/android-rebuild/cortex-unified-workspace.md) retains historical ARM64 QEMU, host SSH, LSP, DAP and agent evidence at its original revisions. The current source and this PR's verification determine current status.

## Implementation contract

- One Cortex Ubuntu workspace inside Aksara owns execution. Preserve Ubuntu 26.04 ARM64, the attested Native ELF Loader, provisional compatibility fixes and working installation. A native change requires a demonstrated limitation, a verified pin and attestation, and relevant independent reproduction.
- Make the selected local or SSH project and requested capability explicit before admission. Keep project revision, provider, approval policy and upstream session identity bound through execution. A remote failure requires explicit correction or reconnection. Cancellation and uncertain interruption require explicit investigation before replay.
- Move the existing shell, OpenCode, Hermes and Aksara Local capabilities into the shared workspace without cloning engines, tools, memory, permission flows or session stores. Remove external selectors after proving parity for managed and interactive workflows, skills and MCP, provider settings, approvals, tool output, cancellation and explicit recovery.
- Keep noninteractive jobs separate from the existing terminal PTY. SSH credentials remain local to the client that uses them. Validate the public server key independently and keep strict checking for OpenSSH operations. Use the registered destination for remote file operations, tools and agent approvals.
- Reuse Dynamic Island and Android native notification ownership from the shared runtime. The global color and lifecycle PR is on hold during Cortex engineering.
- Use existing Forge routing, evidence levels and affected checks. Record before and after measurements for identical workloads where possible. Treat pending, historical and unexecuted tests as distinct from exact-branch execution.

## Current execution paths

| Capability | Current owner and call path |
| --- | --- |
| Ubuntu and terminal | `CortexPreviewViewModel` → `CortexPreviewRuntime` → pinned runner, loader and hook → Bash. Interactive shells use Termux `TerminalSession` and `TerminalView`. ViewModel retains sessions across navigation. Journal records active slots and detects interruption without replaying input. |
| SSH registration | `CortexSshManager` → `CortexAgentRuntime.builder` → `aksara-workspace ssh` → OpenSSH key validation and app-private profile publication. The registration nonce participates in the profile revision. Registration performs no network operation. |
| SSH execution | The SSH composer and project tools ground a request in `CortexProjectRequest`. The existing engine routes with `aksara-workspace`, which enforces revision binding, strict pins and explicit master sockets. Shell, agent and SFTP use the existing PTY runner. Standard dispatch captures output without allocating a PTY. |
| Agents | `CortexNativeAgentController` → `CortexNativeAgentEngine` → `aksara-agents` and existing OpenCode/Hermes bridges. Aksara Local uses `EngineeringRoutePolicy` and the existing controller. Managed remote approvals use the existing dialog and admitted-session decision bridge. |
| Project tools | `ProjectTools` → named workspace inspector → packaged supervisor and source reader/editor, Git, LSP and debugger protocol. Remote tools depend on the target toolchain and authentication. |
| Lifecycle and performance | `NativeRuntimeBus`, `AksaraRuntimeService`, existing session journal and resource governor own status, cancellation and process leases. The existing monitor reports Android app CPU and device RAM capacity, which do not measure Ubuntu child CPU or app PSS. |

## Findings and changes

| Finding | Evidence and disposition |
| --- | --- |
| Registration failure and transport failure were conflated | E2. The baseline registration path used a temporary public-key file opened through the guest path and swallowed runtime or publisher errors behind one message. The new route passes the normalized key on redirected stdin, preserves OpenSSH validation, reports the failed operation and exit, and keeps entered fields when registration fails. The original device failure's exact stage remains unknown. |
| Profile publication relied on hard-link semantics | E2/E3. The pinned upstream hook emulates hard links on certain failures and the 1.30.3 changelog documents link replacement fixes. App publication now serializes competing writers and publishes by rename after an existence check, without a loader upgrade. Host tests prove one winner and intact profile bytes. The Android syscall path and the founder's failure remain independent questions. |
| TCP and banner stages lacked separate evidence | E4. The revision-bound follow-up reports DNS, TCP, SSH identification send and banner outcomes without credentials or raw server output. A deterministic fixture produced connection refusal and TCP success followed by a banner timeout. A successful banner is evidence of transport only. Physical Termux stage remains unverified. |
| Selecting automatic local engineering could clear the SSH destination | E2. The prior selector callback cleared SSH before selecting Aksara Local. Automatic local engineering is offered in the local environment. Existing external selectors remain available where applicable until end-to-end parity is demonstrated. |
| SSH composer resume was lost on app restart | E2. The composer now exposes explicit selection of the existing revision- and engine-bound checkpoint. Starting a new task still requires the existing review. Recovery sends no remote command and replays no task. Device UI and live-provider verification remain open. |
| A selected SSH workspace hid its authentication terminal | E2/E4. The SSH panel now opens the existing PTY for authentication, shell and SFTP against the selected revision. The dedicated SSH PTY bypasses the task composer for input. Destination changes hide a scoped terminal without terminating it. The host OpenSSH fixture authenticated an encrypted key through a real PTY and executed through the revision-bound control socket. Android input and lifecycle remain pending. |
| The SSH composer hid its selected project's file and Git tools | E2/E3. The existing file and Git controls are shared with the selected SSH workspace. Editor state keys include the registration revision. Named-project inspectors start the local transport from Ubuntu home and let the registered destination determine the project directory. A local agent workspace no longer needs to be created for those operations. |

### Workspace consolidation after the SSH milestone

The continuation started at `37bb926f2f76802d929f0b4418612e7d14aa8cfb`. The existing Code header now opens one **Workspaces** picker with Ubuntu Home, named local projects and SSH profiles. Register a local project by its absolute Ubuntu directory. Both named destinations expose the same composer, terminal entry points, source editor, Git and toolchain checks. Managed OpenCode offers Build or Plan mode, and Hermes retains its existing execution mode. Each review shows the exact project, backend, mode where applicable, and whether a session is being resumed.

Aksara Local reuses the existing deterministic routing policy inside a named project. The proposed backend is visible before dispatch and stays pinned until **Start New Project Session**, including when the previous outcome is unknown. A failed route provides no permission to try another destination or backend. Named tasks default to the destination's CLI configuration. The closure batch adds an explicit Android Vault route for managed local tasks. Existing native panels and the Ubuntu Home terminal remain available during parity verification.

The existing managed approval bridge now also covers local named-project runs. The decision passes through the same revision-bound workspace command used for SSH and checks the admitted job and session. Named tool receipts expose tool identifiers, statuses and reported exit codes. The workspace skill browser reuses one bounded discovery routine in both legacy and named views, including for SSH. A discovered file or vendor tool receipt does not establish a live MCP or skill outcome. The Android-owned MCP catalogue and provider-owned configurations retain their existing authority and consent flows.

Project shell, agent and verification jobs publish through the existing controller, Dynamic Island and Android foreground service. A shell workload uses the existing Ubuntu activity label. The project controller keeps legacy session checkpoints separate and publishes an unknown outcome when cancellation cannot confirm termination. Stopping the runtime cancels pending profile inspection. Prompt input is redirected from an app-private file that is unlinked after launch, avoiding a blocking pipe write ahead of the watchdog.

Revision-bound verification runs fixed, disposable workloads through the selected project's supervisor and existing SSH authentication. **Project Files → Verify Toolchain** is the Android entry point. The terminal equivalent is `aksara-doctor --project PROJECT REVISION TOOL`. This runs a workload and checks the receipt, rather than inferring availability from a binary name.

On a registered profile, **Verify Connection** checks the existing pinned noninteractive workspace route. A follow-up transport diagnosis can accompany exit 255. For deliberate transport-only diagnosis, use `aksara-doctor --ssh PROJECT REVISION` with the revision from `aksara-workspace profiles`. The probe sends a standard SSH identification string, reads bounded banner data and closes before authentication. A later follow-up can see a different network condition than the original connection. Keep strict host verification enabled.

Registration stores addresses, project directories, public pins and optional identity paths in private profiles. Private key material and passwords stay in OpenSSH's existing path. Diagnostics render fixed strings and integers. The profile lock protects cooperating writes. The app-private Ubuntu environment shares the app identity and is not a confinement boundary against arbitrary commands running under that identity. SSH commands inherit the authorized remote account's access. Project-relative source operations and agent approval forwarding retain their existing path and revision checks. No new network service or inbound listener runs in the app.

## Final engineering closure

The authorized closure resumed at `1b2a9bcb040c021a83a4a8fdb4a041259c96dc7f`. The draft PR records the exact candidate commit and workflow snapshots.

**Verdict.** The Cortex workspace migration, host verification and source review are complete for the implemented routes. Product acceptance remains open for candidate Android behavior, authorized live inference and connector approvals, and independent SSH acceptance. Keep the legacy entry points as explicit parity fallbacks until their gates below pass. The Android Keystore and independent SSH credentials were unavailable to the host harness. The Cloud workspace had no attached Android device, Android emulator or ARM64 QEMU executable. The attested loader is carried forward under its existing pin. The historical ARM64 QEMU evidence applies to that pin and its historical workloads.

| Domain | Implementation and root cause | Executed evidence and remaining gate |
| --- | --- | --- |
| D01 Unified Cortex Architecture | One workspace picker and named composer co-locate Ubuntu, SSH, interactive sessions and project tools. Earlier choices could clear the current destination. `CortexPreviewScreen.kt`, `CortexSshManager.kt`. | Host workspace and source contract tests. Open the exact APK on a device and compare named and legacy navigation, editing, agent sessions and settings before selector retirement. |
| D02 Native Runtime | Kept the attested loader and working bootstrap. Refresh reuses one foundation-script validation pass for both agent health probes, with each previous execution identity intact. Interrupting health refresh releases its process. `CortexAgentRuntime.kt`, `CortexPreviewRuntime.kt`, `aksara-supervisor.py`. | Host supervisor timings below and host Bash, compiler, child execution and filesystem tests. Fresh and upgraded Android install, native workload execution and bundled gh verification require the exact APK and ARM64 device. Loader replacement requires a reproduced native defect. |
| D03 SSH | Offline registration, serialized profile creation, independent key pinning, batch master and fixed-stage diagnostics. Separate SSH client errors from an inconclusive 255 exit. `aksara-workspace`, `CortexSshManager.kt`, `aksara-doctor`. | Real Linux OpenSSH loopback passed wrong-pin rejection, key authentication, SFTP hashes, both tunnels and reconnect. The founder's Android Termux endpoint and an authorized independent host are still required to confirm the original failure stage and private remote acceptance. |
| D04 Interactive Terminal | Named terminals use existing PTYs. Tasks can be shown while a scoped terminal or authenticated master stays open, and terminal input stays bound to the displayed project. `CortexPreviewScreen.kt`. | Real host PTY and encrypted-key prompt passed. Verify Android IME, resize, ANSI, passwords, concurrent sessions and Ctrl+C on the candidate. |
| D05 Agent Intelligence | Reused OpenCode and Hermes adapters with adaptive route pinning, explicit Build/Plan, local Vault and vendor CLI profiles. Restored adaptive sessions require explicit selection. `CortexSshManager.kt`, `CortexNativeAgentController.kt`, `CortexNativeAgentEngine.kt`, `EngineeringRoutePolicy.kt`. | Controlled native CLI fixtures pass approval, route binding, session recovery and tool receipt tests. Live provider behavior and selector parity require an authorized provider and actual Android Vault profile. |
| D06 Workspace Intelligence | Shared project revision, terminal, editor, Git, LSP, debugger, build and workload routes. Reject local directory alias replacement and stale revisions. `CortexNativeAgentPanel.kt`, `CortexNativeAgentEngine.kt`, `aksara-workspace`. | Host destination and stale revision regression, source buffer and debugger fixtures, earlier real host LSP evidence. Verify editor and task destination after switching profiles and after re-registration on Android. |
| D07 Developer Toolchain | Doctor and project tools run fixed, revision-bound disposable workloads through the existing supervisor. The signal workload previously sent SIGTERM before its child was ready. It now waits for the child to install its handler and acknowledge startup. `aksara-doctor`, `aksara-workspace`, `CortexNativeAgentEngine.kt`. | All 14 fixed revision-bound workloads passed on Linux, including Go, Rust, Java and CMake. Existing real host Pyright, TypeScript LSP and Python DAP evidence applies. Test bundled language tools on Android and the intended SSH machine. |
| D08 Tools, Skills, Vault and MCP | Named local managed jobs can opt in to the existing Android Vault with exact active-profile revalidation. Vendor tool receipts and project Skills discovery use their existing engines. Code opens the existing manual MCP review and execution surface. `CortexProfileVault.kt`, `CortexSshManager.kt`, `CortexNativeAgentEngine.kt`, `McpAdaptiveContent.kt`, `McpIntegrationService.kt`. | Local synthetic Vault transport passed and refuses SSH. Six of eight public credential-free MCP calls passed over the network from Linux. Exa and Cloudflare Docs rejected initialization and OAuth metadata with HTTP 403. App-keystore, authenticated connector and live provider tests require credentials. Android MCP registration and authorization stay in the app. Vendor agents use their own destination-owned MCP configurations. An automatic bridge from vendor agents into app-owned connectors would require an explicit scoped delegation and data-sharing contract. |
| D09 Resources | Reused one foundation verification per health refresh, bounded captures, reclaimed removed-profile state, and added a one-shot Android app PSS snapshot in System Monitor. `CortexAgentRuntime.kt`, `CortexSshManager.kt`, `CortexPreviewScreen.kt`, `aksara-supervisor.py`. | Paired Linux figures below. App PSS, child CPU, disk, idle, cleanup and concurrency measurements on ARM64 require the candidate APK. The app PSS snapshot excludes Ubuntu child processes. |
| D10 Execution and Recovery | Named runs persist an uncertain outcome before dispatch and a terminal receipt marker on verified completion. Recovery reports the last acknowledged session and preserves OpenCode mode. Approval publication is owned by the running job. `aksara-workspace`, `CortexSshManager.kt`, `CortexNativeAgentController.kt`. | Host forced incomplete turn, explicit resume metadata and owned-process cleanup tests. Android process death, app switching, connection loss and loss of foreground service need device acceptance. |
| D11 Shared Lifecycle | Existing controller, service, Dynamic Island and cancellation inbox own engineering activity. MCP uses its existing modal. `AksaraWorkspaceNavigation.kt`, `CortexNativeAgentController.kt`, `CortexPreviewScreen.kt`. | Source and Forge checks, host cancellation and preserved shared contracts. Foreground service continuity, Dynamic Island timing, notifications, compact layout, focus and Light/Dark rendering require the APK. |
| D12 Self-Diagnostics | Doctor separates executable discovery from executed checks. SSH separates registration, TCP and identification. The selected workspace can verify fixed workloads and report an exact exit. `CortexPanelProbe.kt`, `aksara-doctor`, `aksara-workspace`. | Host refusal, banner timeout, successful transport and workload tests. Termux evidence must come from the Android device. |
| D13 Security and Permissions | Strict pinning, local-only Vault admission, revision/profile-bound checkpoint namespace, bounded decision and receipt handling, no retry or fallback on unknown outcomes. `aksara-workspace`, `aksara_approval_decision.py`, `CortexProfileVault.kt`, `CortexNativeAgentEngine.kt`. | Linux wrong-key and stale-revision refusal, wrong-session and replay rejection, local synthetic credential redaction, SSH Vault rejection. Trust the local project's agent configuration before using Vault credentials. App-owned connectors retain argument schema, destination, registration revision and user consent. Verify Android Keystore and live tool permissions before acceptance. |
| D14 Forge Verification | Exact-commit Kotlin PSI reports, targeted suites and preserved existing CI routes. No cache recipe, workflow or release governance changes. `forge/kotlin-ast`, `forge/forge.cjs`, `.github/workflows/android-source-check.yml`, `.github/workflows/aksara-cortex-preview.yml`. | Forge, repository regressions, Global UI source audit and host evidence recorded in the draft. Exact-HEAD Android checks and APK QA remain external gates. |

The public Linux MCP smoke returned read-only results from Context7, DeepWiki, Microsoft Learn, OpenAI Docs, AWS Knowledge and Hugging Face. Exa and Cloudflare Docs returned HTTP 403 during initialization and OAuth resource discovery. The harness used credential-free fixed queries. It did not exercise the Android dialog or an authenticated provider session.

Inspection of the health refresh bounds the change to one preparation pass over 25 foundation scripts per two-agent refresh. The previous path performed two passes. The packaged script files in this candidate total 238,967 bytes. This comparison measures verification work from source and file sizes. Android elapsed time, disk I/O and memory remain device measurements.

### Final selector acceptance

The three existing fallback entry points are OpenCode, Hermes Agent and Aksara Local outside a named project. Named projects already offer these capabilities through one workspace, the same backend engines and explicit reviews. Retire a fallback only after the corresponding test row passes in the exact APK with authorized providers. Include its setup or Vault settings, task execution, approvals, tool receipts and explicit continuation. Keep the Ubuntu Home terminal.

### Device and live checklist

1. Install the QA artifact on Android 16 ARM64 with a fresh Ubuntu setup and an existing upgraded setup. Run Doctor child execution and the named runtime, GitHub CLI, package and toolchain workloads.
2. Verify the independently pinned Termux host in Cortex HUB. Capture the transport stage if it fails. On a separate authorized host, verify key and password authentication, routing, SFTP hashes, both tunnels and explicit reconnection.
3. Run OpenCode in Build and Plan, Hermes in managed and interactive mode, and Adaptive routing in both local and SSH projects. Confirm the displayed backend and provider, actual tool output, a denied approval, cancellation and explicit resume.
4. Activate an Android Vault profile and run a local request through it. Switch profiles and confirm recovery only offers the matching session. Use approved account credentials and registered MCP tools to test the existing in-Code approval surface with a harmless read.
5. Edit a disposable local and remote project, verify Git and language symbols, and hit a debugger breakpoint. Change a project registration and verify that a stale buffer or task cannot be dispatched to its successor.
6. Switch apps with a running task and terminal, disconnect the network, then test process death and explicit recovery. Verify keyboard and planned terminal focus, session ownership, Dynamic Island and Android notifications.
7. Record before/after app PSS and CPU, runtime child CPU, disk, idle and post-cancellation state under matched device conditions. Check compact and large layouts, Light and Dark, modal focus, keyboard and scrolling.

## Functional parity gates

| Capability | Available path at baseline | Evidence required before removing selector |
| --- | --- | --- |
| Cortex Ubuntu and projects | Native Bash, Termux PTY, named local/SSH shell and inspector, editor, Git, LSP/DAP, SFTP and forwarding CLI | Fresh and upgraded device, PTY and resource behavior, local and SSH projects in one user flow. |
| OpenCode | Native managed stream and interactive CLI, provider settings, approvals, project work and resume | Live approved coding task with actual file diff, tool receipt, permission deny/allow, cancellation and explicit session resume. |
| Hermes Agent | Native and interactive Hermes, pinned stream bridge, provider configuration, skills and project tools | Live approved tool and skill workload, policy choices, cancellation and explicit resume. |
| Aksara Local | Existing Adaptive Router and native controller with eligibility and session pinning | Explicit and automatic routes, unchanged Main Chat, route refusal on unavailable or mismatched configuration, no destination changes. |

## Upstream research ledger

References informed compatibility checks and design. No upstream code, binaries or dependencies were added to the APK.

| Revision or dated source | License | Finding and adoption |
| --- | --- | --- |
| [Cortex pinned](https://github.com/ssfuisu/cortex/tree/8f0c2c9408738c95c31bb5fcf73a4d419f15b054), [1.30.3 comparison](https://github.com/ssfuisu/cortex/tree/58bb191b290e4ddbec6127e2e74d92f3a3eece34), [issues #95](https://github.com/ssfuisu/cortex/issues/95) and [#90](https://github.com/ssfuisu/cortex/issues/90) | Apache-2.0 | Inspected environment, file/link and socket hooks and changelog. Port 8022 has no demonstrated redirection in the pinned source. DNS, low-port and UNIX socket hooks deserve separate tests. Keep the verified pin pending Android evidence. |
| [Linux ELF loader](https://github.com/torvalds/linux/blob/c7e6e95444f8ce006354c276220cbcf1948d086a/fs/binfmt_elf.c), [glibc loader mirror](https://github.com/bminor/glibc/blob/04e750e75b73957cf1c791535a3f4319534a52fc/elf/rtld.c), [Ubuntu resolute OpenSSH packages](https://launchpad.net/ubuntu/resolute/+source/openssh) | Linux GPL-2.0-only project with file-level terms, glibc LGPL family with file-level terms, OpenSSH package notices | Retain existing ELF/interpreter admission and Ubuntu package ownership. The Ubuntu archive lists the 10.2p1 line and its security revisions. The device patch level is open. |
| [Termux TerminalSession](https://github.com/termux/termux-app/blob/29e2f153cbc2434c7a448b16125cd800889ccf15/terminal-emulator/src/main/java/com/termux/terminal/TerminalSession.java), [Termux OpenSSH recipe](https://github.com/termux/termux-packages/blob/da55d720b5ea673214d613557aec1dcda70fa8f2/packages/openssh/build.sh), [TermFold](https://github.com/Bibarud/TermFold/tree/4769ad5a19c77e12295446ba8ac76f022c9ac87b), [Z2Term](https://github.com/orgsonai/z2term/tree/68cb8e42c0e0780fa0dfb9b22a5815c60d280073) | Termux app GPLv3-only, Termux OpenSSH recipe follows package licensing, TermFold Apache-2.0, Z2Term GPLv3 | Terminal session owns the PTY and resize. Termux packages OpenSSH separately. Folder/session and SFTP patterns inform the existing project model. |
| [Android process lifecycle](https://developer.android.com/guide/components/activities/process-lifecycle) updated 2026-11-19, [foreground services](https://developer.android.com/develop/background-work/services/fgs) updated 2026-12-04 | Android developer site content license | Android can terminate the process. Foreground service restrictions and restart behavior require device checks. Keep existing Android service and explicit resume. |
| [OpenSSH Portable](https://github.com/openssh/openssh-portable/tree/4b7c22698f82b390cd777d32204b286a5b7ce5d2), [manual index](https://www.openssh.com/manual.html), [RFC 4253](https://www.rfc-editor.org/rfc/rfc4253), [RFC 4252](https://www.rfc-editor.org/rfc/rfc4252), [RFC 4254](https://www.rfc-editor.org/rfc/rfc4254) | OpenSSH BSD-style per-file licenses, RFC publication terms | KEX starts with identification before host authentication. User authentication and connection channels are separate stages. Keep existing OpenSSH, PTY, SFTP and forwarding implementation. |
| [OpenCode](https://github.com/anomalyco/opencode/blob/c542d43e5a345dab54128787c1b1b706686704b4/packages/cli/src/acp/agent.ts), [OpenCode docs](https://opencode.ai/docs/), [pinned Hermes](https://github.com/NousResearch/hermes-agent/blob/8fc0374447313e276f6b9a2764bfc750190c966a/hermes_cli/stream_json.py), [ACP v1](https://github.com/agentclientprotocol/agent-client-protocol/blob/6cfd016aa671d049c7ae35a0354f09b68168050c/schema/v1/schema.json), [MCP](https://github.com/modelcontextprotocol/modelcontextprotocol/tree/e913a6032fb7dcb9862ddf25953f07cbc6f2c563) | OpenCode and Hermes MIT, ACP Apache-2.0, MCP in transition from MIT to Apache-2.0 with component-specific terms | Preserve vendor session events and terminal results. ACP informs permission and session routing. Existing tool authorization remains authoritative. |
| [GitHub CLI](https://github.com/cli/cli/blob/b54f7a3bde50df3c31fdd68b638a0c0378a0ad58/pkg/cmd/repo/setdefault/setdefault.go), [LSP 3.17](https://github.com/microsoft/language-server-protocol/blob/92a229db0487739e0fbfccb604c6faf5118ac999/_specifications/lsp/3.17/specification.md), [DAP](https://github.com/microsoft/debug-adapter-protocol/blob/c2b9bdfe9825ce33ae80a9174419c942d14f3133/debugAdapterProtocol.json) | gh MIT, LSP docs CC BY 4.0, DAP docs CC BY 3.0 US and code MIT | Retain the gh 2.46.0 safeexec compatibility build, existing version/child workload distinction, LSP document positions and DAP initialize/breakpoint/step/stack sequencing. |
| [clangd](https://github.com/llvm/llvm-project/blob/acc445f7ddcac1dad188ef9dde625aef71dc0f3c/clang-tools-extra/clangd/README.md), [Pyright](https://github.com/microsoft/pyright/tree/c952004ff3de3caeebb5d9a46666633f94545551), [debugpy](https://github.com/microsoft/debugpy/tree/24bb594eb5ceb448d2e2231cdc65b1d5fa2fda59) | LLVM Apache-2.0 with LLVM exceptions, Pyright and debugpy MIT | External language tools belong on the execution target. Avoid adding APK dependencies. Host DAP exercised debugpy 1.8.22. |

## Verification and acceptance

| # | Behavior | Current evidence |
| --- | --- | --- |
| 1 | Ubuntu initialization and install regression | Founder baseline on Android 16 ARM64, Ubuntu 26.04.1 LTS. Host bootstrap fixtures passed. Candidate physical installation pending. |
| 2 | Native command execution | Founder baseline Bash/Coreutils, Python, Node, exit 127 and recovery. Host shell and argv fixtures passed. Candidate device unverified. |
| 3 | PTY and password input | Host OpenSSH PTY, input and encrypted-key passphrase passed. SSH account password prompts and Android input unverified. |
| 4 | SSH registration and persistence | Host file and stdin registration, independent profile reload, concurrent duplicate and bounds passed. Android initial registration failed, candidate pending. |
| 5 | Authentication and pinning | Host independently verified fingerprint, accept and wrong-key denial passed. Android and independent host pending. |
| 6 | Remote commands | Host called the real SSH server, verified working directory and exit 19. |
| 7 | SFTP checksum | Host put/get and SHA-256 matched. |
| 8 | Local and reverse forwarding | Host real socket data passed in both directions and listeners closed on cancellation. |
| 9 | Local/SSH isolation | Host named project cwd, immutable revisions, and stale replacement checks passed. Android editor-and-composer isolation pending. |
| 10 | OpenCode parity | Bridge behavior and historical fixture evidence. Live end-to-end parity open. |
| 11 | Hermes parity | Bootstrap, bridge and approval fixtures. Live end-to-end parity open. |
| 12 | Aksara Local parity | Founder baseline real terminal tool exit 0. Candidate routing and live workload pending. |
| 13 | Tools, Skills, MCP | Current source path and protocol fixtures. Authorized end-to-end execution pending. |
| 14 | LSP | Current embedded editor client returned real symbols from Pyright 1.1.407 and TypeScript Language Server 5.1.3 with TypeScript 5.9.3. Historical #178 covers additional servers. Android evidence remains open. |
| 15 | Debugger | Host debugpy breakpoint, next, locals and stack passed. Android and C/C++ candidate pending. |
| 16 | Cancellation and cleanup | Host supervisor tests and tunnel closure passed. Android process accounting pending. |
| 17 | Background and recovery | Founder install continuity and host explicit reconnect. Android candidate process-death and backend resume pending. |
| 18 | Resource measurements | Paired host registration measurements below. PSS and Cortex child CPU on device pending. |
| 19 | Dynamic Island | Founder baseline install continuity and active runtime notification. Candidate shared lifecycle and render pending. |
| 20 | Global UI compliance | Run existing source gate. Manual and physical visual evidence remain pending. |

### Paired host registration

Linux x86_64, local registration against the same generated ED25519 public key, 20 observations per version after two warmups. Runs alternated baseline and candidate order. Wall and CPU measure command startup through exit. CPU includes child work. Peak PSS and RSS are sampled for the launcher approximately every 3 ms, then reported as medians. Disk describes 22 registrations including warmups. Files are temporary. The local workload contacted no SSH server.

| Measurement | Baseline | Candidate |
| --- | ---: | ---: |
| Median elapsed | 42.05 ms | 48.99 ms |
| Median CPU | 39.77 ms | 43.58 ms |
| Median sampled peak PSS | 10,358 KiB | 10,872 KiB |
| Median sampled peak RSS | 12,664 KiB | 13,184 KiB |
| Logical profile-store bytes | 5,544 | 5,544 |
| Allocated file blocks | 90,112 bytes | 90,112 bytes |

The candidate used one additional empty lock file and had modest host runtime overhead. This comparison covers host profile registration. Android bootstrap, APK startup and Android idle resource use remain unmeasured.

### Paired host process supervision

Linux x86_64, 20 alternating samples per version after two warmups. The prior SSH milestone supervisor is the baseline. Median wall and child CPU cover the supervisor and its `/bin/sleep` workload. The candidate checks for a short child exit within the existing first polling interval, then keeps the previous long-job polling cadence and owned-tree cleanup.

| Workload | Baseline wall / CPU | Candidate wall / CPU |
| --- | ---: | ---: |
| 30 ms child | 188.63 / 35.06 ms | 79.69 / 35.92 ms |
| 400 ms child | 487.06 / 37.50 ms | 486.02 / 35.68 ms |

### Reproduction and device handoff

- `node --test tests/cortex-workstation.test.cjs` exercises registration, a fragmented banner, TCP refusal, post-connect timeout, revision-bound dispatch and cancellation fixtures. `CORTEX_TEST_PYTHON=/path/to/python-with-debugpy` enables the real Python breakpoint workload in that suite.
- `python3 android-native/ci/test-cortex-ssh-loopback.py` uses host OpenSSH in a temporary directory under the current user's home to satisfy StrictModes. It runs real pinning, PTY, encrypted-key master and dispatch, SFTP, both forwarding directions and reconnect. It uses no installed SSH account password or independent server.
- The closure run executed all 14 `aksara-workspace verify NAME TOOL --revision REVISION` workloads on Linux x86_64. The prior host limitations were resolved with isolated test-only Go 1.25.0, Rust 1.90.0, CMake 3.31.10 and the installed OpenJDK 21.0.13 compiler module. The shipped Ubuntu ARM64 toolchain remains subject to device execution.
- Verify fresh and upgraded installation on the exact candidate. In **Cortex HUB → SSH**, register the existing Termux host with the independently confirmed fingerprint, then verify the connection and capture the stage if it fails. Exercise account password and encrypted-key input through the terminal.
- With an authorized independent server, exercise the disposable workspace and parity workloads, including wrong-key refusal, reconnect, SFTP, both tunnel directions, LSP and debugger. Exercise app switching, navigation, network interruption, process death and explicit recovery while observing Dynamic Island and native notifications. Capture comparable idle, active and background process and storage readings. Repeat the visual checks after the shared lifecycle PR becomes available.

## One Terminal, one input (PR #259)

The bottom composer no longer carries Tasks or Execution Environment shortcuts, and no selector replaces
them. The main input reaches the shell unless the shell itself could not start it:

- The interactive Bash (`aksara-signature-terminal`) writes `$CORTEX_ROOT/tmp/aksara-shell-state`: `busy`
  from `PS0` while a command runs, and `idle`, `cwd:<dir>` plus its own aliases and functions from the
  prompt hook.
- Where input goes is decided from evidence, never from how it reads (`CortexComposerRoute`). No wording,
  language, keyword, word count or punctuation is involved. In order:
  1. **A program is running, or the shell has not reported**: the program or shell always gets the input.
  2. **Bash could not start the first command** (not on the guest PATH, not a builtin, keyword, function or alias,
     or an unterminated quote after a program name): a task.
  3. **Every command can start and every word is accounted for**: it is shell syntax (options and their value,
     quotes, expansions, globs, assignments, numbers), a path, URL or file name, an existing file, stands inside a
     closed script construct (heredoc, `do … done`, `if … fi`, function body), or the program recognises it. For
     the last, `aksara-command-evidence` asks the program's own Bash completion in the shell's directory: Makefile
     targets, Git subcommands and refs, package names. The typed command never runs for this, and only plain words
     are passed. Shell input, no AI request.
  4. **Some word is accounted for by nothing**: `make the button blue`, but equally `mkdir notes`. No local rule can
     separate these, so the line is held, both choices appear at once, and the AI provider selected in Aksara
     (Adaptive, personal key or ChatGPT plan) gets one request (`CortexIntentReader`). A clear answer acts only if
     the text is unchanged and, for a command, the shell is still at its prompt. A task still needs Approve Execution.
- Offline, Data Sharing off, protected text, no provider, a malformed or an unsure answer: the two buttons stay and
  nothing runs until one is pressed. Commands under 2 and 3 never need a network. A "Run in Terminal" answer is
  kept for the same line until the app closes.
- The task runs in the environment the Terminal is in: a registered local project when the shell's
  working directory is inside it (registration: `aksara-workspace local NAME PATH`, removal:
  `aksara-workspace remove NAME`), otherwise the shell's own directory on the native agents. Its timeline appears
  inside the Terminal workspace. Remote SSH projects keep the existing SSH entry of Cortex HUB.
- Every Cortex HUB entry needs the installed workstation; until setup completes the Hub shows only the
  runtime setup entry.

Trade-offs:

- Classification is not perfect. An instruction whose every word the program recognises (`make clean docs` with both
  as targets) is shell input, as Bash would read it. A misspelt program name is a task, which waits for approval.
- A real command with a new bare name (`mkdir notes`, `npm install react`) costs one AI request or one press. Written
  as `mkdir ./notes` or `npm install -D react` it runs at once.
- The held line and its unrecognised words go to the provider; no history, files, output or directory do. Text with
  credentials is never sent.
- Completion can evaluate what Tab would: `make` reads the Makefile in the current directory. The lookup is limited to
  2.5 seconds; without an answer the line is simply not settled by it.
- Bash waiting for the rest of an unfinished command (its `>` prompt) still reports the last idle state.
