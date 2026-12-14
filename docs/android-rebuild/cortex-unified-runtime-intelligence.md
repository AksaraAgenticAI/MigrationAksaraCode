# Cortex Unified Engineering & Runtime Intelligence

Engineering owner Codex · Product owner Shaiful Ridhwan · Architecture and UI coordination ChatGPT.

Base `5add7b7d3087367925d741e85be18f95cd662d30`, the fetched and GitHub-confirmed `main` tip after [PR #190](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/190). [PR #178 and its file inventory](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/178/files) document the earlier project integration. The [pinned workspace handoff](https://github.com/AksaraAgenticAI/MigrationAksaraCode/blob/5add7b7d3087367925d741e85be18f95cd662d30/docs/android-rebuild/cortex-unified-workspace.md) retains historical ARM64 QEMU, host SSH, LSP, DAP and agent evidence at its original revisions. The current source and this PR's verification determine current status.

## Implementation contract

- One Cortex Ubuntu workspace inside Aksara owns execution. Preserve Ubuntu 26.04 ARM64, the attested Native ELF Loader, provisional compatibility fixes and working installation. A native change requires a demonstrated limitation, a verified pin and attestation, and relevant independent reproduction.
- Make the selected local or SSH project and requested capability explicit before admission. Keep project revision, provider, approval policy and upstream session identity bound through execution. A remote failure requires explicit correction or reconnection. Cancellation and uncertain interruption require explicit investigation before replay.
- Move the existing shell, OpenCode, Hermes and Aksara Local capabilities into the shared workspace without cloning engines, tools, memory, permission flows or session stores. Remove external selectors after proving parity for managed and interactive workflows, skills and MCP, provider settings, approvals, tool output, cancellation and explicit recovery.
- Keep noninteractive jobs separate from the existing terminal PTY. SSH credentials remain local to the client that uses them. Validate the public server key independently and keep strict checking for OpenSSH operations. Use the registered destination for remote file operations, tools and agent approvals.
- Reuse Dynamic Island and Android native notification ownership from the shared runtime. The global color and lifecycle PR is on hold during Cortex engineering. Keep global UI components, Sara, Chat | Code, Main Chat, Askesis and release governance under their existing owners.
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

Aksara Local reuses the existing deterministic routing policy inside a named project. The proposed backend is visible before dispatch and stays pinned until **Start New Project Session**, including when the previous outcome is unknown. A failed route provides no permission to try another destination or backend. Named tasks use the destination's existing CLI configuration. Android Vault profiles still belong to the existing native panels. Those panels, the Ubuntu Home terminal, and the external capability selector remain available during parity verification.

The existing managed approval bridge now also covers local named-project runs. The decision passes through the same revision-bound workspace command used for SSH and checks the admitted job and session. Named tool receipts expose tool identifiers, statuses and reported exit codes. The workspace skill browser reuses one bounded discovery routine in both legacy and named views, including for SSH. A discovered file or vendor tool receipt does not establish a live MCP or skill outcome. The Android-owned MCP catalogue and provider-owned configurations retain their existing authority and consent flows.

Project shell, agent and verification jobs publish through the existing controller, Dynamic Island and Android foreground service. A shell workload uses the existing Ubuntu activity label. The project controller keeps legacy session checkpoints separate and publishes an unknown outcome when cancellation cannot confirm termination. Stopping the runtime cancels pending profile inspection. Prompt input is redirected from an app-private file that is unlinked after launch, avoiding a blocking pipe write ahead of the watchdog.

Revision-bound verification runs fixed, disposable workloads through the selected project's supervisor and existing SSH authentication. **Project Files → Verify Toolchain** is the Android entry point. The terminal equivalent is `aksara-doctor --project PROJECT REVISION TOOL`. This runs a workload and checks the receipt, rather than inferring availability from a binary name.

On a registered profile, **Verify Connection** checks the existing pinned noninteractive workspace route. A follow-up transport diagnosis can accompany exit 255. For deliberate transport-only diagnosis, use `aksara-doctor --ssh PROJECT REVISION` with the revision from `aksara-workspace profiles`. The probe sends a standard SSH identification string, reads bounded banner data and closes before authentication. A later follow-up can see a different network condition than the original connection. Keep strict host verification enabled.

Registration stores addresses, project directories, public pins and optional identity paths in private profiles. Private key material and passwords stay in OpenSSH's existing path. Diagnostics render fixed strings and integers. The profile lock protects cooperating writes. The app-private Ubuntu environment shares the app identity and is not a confinement boundary against arbitrary commands running under that identity. SSH commands inherit the authorized remote account's access. Project-relative source operations and agent approval forwarding retain their existing path and revision checks. No new network service or inbound listener runs in the app.

## Implementation matrix

| ID | This branch | Remaining acceptance or engineering |
| --- | --- | --- |
| D01 | Added one named workspace picker and composer for local and SSH. Preserved Ubuntu Home and legacy panels. | End-to-end parity before selector retirement. |
| D02 | Reviewed loader pin, child resolution, hard-link compatibility and socket hooks. Avoided profile hard-link dependence. | Android loader and child workload comparison, including bundled gh, followed by evidence-backed native decision. |
| D03 | Split registration and network outcomes, removed guest temporary key pathname, verified host OpenSSH with strict pins. | Founder Termux transport, password/encrypted-key prompt, authorized independent remote host, interruption and reconnection on Android. |
| D04 | Connected the selected SSH workspace to the existing PTY for authentication, shell and SFTP. Host PTY and supervisor tests exercised input, an encrypted-key passphrase, exit and cancellation. | Android IME, resize, ANSI, password, Ctrl+C, concurrent and background terminal sessions. |
| D05 | Added explicit and adaptive capability routing within named projects, Build/Plan mode, and revision-bound approval for both managed destinations. | Live managed and interactive parity for all three capabilities, including native Vault provider parity. |
| D06 | Shared source browser, editor, Git, disposable workload directories and session recovery across named local and SSH projects. Rejects replacement symlinks in local project paths. | Verify stale buffers and destination changes on Android. |
| D07 | Wired existing fixed workloads into the selected project's toolchain UI and Doctor. Kept real host language server and debugger evidence. | Current Android compiler, package-manager and LSP workloads for supported targets. |
| D08 | Shared scoped skill discovery, vendor tool receipts and the established approval inbox across named local and SSH. | Live authorized skill/MCP execution and independent endpoint acceptance. |
| D09 | Measured supervisor startup latency on paired host workloads. Redirected project prompts without waiting on a stdin pipe. | Android startup, steady and idle CPU, PSS, disk, orphan and parallel cleanup measurements using comparable builds. |
| D10 | Existing installation continuity retained. Explicit checkpoint selection avoids replay. | Process-death, app switching and network-interruption device acceptance. |
| D11 | Both project entry points use the existing controller's cancellation registration and lifecycle publisher. Ubuntu shell and verification reuse the same activity and service. | Physical Dynamic Island/notification validation. |
| D12 | Added bounded transport probe to workspace launcher and Cortex Doctor, with sanitized operation diagnostics. | Android stage evidence for the founder's failure and coverage for remaining agent/tool diagnostics. |
| D13 | Retained strict pinning, independent fingerprint confirmation and approval binding. Serialized profile writes and blocked implicit environment change. | Wrong-key, stale revision, credential and approval replay checks across Android and an authorized independent target. |
| D14 | Used Forge plan and existing tests and CI. Recorded exact base, evidence boundaries and checkpoint. | Final candidate gate and physical verification; record exact HEAD and CI snapshot in the draft. |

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
- The host `aksara-workspace verify` workloads passed for runtime, dpkg, gh, Python, Node, Git, C, C++, FFmpeg and networking. The host Go executable did not support the required command. Cargo, javac and CMake were unavailable on the host. The shipped Ubuntu toolchain remains subject to Android execution.
- Verify fresh and upgraded installation on the exact candidate. In **Cortex HUB → SSH**, register the existing Termux host with the independently confirmed fingerprint, then verify the connection and capture the stage if it fails. Exercise account password and encrypted-key input through the terminal.
- With an authorized independent server, exercise the disposable workspace and parity workloads, including wrong-key refusal, reconnect, SFTP, both tunnel directions, LSP and debugger. Exercise app switching, navigation, network interruption, process death and explicit recovery while observing Dynamic Island and native notifications. Capture comparable idle, active and background process and storage readings. Repeat the visual checks after the shared lifecycle PR becomes available.
