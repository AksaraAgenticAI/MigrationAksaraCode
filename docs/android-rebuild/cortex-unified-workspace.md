# Cortex workspace handoff

Baseline `39ca75405dc7e7d1fbe0dbf5fdbe3dd205039417` (PR #177). The original terminal batch at `bb67118` is retained. The broader Android workstation acceptance remains open.

## Use from the Cortex terminal

```bash
mkdir -p "$HOME/projects/demo"
aksara-workspace local demo "$HOME/projects/demo"
aksara-workspace run demo git init
aksara-workspace verify demo git
aksara-workspace agent demo opencode
```

Obtain the server's public SSH host key file and confirm its fingerprint with the operator over a trusted channel. Never use the user's login public key as the host pin. Replace the example values below. Omit --identity to use OpenSSH's terminal password prompt. Use an encrypted identity in private storage.

```bash
aksara-workspace ssh lab /srv/project developer build.example.org ./host_ed25519.pub --identity "$HOME/.ssh/id_ed25519"
aksara-workspace show lab
aksara-workspace list
aksara-workspace shell lab
aksara-workspace run lab git status
aksara-workspace run lab make test
aksara-workspace verify lab cpp
aksara-workspace agent lab opencode
aksara-workspace sftp lab
aksara-workspace forward lab 8080 3000
aksara-workspace reverse lab 9090 4000
```

Use separate terminals for concurrent sessions. Forward listens locally and reverse requests a remote listener. The first port listens and the second is the destination on the opposite host. Both request loopback, but server GatewayPorts policy can override reverse binding. Check the remote listener before using sensitive services. Ctrl+C closes a tunnel. Use SFTP put/get explicitly. Use shell for interactive input and run for argv-based jobs. Remote run disconnects stdin. Shell scripts require explicit `sh -c`. Remote commands require a POSIX login shell, interactive shell requires Bash. Verify uses a temporary directory on the selected machine and requires Bash and timeout. It transmits only the selected fixed test script and target path. Ordinary remote commands send their arguments. Keep secrets out of argv.

Profiles under ~/.local/state/aksara-workspaces contain the project directory, connection metadata, optional identity path and public host key. Registration never overwrites a name. Remove with `aksara-workspace remove lab` and re-register after independently verifying a key rotation. Removing a profile leaves public pin cache files and project data intact. Every connection rechecks the pin. No inbound service, password database, forwarded agent or automatic project sync. Reconnect explicitly after disconnect and inspect prior work before retrying. Commands can modify anything accessible to the selected account. A project directory provides context, not filesystem confinement. Use separate accounts for untrusted projects.

## Integration and evidence

CortexPreviewRuntime installs the new script via the existing checked asset refresh. Ubuntu 26.04 ARM64, attested ELF loader, Termux PTY, Android checkpoints, Browser, approval bridges, shared UI and package recipe remain in place. The Workstation already includes openssh-client. The existing cache fingerprint covers foundation assets, so this batch can cause a cache miss. No workflow, dependency or cache-key edits.

The original interactive launcher unconditionally changed to ~/agents/<agent>. Project mode retains the current directory under the same agent lock. Legacy panels still launch as before. Remote agent sessions explicitly invoke an already configured host CLI with a PTY. Provider settings, approvals and tools on that host belong to the remote user. The new project transport reuses the inspector and streams agent progress separately from the local Android composer. Remote gateway cancellation remains host owned. No automatic replay after disconnect.

Executable discovery formerly printed PASS for command lookup. It now says FOUND. Verify checks an actual result and process exit. The gh test resolves an explicitly configured local Git remote through gh repo set-default --view. The pinned build replaces safeexec to avoid Android SIGSYS during Go faccessat2 path lookup. The newer Cortex gosys.c contains syscall fallback changes absent in v1.29.1. A native update would require separate attested binary, bootstrap and device compatibility checks. Host results cannot settle the Android failure.

### Source samples

| Repository | Revisions inspected | Relevant evidence |
|---|---|---|
| ssfuisu/cortex | 8f0c2c9408738c95c31bb5fcf73a4d419f15b054 and 58bb191b290e4ddbec6127e2e74d92f3a3eece34 | Apache 2.0, hook/exec.c, gosys/gosys.c, 1.30.3 changelog and hook changes |
| termux/termux-app | 29e2f153cbc2434c7a448b16125cd800889ccf15 | GPLv3, TerminalSession resize, wait and shutdown |
| termux/termux-packages | da55d720b5ea673214d613557aec1dcda70fa8f2 | openssh/build.sh 10.6p2, BSD package with Termux dependencies |
| Bibarud/TermFold | 4769ad5a19c77e12295446ba8ac76f022c9ac87b | Apache 2.0, AcpSessions folder/session ownership |
| orgsonai/z2term | 68cb8e42c0e0780fa0dfb9b22a5815c60d280073 | GPLv3, SftpClient channel and streams |
| anomalyco/opencode | c542d43e5a345dab54128787c1b1b706686704b4 | MIT, packages/cli/src/acp/agent.ts session handlers |
| NousResearch/hermes-agent | 1eeaf656749b843caac22ab66e36b30e08dd4627 and pinned 8fc0374447313e276f6b9a2764bfc750190c966a | MIT, ACP edit approval scope and pinned update verdict |
| openssh/openssh-portable | 4b7c22698f82b390cd777d32204b286a5b7ce5d2 | BSD-style, sftp.c SSH subsystem invocation |
| cli/cli | b54f7a3bde50df3c31fdd68b638a0c0378a0ad58 and 402901daf95f1035868ff9b3ca73ed4e5a9c9e5c | MIT, setdefault view and safeexec dependency |

## Android project controls

In Code, open the chosen agent's settings, expand Advanced Settings and select **Local and SSH Projects**. The same picker appears before local agent installation when Ubuntu is ready. Register profiles with the terminal commands above. Selection affects the project controls only. Main Chat, the normal local composer and the existing queue retain their own routing.

- Choose a registration and check the displayed account, address, port and path. The editor, PTY and background operations pass its revision. Removing and recreating a registration invalidates existing buffers even if the name and path are reused.
- Project Terminal, Interactive Agent and SFTP use the existing Android terminal slots. For password or encrypted-key authentication from the editor, run `aksara-workspace connect lab` in a separate terminal and authenticate there. This opens a foreground OpenSSH master for that registration. Stop it with Ctrl+C. A fresh batch connection cannot ask for a password. An independent key that is usable without prompting also works. Private keys and agent credentials stay on the machine that uses them.
- Browse Source lists up to 150 supported paths. Alternatively enter a relative path. Files must be regular, single-link UTF-8 sources of at most 64 KiB. The reader rejects hidden, absolute, parent and symlink paths. Save Original requires confirmation and a matching original hash. It checks identity during publication. Save Copy remains a local artifact feature. Unsaved drafts live in the editor and can be lost on process death.
- Project LSP sends the buffer to the selected machine using the same versioned JSON-RPC client. Use diagnostics, symbols, completion, hover and definition navigation. Backends are clangd, gopls, rust-analyzer, pyright-langserver, typescript-language-server, lua-language-server, kotlin-language-server and jdtls. They must be installed and on PATH there. Capabilities vary by server. Project configuration and toolchains can execute code. Use trusted checkouts.
- Debug at Cursor launches a temporary snapshot. C and C++ use GDB/MI and support owned-process attach. Python uses the installed interpreter's debugpy adapter over stdio, requires a verified breakpoint and offers no PID input. Use step, continue, locals, stack and additional breakpoints. Close at the end. These are source-buffer sessions, not arbitrary launch configurations.
- For builds or tests choose **Switch to Shell Command**. Review the destination and command before sending. Commands run under Bash in the project. Use Project Terminal for interactive commands and long output. Use SFTP for explicit artifact retrieval.
- For a structured task select the agent, review the prompt and send explicitly. Local dispatch uses the managed headless launcher. Android SSH dispatch requires the matching Cortex managed agent launcher and bridges installed under /usr/local/bin on the host. Configure the provider on that host. Acknowledged session IDs are recorded separately by profile revision and backend. **Select Last Project Session** restores an ID without replaying the task. A checkpoint does not prove completion. After a disconnect inspect the project and its agent session before resuming. Terminal interaction is available for vendor permission prompts. Headless runs follow the installed CLI permission policy. For managed SSH jobs, the existing Android approval dialog displays the destination. Decisions go through the same pinned profile to the admitted remote job's inbox. The bridge validates the request nonce and offered policy before applying a decision. Plain CLI and interactive sessions continue to use their own permission handling.

### Boundaries and recovery

A profile revision binds the registered connection and project path. It cannot protect against a compromised server, changed directory contents or a malicious process with the same account. Registration and the public pin cache are in app-private HOME. Project dispatch requires Python 3 on the destination and runs the packaged supervisor there, using a canonical directory lock shared by cooperative clients. Jobs on independent machines have independent locks. Do not assume SSH transport loss terminates an independently detached service. On exit 75, inspect the active operation before retrying. On exit 255 verify address, host pin, login and master connection from the terminal. Do not remove host verification to reconnect.

The old process-capture deadline started after a blocking stdin write. It now covers that write via communicate. The nested cancellation regression also assumed three Python processes initialized and installed a signal handler within 500 ms. Its readiness check now proves that the signal-ignoring process is alive before cancellation. A separate exercise retains the half-second capture deadline. A blocked 2 MiB pipe has its own regression. The original missing marker alone could not establish a leaked process.

### Verification after the first PR revision

| Environment | Executed evidence |
|---|---|
| Host Linux x86_64 | Four concurrent copies of the eight process-capture cases passed. Actual rust-analyzer returned a symbol from a Rust snapshot. Kotlin/JUnit exercised malformed ELF headers. The same validator accepted Ubuntu Bash, glibc and an ARM64 sample, and rejected mutated loader headers and truncations. |
| OpenSSH loopback, same Linux machine | Pinned batch and control socket sessions, PTY exit 19, SFTP project path, conflict exit 75, disconnect cleanup and reconnect. The embedded reader, revision-checked save and stale-write refusal ran over SSH. Real clangd returned diagnostics, symbols, cross-file definition, hover and completion. GDB 16.3 hit a C breakpoint, stepped to 23 and returned a stack. debugpy 1.8.22 hit a Python breakpoint, stepped from 1 to 42 and returned a stack. |
| ARM64 QEMU user mode | Verified v1.29.1 arm64 APK digest `c4676574a076e8485e5ead979edb7addc604f90c6c847838293a9b03041cb42a`. Ran its libcortex-exec.so with Ubuntu 26.04.1 ld-linux-aarch64.so.1 and Bash 5.3.9. Exit 23 propagated. With the shipped hook preloaded, Bash read Ubuntu os-release. ARM64 apt-get simulated a two-package local dependency plan. ARM64 dpkg installed both real fixtures into an isolated root, refused premature dependency removal, then purged both. Host dpkg-deb built the fixtures and child helpers can be host binaries under QEMU. No Android, online APT or complete ARM64 toolchain claim. |
| Controlled protocol fixtures | Both backend parsers, local versus SSH argv, missing final result, mismatched session, checkpoint recovery and deletion. No inference or live provider use. |

The production loader remains pinned. Candidate selection previously accepted any regular file inside the root. It now checks the ELF identity, byte order, ABI, executable entry range, program table and load bounds. The loader check follows the pinned runner's MAX_PHDRS of 64. A malformed or looping candidate does not prevent consideration of the next candidate. No binary downloaded during the investigation was added to the app.

### Additional source assessment

- Linux `fs/binfmt_elf.c` at `c7e6e95444f8ce006354c276220cbcf1948d086a` and the glibc mirror `elf/rtld.c` at `04e750e75b73957cf1c791535a3f4319534a52fc` informed ELF program-header checks and the retained --argv0 contract.
- ACP v1 schema at `6cfd016aa671d049c7ae35a0354f09b68168050c` and TermFold AcpClient distinguish session events, cancellation and permission requests. OpenCode's noninteractive.ts can reject prompts. Hermes stream_json.py emits a session and terminal result. The adapter keeps the native protocols distinct and requires terminal evidence.
- Microsoft LSP 3.17 at `92a229db0487739e0fbfccb604c6faf5118ac999` and DAP schema at `c2b9bdfe9825ce33ae80a9174419c942d14f3133` informed document positions and debugger initialize, launch, breakpoint configuration and disconnect ordering.
- Release snapshots included Cortex 1.30.3, Termux app 0.118.3, TermFold 2.4.9, Z2Term 1.2.40, OpenCode 2.5.1, Hermes 1.0.2 and gh 2.107.0. OpenSSH portable version.h identified 10.6p2. No upgrades adopted. Cortex issues 95 and 90 concern intermittent APT networking and ARM64 Clang. They are upstream reports, not reproduced Android findings. Termux TerminalView handles IME connections. Z2Term KnownHosts, KeystoreCrypt and PortForwarding illustrate a separate credential and transport implementation. This integration keeps OpenSSH and interactive authentication.
- Remaining compatibility evidence requires physical Android, authorized independent SSH and live provider runs. Kotlin AST and direct host tests do not exercise the assembled Android UI, system process killing or SELinux. Full language coverage across all listed servers and feature parity across upstream agent releases have not been established.


### Owner acceptance still required

- Fresh and upgraded Android ARM64 install, restart, low storage and interrupted dpkg recovery. Verify signed payload, install/remove a disposable package, then run each verify workload on Ubuntu. Check gh child execution and Android diagnostics.
- Exercise PTY resize, IME, clipboard, concurrent shells, foreground notification, cancellation, background restrictions and process death. Verify project persistence and no stale success state.
- Test an authorized independent server with password, encrypted key, wrong key, changed key, missing directory, SFTP checksums and both tunnels. Check DNS, TLS, IPv6, network loss, Browser preview and explicit reconnection.
- Validate both agents against disposable repositories and approved providers. Confirm working directory, approval rejection, tool events, cancellation and resume. Test local LSP and debugger ownership. Repeat editor, structured agent, artifact transfer and debugger checks remotely. Test credential prompts in the interactive CLI, re-register a host and confirm that an older buffer cannot be sent.

### Targeted approval and language server verification

A loopback OpenSSH fixture accepted one matching approval decision and rejected a wrong session and a duplicate receipt. The existing OpenCode and Hermes bridge tests exercised their permission handling separately. Android UI interaction and live-provider decisions remain owner-deferred.

Real host symbol workloads ran through the existing editor LSP client for Pyright, TypeScript Language Server, gopls, Lua Language Server, Kotlin Language Server and JDT LS. The earlier clangd and rust-analyzer results still apply. JDT LS snapshot 1.65 required Java 25 in the fixture, while Kotlin Language Server 1.3.13 passed with Java 21 and exited with Java 25. TypeScript Language Server passed with workspace TypeScript 5.9.3. The tested TypeScript 7.0.2 package lacked the tsserver.js expected by the adapter. These checks cover opening a project file, requesting its symbols and shutting down the server. No server or JDK was added to the APK.
