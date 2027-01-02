# Cortex Ascension (06)

Baseline: `376fd6d` (`main`). Date: 2027-01-02. Scope: the Native ELF Loader, the Ubuntu 26.04 ARM64 runtime, the terminal, the agent, toolchains, packages, backup and recovery.

See [the takeover record](CODEX_TAKEOVER_PR362.md) for subsequent ARM64 CI results and approval policy changes. The tables below describe the original audit.

## Kinds of evidence

| Mark | Meaning |
|---|---|
| PHONE | Seen on a physical phone by the owner. Only Release 845 with runtime 1.30.11 so far; **nothing of 1.40.2** |
| ARM64 CI | Seen on a real ARM64 processor of GitHub |
| QEMU | The published workstation and the shipped loader, run on x86-64 through emulation of ARM64 user programs |
| HOST | The real program, run on x86-64 |
| TEST | A test in this repository runs the code |
| READ | Found by reading the source; nothing ran |

QEMU and ARM64 CI are not Android. Both run as an ordinary user without root, with the phone's paths and environment. ARM64 CI also runs behind a filter that refuses the system calls Android refuses. Under QEMU only hard links are refused, because the emulator makes the calls. Neither has SELinux, linker namespaces or memory tagging.

## What exists

- `libcortex-exec.so` loads ARM64 programs into memory and starts them, because Android does not let an application execute files from its own data. `libcortex-hook.so` is preloaded into every Ubuntu program and translates paths, links and refused system calls. No PRoot, virtual machine or root.
- The terminal uses the Termux view with Aksara's own PTY library.
- OpenCode is the only agent. `aksara-agents` starts it, `aksara-supervisor.py` owns its programs, `aksara_opencode_bridge.py` carries its events and approvals.
- The workstation (985 MB compressed) is downloaded from a release, checked by SHA-256 and installed in recorded stages.

## The loader: 1.30.11 to 1.40.2

The source is upstream, `ssfuisu/cortex`, Apache-2.0 in both versions (the licence file is identical).

| Question | Answer | Evidence |
|---|---|---|
| Is the shipped 1.30.11 library the one its source gives? | Yes, our own build is byte-identical | HOST |
| What was wrong with it? | Findings C1 and C2 below | QEMU |
| Does an installed workspace survive the change? | Yes. Files, hard links, a Git repository, a Python environment, a static program and user files made under 1.30.11 were all good under 1.40.2 | QEMU |
| 16 KB pages | Every loadable segment of the shipped libraries is aligned to 16 KB | HOST |
| Writable and executable memory | No segment is both, no executable stack. The installer refuses a library that breaks this | HOST, TEST |
| Origin | The package's build attestation is verified against the pinned commit, then its checksum | READ; runs only in CI |
| Must the workstation be rebuilt? | No. It keeps its pin (1.30.11). The application replaces the loader and library at each start, as it always did | TEST |

**Decision: upgraded.** Base pin `c3d3f4a1` (image), runtime pin `50ccea5b` (application).

## Findings

