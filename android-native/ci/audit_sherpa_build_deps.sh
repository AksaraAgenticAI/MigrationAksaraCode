#!/usr/bin/env bash
set -euo pipefail
: "${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"
ROOT="$GITHUB_WORKSPACE"
SOURCE="$ROOT/.native-src/sherpa-build-deps"
OUT="$ROOT/.native-build/audit/sherpa-build-deps"
test -d "$SOURCE"
mkdir -p "$OUT"
python3 -m pip install --disable-pip-version-check --no-cache-dir "pluggy==1.0.0" "plugincode==32.0.0" "scancode-toolkit==33.0.0"
scancode --version
if ! command -v syft >/dev/null 2>&1; then
  SYFT_ARCHIVE="$RUNNER_TEMP/syft_1.36.0_linux_amd64.tar.gz"
  SYFT_BIN="$RUNNER_TEMP/syft-bin"
  mkdir -p "$SYFT_BIN"
  curl --fail --location --retry 5 --retry-all-errors --retry-delay 2 \
    "https://github.com/anchore/syft/releases/download/v1.36.0/syft_1.36.0_linux_amd64.tar.gz" \
    -o "$SYFT_ARCHIVE"
  echo "0d196c884396f17f9627611f96d02d2b30f184e7ba6db244fcf02fc9446b4424  $SYFT_ARCHIVE" | sha256sum -c -
  tar -xzf "$SYFT_ARCHIVE" -C "$SYFT_BIN" syft
  export PATH="$SYFT_BIN:$PATH"
fi
scancode --license --copyright --package --info --json-pp "$OUT/sherpa-build-deps-scancode.json" "$SOURCE"
syft "dir:$SOURCE" -o "cyclonedx-json=$OUT/sherpa-build-deps.cdx.json"
find "$SOURCE" -type f \( -iname 'license*' -o -iname 'copying*' -o -iname 'notice*' -o -iname 'patents*' \) -print | sort > "$OUT/sherpa-build-deps-license-files.txt"
test -s "$OUT/sherpa-build-deps-license-files.txt"
