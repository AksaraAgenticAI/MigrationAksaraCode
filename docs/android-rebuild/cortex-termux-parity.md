# Aksara Ubuntu · Termux capability parity audit

## Target

Reach at least 90% of the practical terminal and developer workflows commonly used in Termux and comparable Android terminal apps, while keeping the existing Cortex architecture: Ubuntu ARM64, rootless Android app sandbox, native glibc loader and the existing PTY/session UI.

This is not a claim of Android-root or kernel parity. Termux add-ons that require a companion app, privileged Android APIs, kernel features or a real init system are outside what a rootless Ubuntu process can provide.

## Existing baseline found in source

- Ubuntu ARM64 Cortex bootstrap and native ELF execution path.
- Real terminal PTY using the existing Termux terminal view/session library.
- Up to three retained terminal sessions: Main Session, OpenCode and Hermes.
- Git, GitHub CLI, OpenSSH, Python scientific/document stack, Node/npm/pnpm, GCC/G++, Clang, Rust/Cargo, Go, CMake/Make, FFmpeg/ImageMagick, SQLite, curl/wget, DNS tools, nano/vim/tmux/htop/ripgrep.
- OpenCode and Hermes are sealed into the Full Workstation payload and locally smoke-tested.
- Shared Android storage is exposed as /storage/emulated/0 when Android grants access.
- Existing aksara-doctor already checks core execution, package health, network and agent runtime.

## Existing-install migration

The Android runtime now refreshes the three compatibility scripts into an existing rootfs on shell verification. Existing installations can install the expanded binary set without wiping HOME or projects by running aksara-workstation --termux-parity and confirming SETUJU. This is an explicit, network-dependent APT transaction; it is not silently run during app startup.

## Gaps addressed by this parity pass

- Termux-style pkg front-end mapped to Ubuntu APT, with protected full-upgrade deliberately blocked to protect the pinned Cortex runtime.
- More Unix core tools, archive formats, shell choices, process inspection, networking and transfer tools.
- Additional language runtimes and build systems.
- A deterministic aksara-capabilities --check inventory and CI workstation smoke checks.
- aksara-setup-storage --check compatibility entry point that reports actual Android shared-storage access without pretending to grant permissions.

## Capability matrix

| Area | Target coverage | Evidence |
|---|---|---|
| Shell and Unix basics | bash, zsh, fish, coreutils, find/grep/sed/awk, pager, file/tree, archive tools | aksara-capabilities --check |
| Package management | update, upgrade, install, reinstall, remove, search, show, list, files, clean | pkg help and local APT smoke |
| Processes and sessions | ps, pgrep/pkill, lsof, tmux, screen, htop | capability inventory |
| Networking | iproute2, ping, netcat, socat, DNS, curl, aria2, rsync, SSH | capability inventory and existing network doctor |
| Development | Git/GitHub, Python, Node, C/C++, LLVM, Rust, Go, Perl, Ruby, PHP, Lua, CMake, Ninja, Meson | capability inventory and existing compile smoke |
| Media and data | FFmpeg/ffprobe, ImageMagick, SQLite, Python data/document stack | existing workstation smoke |
| Android shared storage | /storage/emulated/0 access check | aksara-setup-storage --check |

## Explicit limitations

- No Android root, systemd, Docker daemon, FUSE mount, kernel modules or arbitrary kernel configuration.
- Debuggers/ptrace, raw sockets, long-running background daemons and some network functions can be blocked by Android kernel/SELinux policy even when their binaries are installed.
- Termux:API actions (SMS, calls, sensors, notifications, clipboard, battery and location) require a dedicated Android bridge and explicit Android permissions; they are not falsely advertised as supported by this package pass.
- Package availability depends on the Ubuntu ARM64 repository snapshot. CI must fail if any required package cannot be resolved or the final single-APK payload exceeds its configured budget.

## Acceptance rule

Do not report 90% as achieved merely because packages are listed. The score is based on passing local executable probes for each supported category, successful APT package transactions in a disposable build root, archive relocation smoke, and owner-device verification of terminal input, process control, shared storage, network and session lifecycle.