| ID | Severity | Root cause | Repair | Evidence |
|---|---|---|---|---|
| C1 | High, data | Android refuses hard links, and 1.30.11 made a copy instead. Writing through one name did not change the other, and `git clone` of a local folder failed with "hardlink different from source" | Runtime 1.40.2: the names share one content | PHONE, old: row 06-3 printed only `satu`. QEMU: fails on old, passes on new |
| C2 | Medium | 1.30.11 started the loader instead of the program for `/proc/self/exe`, and ignored the folder asked for by `posix_spawn` | Runtime 1.40.2 | QEMU: 3 failed calls on old, 0 on new |
| C11 | High, toolchain | A static program calls the kernel itself, past the preloaded library. Under 1.30.11 Android ended it for a call outside its list. `tsc` of TypeScript 7 died at its start: `SIGSYS`, call 262 (`fanotify_init`) | Runtime 1.40.2: static programs on 64-bit phones get an error for such a call and go on | PHONE, old: `npx -y -p typescript tsc --version` ended with exit 2. New: the repair is READ upstream; TypeScript 7.1.2 compiled and ran under QEMU, which does not refuse the call. ARM64 CI checks it behind the filter on both runtimes |
| C3 | Medium | `/etc/resolv.conf` was written once, at installation. On another network each lookup first waited for servers that no longer answered | `CortexGuestNetwork` follows the network in use. A file the user wrote is left alone | TEST for the decision; READ for the callback |
| C4 | Medium | An installed Ubuntu never received newer shell tools of the runtime, only its library | `refreshRuntimeTools`, once per runtime version | TEST (contract), READ |
| C5 | Medium | A backup was judged when `tar` had exited and its pipe looked empty. A last line that came a moment later was lost, and a good backup was reported as failed | `CortexArchive` reads until the pipe stays quiet | TEST: fails without the repair |
| C6 | Medium | One dropped connection ended the installation. A transfer longer than 45 minutes was always cut, so the 985 MB on a slow connection could never finish in one go | `LinuxPayloadDownload` continues where it stopped and stops after attempts in a row that bring nothing new | TEST |
| C7 | Medium | Android blocks SIGPIPE, SIGQUIT and SIGUSR1 in the application, and programs inherit that. In an agent's task a loop printing into a closed pipe never ended | `aksara-supervisor.py` unblocks them | HOST: endless without the repair. That Android blocks them is READ |
| C8 | Low | Android's ignored signals reached the terminal, so a program could outlive its closed terminal and a shell could not trap the hang-up | `termux.c` starts programs with default signals | HOST, with a real pseudo-terminal |
| C9 | Low, storage | Each OpenCode update kept a whole old executable (about 150 MB), although only the last can be restored | `aksara_binary_transaction.py` removes the others after a verified update | TEST |
| C10 | High, agent permissions | The task left the choice of what to ask to the engine and the project | The bridge checks the full input and current permission for a limited set of local inspections. Other commands and outside paths still use the existing card. Sensitive file patterns require review. The person's own OpenCode settings and saved "Always" answers still count. A project gives its instructions and skills, not its settings | TEST; QEMU with the real OpenCode 2.4.0 |

C3 to C10 are Aksara's own code; C1, C2 and C11 are the runtime's. Nothing was found that needs a change of the interface.

## Measured on a phone: Release 845, runtime 1.30.11

Seen by the owner on 2 January 2027. This is the state before the change.

| Check | Result |
|---|---|
| Hard link (06-3) | **Failed**: only `satu` |
| `gcc`, compile and run | Passed |
| `tsc` of TypeScript 7 (06-5) | **Failed**: bad system call 262, exit 2, after 9.9 s |
| `getent hosts ubuntu.com` on mobile data | 0.24 s. Whether the network had changed while Ubuntu was open is not known, so C3 stays unproven on a phone |
| Cortex Doctor | Runtime, Development, Package Management and Network passed |
| Cortex backup | Saved and read back to its end, 88.9 KB |

## Compatibility matrix

QEMU results are from the workstation of release 844 with runtime 1.40.2, unless the line says otherwise.

