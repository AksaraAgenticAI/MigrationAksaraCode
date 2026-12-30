#!/usr/bin/env bash
# Sample only target app processes; never root, change security or claim power from CPU ticks.
set -euo pipefail
out=${1:?fresh phase output directory}
active=${2:?caller-owned phase marker}
package=io.renaissance.dev
[[ "${AKSARA_DISPOSABLE_EMULATOR:-}" == 1 && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || {
  echo 'Refusing CPU sampling outside a disposable emulator' >&2; exit 2;
}
[[ ! -e "$out" ]] || exit 2
mkdir -p "$out"
# Device tick rate is measured, not assumed. Missing rate leaves raw tick deltas only.
timeout 5 adb shell getconf CLK_TCK > "$out/clock-ticks-per-second.txt" 2> "$out/clock-error.txt" || true
sample=0
while [[ -f "$active" ]]; do
  sample=$((sample+1))
  dir="$out/sample-$sample"
  mkdir "$dir"
  date -u +'%Y-%m-%dT%H:%M:%S.%NZ' > "$dir/utc.txt"
  if timeout 5 adb shell ps -A -o PID,NAME | tr -d '\r' |
      awk -v p="$package" 'NR>1 && $1 ~ /^[0-9]+$/ && ($2==p || index($2,p ":")==1) {print $1,$2}' > "$dir/processes.txt"; then
    while read -r pid name; do
      row="$dir/pid-$pid"; mkdir "$row"
      printf '%s\n' "$name" > "$row/process-name.txt"
      timeout 5 adb shell cat /proc/uptime > "$row/uptime-before.txt" 2> "$row/uptime-before-error.txt" || true
      # A debug package's ordinary run-as UID can read its own proc stat where
      # shell cannot. Never escalate with adb root or change permission policy.
      if timeout 5 adb shell cat "/proc/$pid/stat" > "$row/stat.txt" 2> "$row/stat-error.txt" && [[ -s "$row/stat.txt" ]]; then
        printf '%s\n' 'adb-shell' > "$row/stat-source.txt"
      elif timeout 5 adb shell run-as "$package" cat "/proc/$pid/stat" > "$row/stat.txt" 2> "$row/run-as-error.txt" && [[ -s "$row/stat.txt" ]]; then
        printf '%s\n' 'run-as debug UID' > "$row/stat-source.txt"
      else
        printf '%s\n' 'unavailable' > "$row/stat-source.txt"
      fi
      timeout 5 adb shell cat /proc/uptime > "$row/uptime-after.txt" 2> "$row/uptime-after-error.txt" || true
    done < "$dir/processes.txt"
    # Re-observe exact names once after the sample. A process that exits or is
    # replaced during capture does not become a valid CPU interval endpoint.
    if timeout 5 adb shell ps -A -o PID,NAME | tr -d '\r' |
        awk -v p="$package" 'NR>1 && $1 ~ /^[0-9]+$/ && ($2==p || index($2,p ":")==1) {print $1,$2}' > "$dir/processes-after.txt"; then
      while read -r pid name; do
        if [[ -f "$active" ]] && grep -Fxq "$pid $name" "$dir/processes-after.txt"; then
          printf '%s\n' 'true' > "$dir/pid-$pid/identity-confirmed.txt"
        fi
      done < "$dir/processes.txt"
    fi
  else
    printf '%s\n' 'process enumeration unavailable' > "$dir/status.txt"
  fi
  # A process may exit before the next sample; no interpolation across PID
  # replacement, missing samples or periods outside the sampled interval.
  sleep 2
done
