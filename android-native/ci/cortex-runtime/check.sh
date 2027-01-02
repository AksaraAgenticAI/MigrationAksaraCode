#!/bin/bash
# The whole runtime check on a published workstation: upgrade of an installed workspace, system calls, ELF kinds,
# toolchains, packages, backup, the OpenCode engine, the Doctor and load. Results go to OUT, one file per part.
# Usage: check.sh ROOTFS BASE-LIBRARIES LIBRARIES OUT [part ...]
#   BASE-LIBRARIES and LIBRARIES hold libcortex-exec.so; LIBRARIES also the application's libcortex-hook.so.
set -uo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
root=$(realpath "$1"); base=$(realpath "$2"); new=$(realpath "$3"); mkdir -p "$4"; out=$(realpath "$4"); shift 4
parts=${*:-control migration calls workloads agent doctor workstation stress}
foundation=$here/../../app/src/cortex/assets/cortex-foundation
"${CC:-gcc}" -static -O2 -Wall -Wextra -Werror -o "$out/app-filter" "$here/app-filter.c" || exit 2
mkdir -p "$root.sdcard"; cp "$here"/guest/* "$root.sdcard/"
# As the application installs its scripts: readable and executable, never writable
for file in "$foundation"/*; do [ -f "$file" ] && install -m 555 "$file" "$root/usr/local/bin/"; done
[ -e "$root/usr/local/bin/git" ] || ln -s /usr/bin/git "$root/usr/local/bin/git"

failed=()
part() { # name, libraries, command
  local rc=0 start=$SECONDS
  echo "== $1"
  timeout --kill-after=10 "${PART_TIMEOUT:-2400}" bash "$here/run.sh" "$root" "$2" "$out/app-filter" "$3" 2>&1 | tee "$out/$1.txt" || rc=$?
  echo "== $1: exit $rc, $((SECONDS - start)) s" | tee -a "$out/summary.txt"
  [ "$rc" -eq 0 ] || failed+=("$1")
}
wanted() { [[ " $parts " == *" $1 "* ]]; }

# What the filter does to static programs under the base runtime. It must end them, or the same checks later prove nothing.
# An emulator makes the calls itself, so there is nothing to see on another machine.
if wanted control && [ "$(uname -m)" = aarch64 ]; then
  part control "$base" 'bash /sdcard/workloads.sh static_go_refusals typescript | sed "s/^/base runtime: /" | tee /tmp/control.txt; [ "$(grep -c "base runtime: FAIL" /tmp/control.txt)" -eq 2 ]'
fi
wanted migration && part migration-prepare "$base" 'bash /sdcard/migration.sh prepare'
install -m 755 "$new/libcortex-hook.so" "$root/usr/lib/libcortex-hook.so"
wanted migration && part migration-verify "$new" 'bash /sdcard/migration.sh verify'
wanted calls && part calls "$new" 'cd /tmp && gcc -O1 -w -pthread /sdcard/calls.c -o calls && ./calls; rc=$?; rm -f calls; exit $rc'
wanted workloads && part workloads "$new" 'bash /sdcard/workloads.sh'
wanted agent && part agent "$new" 'python3 /sdcard/agent.py'
wanted doctor && part doctor "$new" 'bash /usr/local/bin/aksara-doctor-functional full | tee /tmp/doctor.txt; rc=${PIPESTATUS[0]}; grep -Eq "^Summary: PASS [0-9]+ . FAIL 0 . DEGRADED 0 " /tmp/doctor.txt && exit "$rc"; exit 1'
wanted workstation && part workstation "$new" 'bash /usr/local/bin/aksara-workstation --runtime | tee /tmp/workstation.txt; grep -qx WORKSTATION_LOCAL_OK /tmp/workstation.txt'
wanted stress && part stress "$new" 'python3 /sdcard/stress.py'
rm -f "$out/app-filter"
printf 'passed %s, skipped %s, failed %s checks\n' "$(cat "$out"/*.txt | grep -c '^ok ')" "$(cat "$out"/*.txt | grep -c '^skip ')" "$(cat "$out"/*.txt | grep -c '^FAIL ')" | tee -a "$out/summary.txt"
[ ${#failed[@]} -eq 0 ] || { echo "Failed: ${failed[*]}" | tee -a "$out/summary.txt"; exit 1; }