| Feature | Check | QEMU | ARM64 CI | PHONE |
|---|---|---|---|---|
| System calls: about 55, among them `mmap`, `mprotect`, signals, `fork`, `posix_spawn`, pipes, locks, sockets | `calls.c` | Pass; 3 fail on 1.30.11 | Pass | Not tested |
| Workspace made under 1.30.11, opened under 1.40.2 | `migration.sh` | Pass, 7 of 7 | Pass | Not tested |
| ELF loading: shebang scripts, static C and Go programs, damaged and foreign files | `elf_scripts`, `elf_static`, `elf_damaged` | Pass (1 + 11 + 2 s) | Pass | Not tested |
| Program chains through shells, `env`, `xargs`, `find` | `exec_chain` | Pass (51 s) | Pass | Not tested |
| Dynamic linking: shared libraries, `$ORIGIN`, a C extension of Python | `c_make`, `python_extension` | Pass (15 + 162 s) | Pass | Not tested |
| Threads, processes and shared memory in Python and Node | `python_extension`, `node_workers` | Pass (162 + 10 s) | Pass | Not tested |
| Hard links: content, size, rename, removal | `hard_links` | Pass (2 s) | Pass | Not tested |
| Git: commit, branch, merge, local clone, worktree, `fsck` | `git_repository` | Pass (26 s) | Pass | Not tested |
| Six programs writing one SQLite database | `sqlite_concurrent` | Pass (3 s) | Pass | Not tested |
| C with Make | `c_make` | Pass (15 s) | Pass | Not tested |
| C++ with CMake | `cpp_cmake` | Pass (46 s) | Pass | Not tested |
| Rust with Cargo | `rust_cargo` | Pass (64 s) | Pass | Not tested |
| Go module with tests | `go_module` | Pass (243 s) | Pass | Not tested |
| Static Go program that makes calls Android refuses | `static_go_refusals` | Ran (75 s), but emulation does not refuse the calls | Pass; the base runtime fails it, as it must | Not tested; 1.30.11 failed |
| TypeScript 7.1.2: version, compile and run, type error | `typescript` | Pass (18 s), same limit | Pass; the base runtime fails it, as it must | Not tested; 1.30.11 failed |
| Java, compiled and run from a JAR | `java_jar` | Pass (62 s) | Pass | Not tested |
| pnpm project with links | `pnpm_links` | Pass (51 s) | Pass | Not tested |
| Packages: install, upgrade, remove, and upgrades interrupted part-way | `packages` | Pass (41 s) | Pass | Not tested |
| Backup and restore, cut and damaged archives, existing files kept, hard links still shared | `backup` | Pass (20 s) | Pass | Not tested |
| Archives with hostile paths and links | `hostile_archives` | Pass (3 s) | Pass | Not tested |
| A full file system | `no_space` | Pass (3 s) | Pass | Not tested |
| `tmux` session kept after its terminal closes | `tmux_persistence` | Pass (4 s) | Pass | Not tested |
| OpenCode, `rg`, `jq`, `uv` start | `agent_tools` | Pass (5 s) | Pass | Not tested |
| Debugger | `debugger` | Skipped: needs a real ARM64 processor | Pass | Not tested |
| Cortex Doctor, full | `aksara-doctor-functional` | PASS 19, FAIL 0 (both runtimes) | Pass | Not tested |
| OpenCode tasks: answer, approve, refuse, edit, outside the project, stop, start again | `agent.py` | Pass, 8 of 8, twice (see the note) | Pass | Not tested |
| Load: 300 threads, 150 programs at once, a 256 MB file, nothing left behind | `stress.py` | Pass | Pass | Not tested |

Note on OpenCode: under emulation its first answer can take longer than the 15 seconds the bridge allows, and then the task ends with a time-out (2 of 5 tasks in one run). The result above was made with a longer limit; the shipped limit is unchanged and is what ARM64 CI uses.

`hard_links` and `git_repository` fail on 1.30.11.

CI results come from `Cortex runtime on ARM64` (`.github/workflows/cortex-runtime-arm64.yml`), 98 of 98 passed, none skipped ([run](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/53307612053/job/165087310147)). The number counts parts, such as each group of `calls.c` and `stress.py`, so it is larger than the table.

Differences from ordinary Ubuntu that are intended upstream: a file without execute permission becomes executable when it is started; an interpreter line that names another script by a relative path is not supported.

## Performance and stress

Emulated, on a shared 4-core machine. Use the numbers to compare the two columns, not to predict a phone.

| Measure | 1.30.11 | 1.40.2 |
|---|---|---|
| Start one program | 44.7 ms | 48.5 ms |
| Starts, 8 at once | 84.7 /s | 79.7 /s |
| Programs alive at once | 150 | 150 |
| Small files written | 431 /s | 415 /s |
| `stat` | 1,489 /s | 1,612 /s |
| Hard links made | 759 /s | 722 /s |
| Files removed | 2,111 /s | 2,509 /s |
| Large file written | 1,219 MB/s | 1,235 MB/s |
| Large file read | 3,914 MB/s | 4,083 MB/s |
| Commits to one database from 6 programs | 600 of 600 | 600 of 600 |
| Threads in one program | 300 | 300 |
| Programs or open files left afterwards | 0 | 0 |

