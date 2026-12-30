#!/usr/bin/env bash
# Diagnostic snapshots, not frame timing or a physical-phone benchmark. Never run on user devices.
set -euo pipefail
out=${1:?fresh output directory}
package=io.renaissance.dev
[[ "${AKSARA_DISPOSABLE_EMULATOR:-}" == 1 && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || {
  echo 'Refusing resource snapshot outside a disposable emulator' >&2; exit 2;
}
[[ ! -e "$out" ]] || exit 2
mkdir -p "$out"
date -u +'%Y-%m-%dT%H:%M:%S.%NZ' > "$out/utc.txt"
adb shell getprop ro.product.cpu.abilist > "$out/abis.txt"
# Match whole names only; no device-wide process statistics or memory contents.
list() {
  timeout 8 adb shell ps -A -o PID,NAME | tr -d '\r' | awk -v p="$package" 'NR>1 && $1 ~ /^[0-9]+$/ && ($2 == p || index($2,p ":")==1) {print $1,$2}'
}
if ! list > "$out/processes-before.txt"; then
  printf '%s\n' 'process enumeration unavailable' > "$out/status.txt"
  exit 0
fi
if [[ ! -s "$out/processes-before.txt" ]]; then
  printf '%s\n' 'target processes absent at snapshot' > "$out/status.txt"
  exit 0
fi
while read -r pid name; do
  dump="$out/pid-$pid"
  mkdir "$dump"
  printf '%s\n' "$name" > "$dump/process-name.txt"
  # dumpsys separates Java/native/graphics/code/other and provides shared/private accounting when Android exposes it.
  if ! timeout 12 adb shell dumpsys meminfo -a "$pid" > "$dump/meminfo.txt" 2> "$dump/meminfo-error.txt"; then
    printf '%s\n' 'meminfo unavailable' > "$dump/meminfo-status.txt"
  fi
  # /proc access is OS-controlled; never root or change security settings. An unavailable measurement is missing, not zero.
  for entry in status smaps_rollup; do
    if ! timeout 8 adb shell cat "/proc/$pid/$entry" > "$dump/$entry.txt" 2> "$dump/$entry-error.txt"; then
      printf '%s\n' 'unavailable with ordinary adb permissions' > "$dump/$entry-status.txt"
    fi
  done
  if list > "$dump/processes-after.txt" && grep -Fxq "$pid $name" "$dump/processes-after.txt"; then
    printf '%s\n' 'same PID and process name observed after capture' > "$dump/identity.txt"
  else
    printf '%s\n' 'target changed or identity unconfirmed; do not aggregate' > "$dump/identity.txt"
  fi
done < "$out/processes-before.txt"
printf '%s\n' 'raw snapshots captured; examine identity, timestamps and availability; do not sum RSS across processes' > "$out/status.txt"
