#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
temp="$(mktemp -d)"
trap 'rm -rf -- "$temp"' EXIT
mkdir "$temp/bin"
install -m 755 "$here/forge-hermes-repro-compiler.sh" "$temp/bin/gcc"
for revision in AbCdEf0123456789 ZxYwVu9876543210; do
  src="$temp/uv-cache/sdists-v10/pypi/pilk/0.2.4/$revision/src"
  mkdir -p "$src"
  printf 'int fixture(void) { return 42; }\n' > "$src/fixture.c"
  (cd "$src"; "$temp/bin/gcc" -g -shared -fPIC fixture.c -o "$temp/$revision.so")
  readelf --debug-dump=info "$temp/$revision.so" > "$temp/$revision.debug"
  grep -q '/usr/src/aksara-hermes/pilk/0.2.4/src' "$temp/$revision.debug"
  if grep -Fq "$revision" "$temp/$revision.debug"; then exit 1; fi
done
cmp "$temp/AbCdEf0123456789.so" "$temp/ZxYwVu9876543210.so"
echo 'Compiler source-prefix fixture: complete ELF bytes match, debug info retained'