One run of each. Differences of this size are within the noise of a shared machine; neither runtime is shown to be faster.

## OpenCode and the retired Hermes agent

Hermes was removed on 2026-12-26 and is not brought back: it needed about 3 GB and a second runtime. This compares abilities, by reading the code and the archived records. Hermes itself was not run.

| Ability | Hermes, as Aksara shipped it | Now |
|---|---|---|
| Run commands, edit files, search a repository | Yes | Yes. Approve, refuse, stop and continue ran with the real OpenCode and a stand-in model (QEMU) |
| Approval before a command | Yes | Yes for commands beyond verified inspections and for files outside the project |
| Plan without changing anything | Policy choices | Plan mode |
| Resume a session | Yes | Yes. Interrupted work is shown, never replayed by itself |
| Repository awareness | Project folder | Terminal folder, Git, installed tools, last exit status and running jobs are read when a task starts |
| Skills and MCP | Yes | Skills of the person and of the project, and MCP servers the person set up in OpenCode's own settings. A project's own MCP servers, plugins, agents and commands load only when OpenCode is opened in the Terminal. A project skill was loaded in a task (QEMU); MCP had no live test |
| Its own long-term memory | Yes | **No.** Main Chat has Dreaming Memory; the Cortex agent has sessions and project files |
| Scheduled tasks, messaging gateways | In upstream; no Aksara screen for them was found | **No** |
| Browser and computer use | Switched off in Aksara's installation | No agent browser; `aksara-browser` opens links |
| Recovery after a failed update | Staged receipts | Verified update, automatic return, one copy for manual rollback (TEST) |

## Read without a finding

Installer stages and their recovery, working directory resolution, shell text reader, task queue, checkpoint, encrypted history, process tree, approval decision, foreground service, SSH workspace state. The terminal view enforces character input, so a keyboard does not compose or capitalise; that is READ, and real keyboards need row 06-12.

## Not proven

- Runtime 1.40.2 on a phone, and there: Android's own seccomp filter, SELinux, memory tagging, 16 KB pages, heat, battery, background limits, keyboards.
- A real model provider. The agent was tested with a stand-in on the same machine.
- `pnpm`, `cargo`, `go` and `pip` against their public registries; the checks work offline. TypeScript comes from two packages with fixed checksums.
- Chromium, Playwright and desktop programs.

## Phone tests

Section 06 of [PHYSICAL-QA.md](PHYSICAL-QA.md).

## Rollback

Revert the commit "Run Ubuntu with the Cortex 1.40.2 runtime" and build again; the application puts the old loader and library back at its next start. Files stay. One limit: names that share one content are separate copies for the old library. The name that was written keeps the newest content and the others show what they had before the first change (QEMU). Make a backup before going back, and check hard-linked files.

## Backup across versions

| Backup made under | Restored under | Content | Names of one file afterwards |
|---|---|---|---|
| 1.40.2 | 1.40.2, another installation | Same | Still one file: a write through one shows in the other |
| 1.40.2 | 1.30.11, an older app | Same | Good copies, but a later write through one does not reach the other (C1) |

Both were run with the `tar` commands of Aksara's Backup in emulation (QEMU); a local Git clone in the same home passed `fsck` and could be cloned again. The encrypted container around the archive is unchanged and is covered by `CortexBackupTest` (TEST).

## Notes for project 08, not implemented

- Starting a program is the main cost of the loader: `configure` scripts, `git` and shell loops feel it most.
- A hard link keeps a shared content file besides its names, and one group holds at most 2,048 names.
- OpenCode is about 150 MB on disk and starts cold for each task. Its local API has 15 seconds per call; only the first call came near that, under emulation.
- Free space asked for an installation is five times the download plus 512 MB, also when part of the download is already there.
