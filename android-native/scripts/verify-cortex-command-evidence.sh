#!/usr/bin/env bash
# Runs the shipped aksara-command-evidence inside a disposable Ubuntu root: real commands must be recognised word by
# word, instructions that begin with the same program names must not. Prints CORTEX_COMMAND_EVIDENCE_OK.
set -euo pipefail
root="$(cd -- "$1" && pwd)"
source="$(cd -- "$(dirname -- "$0")/.." && pwd)/app/src/cortex/assets/cortex-foundation/aksara-command-evidence"
work="$root/tmp/aksara-evidence-check"
as_root() { if [ "$(id -u)" = 0 ]; then "$@"; else sudo "$@"; fi; }
guest() { as_root chroot "$root" /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin "$@"; }
trap 'as_root rm -rf -- "$work"' EXIT
as_root mkdir -p "$work"
as_root install -m 755 "$source" "$work/evidence"
printf 'all:\n\ttrue\nclean:\n\ttouch ran\n' | as_root tee "$work/Makefile" >/dev/null
expect() { # EXPECTED-INDEXES WORD...
  local want="$1" got; shift
  got="$(guest bash /tmp/aksara-evidence-check/evidence /tmp/aksara-evidence-check "$(seq -s, 1 $(($# - 1)))" "$#" "$@" | cut -d' ' -f2 | paste -sd, -)"
  [ "$got" = "$want" ] || { echo "Command evidence for '$*': expected [$want], got [$got]" >&2; exit 1; }
  echo "evidence: $* -> [${got}]"
}
expect 1 make clean
expect 1,2 make clean all
expect 1 git status
expect 1,2,3,4,5 apt install git curl wget nano
expect '' make the button blue
expect '' find the root cause of this error
expect '' read the spec and list the gaps
expect 1 make clean the kitchen
[ ! -e "$work/ran" ] || { echo "The lookup ran the command" >&2; exit 1; }
echo CORTEX_COMMAND_EVIDENCE_OK
