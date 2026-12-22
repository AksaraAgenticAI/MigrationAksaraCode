#!/usr/bin/env bash
# Verify the dpkg database of an extracted workstation: as delivered, and as the Android runtime's first start leaves it.
# Usage: verify-cortex-package-db.sh DISPOSABLE_ROOT APT_CONFIGURATOR_KT
# The upstream runtime registers its coreutils stand-in only after extraction, so an audit during construction never
# sees it. ROOT is a disposable QA tree: the registration below never reaches the shipped archive.
set -euo pipefail
root=$1 configurator=$2
db="$root/var/lib/dpkg"
name=coreutils-from-uutils
as_root=(); [ "$(id -u)" -eq 0 ] || as_root=(sudo)
guest(){ "${as_root[@]}" chroot "$root" /usr/bin/env -i HOME=/root LC_ALL=C PATH=/usr/sbin:/usr/bin:/sbin:/bin "$@"; }
audit(){
  local report; report=$(guest dpkg --audit 2>&1) || { printf '%s: dpkg --audit failed: %s\n' "$1" "$report" >&2; return 1; }
  [ -z "$report" ] || { printf '%s: %s\n' "$1" "$report" >&2; return 1; }
  printf '%s: dpkg --audit clean\n' "$1"
}
audit 'Final archive'
if guest dpkg-query -W -f='${db:Status-Status}' "$name" 2>/dev/null | grep -qx installed; then
  echo "Runtime stand-in: already installed as a package; nothing to register"
else
  stanza=$(python3 - "$configurator" <<'PY'
import json, re, sys
source = open(sys.argv[1], encoding="utf-8").read()
body = re.search(r'const val UUTILS_STAND_IN\s*=\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+)', source)
if not body:
    raise SystemExit("Upstream stand-in contract changed; review CortexPackageDatabase.kt")
print("".join(json.loads(part) for part in re.findall(r'"(?:[^"\\]|\\.)*"', body[1])), end="")
PY
)
  # Exactly what upstream AptConfigurator does: a status record and an empty file list.
  { printf '\n%s\n' "$stanza"; } | "${as_root[@]}" tee -a "$db/status" >/dev/null
  "${as_root[@]}" install -m 644 /dev/null "$db/info/$name.list"
  before=$(guest dpkg --audit 2>&1 || true)
  grep -q "^ $name " <<< "$before" || { echo "The runtime registration no longer needs completion; review CortexPackageDatabase.kt" >&2; exit 1; }
  # Exactly what CortexPackageDatabase.completeStandIn does: the manifest of a package without files is empty.
  "${as_root[@]}" install -m 644 /dev/null "$db/info/$name.md5sums"
  audit 'After runtime registration'
  guest dpkg --verify "$name"
fi
guest /usr/bin/ls --version | grep -F 'GNU coreutils'
guest apt-get check
echo CORTEX_PACKAGE_DB_OK
