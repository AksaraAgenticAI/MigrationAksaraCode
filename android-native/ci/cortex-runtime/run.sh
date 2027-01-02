#!/bin/bash
# Run a command in the Cortex workspace the way the application does: as an ordinary user without root, with the
# workspace at its place on the phone, the same environment, the application's loader and a filter that refuses the
# system calls Android refuses an application. Needs bubblewrap, and qemu for ARM64 programs on another machine.
# Usage: run.sh ROOTFS LIBRARIES FILTER COMMAND   (ROOTFS is changed by what runs; /sdcard is ROOTFS.sdcard)
set -euo pipefail
root=$(realpath "$1"); libraries=$(realpath "$2"); filter=$(realpath "$3"); command=$4
R=/data/user/0/my.aksara.nativeapp/files/cortex
L=/data/app/lib
T=aarch64-linux-gnu
mkdir -p "$root.sdcard" "$root/small" "$root/home" "$root/tmp"
path=/home/.local/bin:/usr/local/bin:/bin:/usr/bin:/usr/local/sbin:/usr/sbin:/sbin
library_path=$R/usr/local/lib/$T:$R/usr/lib/$T:$R/usr/local/lib:$R/lib/$T:$R/lib:$R/usr/lib
# shellcheck disable=SC2054,SC2206
env=(TERM=xterm-256color COLORTERM=truecolor HOME=$R/home CORTEX_ROOT=$R TMPDIR=$R/tmp "PATH=$path" "LD_LIBRARY_PATH=$library_path"
  GLIBC_TUNABLES=glibc.pthread.rseq=0 LANG=C.UTF-8 LC_ALL=C.UTF-8 LOCPATH=$R/usr/lib/locale USER=cortex LOGNAME=cortex
  CORTEX_IDS=1000,1000,1000:1000,1000,1000:1000,27 SHELL=/bin/bash HOSTNAME=localhost DPKG_DEB_THREADS_MAX=1 XZ_OPT=-T1 XZ_DEFAULTS=-T1
  DEBIAN_FRONTEND=noninteractive DEBCONF_FRONTEND=noninteractive TZ=UTC TERMINFO=$R/usr/share/terminfo GODEBUG=netdns=cgo
  GCONV_PATH=$R/usr/lib/$T/gconv CORTEX_EXEC_RUNNER=$L/libcortex-exec.so CORTEX_EXEC_BIN=$R/usr/lib/$T/ld-linux-aarch64.so.1
  LD_PRELOAD=$R/usr/lib/libcortex-hook.so SMALL=/small "CHECK_MACHINE=$(uname -m)" "AGENT_WAIT=${AGENT_WAIT:-300}")
set_env=()
for value in "${env[@]}"; do set_env+=(--setenv "${value%%=*}" "${value#*=}"); done
exec bwrap --unshare-user --uid 10234 --gid 10234 --unshare-pid --unshare-ipc --die-with-parent \
  --tmpfs / --proc /proc --dev /dev --dir "$(dirname "$R")" --bind "$root" "$R" --size 8388608 --tmpfs "$R/small" \
  --dir "$L" --ro-bind "$libraries/libcortex-exec.so" "$L/libcortex-exec.so" --ro-bind "$filter" "$L/app-filter" \
  --bind "$root.sdcard" /sdcard --clearenv "${set_env[@]}" --chdir "$R/home" \
  "$L/app-filter" "$L/libcortex-exec.so" --argv0 bash "$R/usr/bin/bash" -c "$command"
