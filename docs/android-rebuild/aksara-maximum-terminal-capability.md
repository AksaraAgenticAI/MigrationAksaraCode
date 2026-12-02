# Aksara Ubuntu · Maximum Terminal Capability

## Mission

Build the most capable, reliable and fully functional terminal workstation that can run inside Aksara on Android. The target is **maximum practical terminal capability, not a percentage comparison with Termux or another terminal app**.

Treat 100% as the engineering ambition: every capability that can run safely and reliably within the Android app sandbox should be implemented, integrated, tested and usable. Do not artificially stop at a 90% feature checklist. Do not count a binary as supported merely because it is installed.

Keep the existing Cortex architecture: Ubuntu ARM64, rootless Android app sandbox, native glibc loader, existing PTY/session UI, Main Session/OpenCode/Hermes session model and sealed agent runtimes. Improve the underlying system and Android integration without replacing the terminal UI or destabilising the existing execution engines.

## Capability principles

1. **Functional over cosmetic:** commands must execute correctly, return meaningful exit codes, handle signals, stdin/stdout/stderr, paths, permissions and process lifecycle.
2. **Broad tool coverage:** provide a complete practical Unix shell environment, package management, editors, developer toolchains, scripting runtimes, build systems, networking, file transfer, archives, process/session tools, media/data utilities and diagnostics.
3. **Android-native integration:** where a capability needs Android APIs, implement a permission-aware native bridge instead of pretending a Linux binary can access it. This includes shared storage and, where appropriate, clipboard, notifications, sensors, battery, location and other supported Android services.
4. **Rootless by design:** use user-space alternatives and safe capability detection where root, kernel modules, privileged mounts or system services are unavailable.
5. **No silent breakage:** protect the pinned Cortex runtime, existing HOME/projects, agent configuration and retained sessions during upgrades.
6. **Evidence-led completion:** every advertised feature needs executable tests, not just package presence or documentation.

## Existing baseline found in source

- Ubuntu ARM64 Cortex bootstrap and native ELF execution path.
- Real terminal PTY using the existing Android terminal view/session library.
- Up to three retained terminal sessions: Main Session, OpenCode and Hermes.
- Git, GitHub CLI, OpenSSH, Python scientific/document stack, Node/npm/pnpm, GCC/G++, Clang, Rust/Cargo, Go, CMake/Make, FFmpeg/ImageMagick, SQLite, curl/wget, DNS tools, nano/vim/tmux/htop/ripgrep.
- OpenCode and Hermes are sealed into the Full Workstation payload and locally smoke-tested.
- Shared Android storage is exposed as /storage/emulated/0 when Android grants access.
- Existing aksara-doctor checks core execution, package health, network and agent runtime.

## Existing-install migration

Existing installations can install or refresh the expanded workstation toolset without wiping HOME or projects by running:

`aksara-workstation --full-capability`

The operation requires explicit SETUJU confirmation, network access and sufficient free space. It uses Ubuntu APT and must not run silently during app startup. Existing installations and projects must remain intact if the operation fails.

## Capability areas to maximise

| Area | Engineering target | Required evidence |
|---|---|---|
| Shell and Unix environment | Bash and additional shells; coreutils, find, grep, sed, awk, pager, man pages, file/tree and archive tools | Command probes, shell scripts, pipes, redirects, signals and exit-code tests |
| Package management | Safe update, upgrade, install, reinstall, remove, search, show, list and file inspection | Real APT transactions in disposable rootfs; recovery and pinned-runtime protection |
| Processes and sessions | ps, pgrep/pkill, lsof, tmux, screen, htop and job control | Spawn, inspect, signal, foreground/background and session persistence tests |
| Networking | DNS, curl/wget, SSH, netcat, socat, routing inspection, transfer and diagnostics | DNS/HTTP/SSH/transfer tests within Android network policy |
| Development | Git/GitHub, Python, Node, C/C++, LLVM, Rust, Go and other useful language runtimes | Compile, run, package and test representative projects |
| Build ecosystem | CMake, Make, Ninja, Meson, Autoconf, package/configuration tools | Build and install small real projects for ARM64 |
| Media and data | FFmpeg/ffprobe, ImageMagick, SQLite and Python data/document stack | Real conversion, query and document-generation smoke tests |
| Android integration | Shared storage and permission-aware Android services where supported | Device-level permission, revoke/grant, lifecycle and data-integrity tests |
| Reliability and diagnostics | aksara-doctor, capability inventory, logs, resource and environment checks | Repeatable diagnostics and recovery tests |
| Agent interoperability | OpenCode and Hermes operate in terminal sessions without breaking general shell workflows | Agent launch, CLI, filesystem, network and session regression tests |

## Platform boundaries

The ambition is maximum capability, but never fake support for something the platform cannot provide. Android root, systemd as a real init, privileged Docker daemon, FUSE mounts, kernel modules and arbitrary kernel configuration are not available to an ordinary rootless app process. Debuggers/ptrace, raw sockets and persistent background daemons may also be restricted by Android kernel/SELinux policy.

For each boundary, investigate a functional user-space alternative or a native Android bridge where feasible. Mark only genuinely impossible or unsafe functions as unsupported, explain why, and keep the rest of the feature usable. Android API integration must request real permissions and respect user choice.

## Acceptance rule

Do not declare the mission complete from package counts or a percentage score. Completion requires:

- Every advertised command and capability to pass functional probes.
- Representative real workloads across shell, package management, development, networking, processes, media/data and agent sessions.
- Successful APT transactions and safe upgrade/recovery tests in a disposable ARM64 rootfs.
- Successful archive relocation and final APK installation/launch tests.
- Owner-device verification of terminal input, process control, shared storage, network access, Android permission lifecycle and session persistence.
- No regression to Cortex startup, existing HOME/projects, OpenCode, Hermes or the terminal UI.

Keep a visible capability matrix with **working / limited / blocked / not yet implemented** states. The goal is to move every feasible item to working, and to turn limited items into working through native integration or user-space alternatives wherever possible.

## Android native command bridge (Cortex preview)

The existing Android native APIs are extended through a narrow, file-backed IPC protocol. Ubuntu does not receive arbitrary Android intents or shell execution privileges. The terminal command is:

`aksara-native`

Initial allowlisted operations:

- `aksara-native status`: reports which native operations are available or permission-gated.
- `aksara-native battery`: reads battery percentage and charging state.
- `aksara-native storage`: reports app free space and shared-storage permission state.
- `aksara-native clipboard-get` / `aksara-native clipboard-set "text"`: reads or writes the Android clipboard while Aksara is foregrounded.
- `aksara-native notify "message"`: posts a notification only when Android notification permission is granted.
- `aksara-native open https://example.com`: opens a validated HTTP(S) URL through Android.
- `aksara-native share "text"`: opens Android's native share sheet and requires the user to choose a destination.
- `aksara-native notification-settings`: opens Aksara's Android notification permission settings.
- `aksara-native storage-settings`: opens Android's all-files access settings for Aksara.

The bridge consumes bounded request files only while the terminal screen is resumed and a terminal session is active. Operations are allowlisted, request IDs are checked, payloads are size-limited, and URL schemes are restricted. No API keys, arbitrary file paths, arbitrary intents or shell fragments are accepted.

This first increment does not claim all Android APIs are unlocked. SAF document transfer, location, sensors and additional Android services remain separate capabilities and must be audited against existing app implementations before being exposed to Ubuntu. Device-level validation is still required for clipboard restrictions, notification permission, share-sheet behaviour and lifecycle handling.
