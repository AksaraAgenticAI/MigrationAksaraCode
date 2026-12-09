#!/usr/bin/env bash
set -euo pipefail
: "${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"
ROOT="$GITHUB_WORKSPACE"
OUT="$ROOT/.native-build/audit"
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
# Optional scoped audit; preserve full existing audit when no components supplied.
if (( $# == 0 )); then set -- llama.cpp sherpa-onnx onnxruntime-android; fi
for component in "$@"; do
  case "$component" in llama.cpp|sherpa-onnx|onnxruntime-android) ;; *) exit 2 ;; esac
  source_dir="$ROOT/.native-src/$component"
  test -d "$source_dir"
  scancode --license --copyright --package --info --json-pp "$OUT/$component-scancode.json" "$source_dir"
  syft "dir:$source_dir" -o "cyclonedx-json=$OUT/$component.cdx.json"
  find "$source_dir" -type f \( -iname 'license*' -o -iname 'copying*' -o -iname 'notice*' -o -iname 'patents*' \) -print | sort > "$OUT/$component-license-files.txt"
  test -s "$OUT/$component-license-files.txt"
done
