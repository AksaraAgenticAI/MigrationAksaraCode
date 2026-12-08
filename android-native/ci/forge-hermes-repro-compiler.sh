#!/usr/bin/env bash
# CI-only compiler adapter. Keep debug info and real compiler behavior.
# Canonicalize only the two observed UV source revision prefixes.
set -euo pipefail
case "${0##*/}" in
  gcc) compiler=/usr/bin/gcc ;;
  g++) compiler=/usr/bin/g++ ;;
  *) echo "Unexpected compiler adapter name" >&2; exit 2 ;;
esac
declare -a maps=()
declare -A seen=()
for candidate in "$(pwd -P)" "$@"; do
  if [[ "$candidate" =~ (/[^[:space:]]*/sdists-v10/pypi/(python-olm|pilk)/([0-9.]+)/[A-Za-z0-9_-]{16}/src)(/|$) ]]; then
    prefix="${BASH_REMATCH[1]}"
    canonical="/usr/src/aksara-hermes/${BASH_REMATCH[2]}/${BASH_REMATCH[3]}/src"
    if [[ -z "${seen[$prefix]+x}" ]]; then
      seen[$prefix]=1
      maps+=("-fdebug-prefix-map=$prefix=$canonical")
    fi
  fi
done
if ((${#maps[@]})); then
  exec "$compiler" "$@" "${maps[@]}" -gno-record-gcc-switches
fi
exec "$compiler" "$@"
