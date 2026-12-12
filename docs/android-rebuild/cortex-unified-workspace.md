# Cortex workspace handoff

Baseline `39ca75405dc7e7d1fbe0dbf5fdbe3dd205039417` (PR #177). This is a terminal integration batch. The broader Android workstation acceptance remains open.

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
aksara-workspace agent lab hermes
aksara-workspace sftp lab
aksara-workspace forward lab 8080 3000
aksara-workspace reverse lab 9090 4000
```

Use separate terminals for concurrent sessions. Forward listens locally and reverse requests a remote listener. The first port listens and the second is the destination on the opposite host. Both request loopback, but server GatewayPorts policy can override reverse binding. Check the remote listener before using sensitive services. Ctrl+C closes a tunnel. Use SFTP put/get explicitly. Use shell for interactive input and run for argv-based jobs. Remote run disconnects stdin. Shell scripts require explicit `sh -c`. Remote commands require a POSIX login shell, interactive shell requires Bash. Verify uses a temporary directory on the selected machine and requires Bash and timeout. It transmits only the selected fixed test script and target path. Ordinary remote commands send their arguments. Keep secrets out of argv.

Profiles under ~/.local/state/aksara-workspaces contain the project directory, connection metadata, optional identity path and public host key. Registration never overwrites a name. Remove with `aksara-workspace remove lab` and re-register after independently verifying a key rotation. Removing a profile leaves public pin cache files and project data intact. Every connection rechecks the pin. No inbound service, password database, forwarded agent or automatic project sync. Reconnect explicitly after disconnect and inspect prior work before retrying. Commands can modify anything accessible to the selected account. A project directory provides context, not filesystem confinement. Use separate accounts for untrusted projects.

## Integration and evidence

CortexPreviewRuntime installs the new script via the existing checked asset refresh. Ubuntu 26.04 ARM64, attested ELF loader, Termux PTY, Android checkpoints, Browser, approval bridges, shared UI and package recipe remain in place. The Workstation already includes openssh-client. The existing cache fingerprint covers foundation assets, so this batch can cause a cache miss. No workflow, dependency or cache-key edits.

The original interactive launcher unconditionally changed to ~/agents/<agent>. Project mode retains the current directory under the same agent lock. Legacy panels still launch as before. Remote agent sessions explicitly invoke an already configured host CLI with a PTY. Provider settings, approvals and tools on that host belong to the remote user. Android structured events, gateway cancellation, LSP and debugger ownership are still local. No automatic replay after disconnect.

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

These are targeted samples. Wider protocol, kernel, glibc, distribution, historical and issue reviews remain incomplete. No upstream code imported.

### Owner acceptance still required

- Fresh and upgraded Android ARM64 install, restart, low storage and interrupted dpkg recovery. Verify signed payload, install/remove a disposable package, then run each verify workload on Ubuntu. Check gh child execution and Android diagnostics.
- Exercise PTY resize, IME, clipboard, concurrent shells, foreground notification, cancellation, background restrictions and process death. Verify project persistence and no stale success state.
- Test an authorized independent server with password, encrypted key, wrong key, changed key, missing directory, SFTP checksums and both tunnels. Check DNS, TLS, IPv6, network loss, Browser preview and explicit reconnection.
- Validate both agents against disposable repositories and approved providers. Confirm working directory, approval rejection, tool events, cancellation and resume. Test local LSP and debugger ownership. Remote Android editor, debugger, structured agent and artifact integration remain implementation work.
