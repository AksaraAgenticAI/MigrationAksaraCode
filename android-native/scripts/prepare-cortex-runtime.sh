#!/usr/bin/env bash
# The Cortex runtime of the application: loader, preloaded library, PTY library, shell tools and Kotlin sources.
# Runs after prepare-cortex-preview.sh, which provides the Ubuntu base image and its matching glibc development files
# from the release the published workstation was built with. Newer runtimes work with that image, so the runtime moves
# on here without rebuilding it. This file is not an input of the workstation image for that reason.
set -euo pipefail
cd "$(dirname "$0")/.."
PIN=50ccea5b22f029d576a6810d3dd0d4786424ebcf
TAG=v1.40.2
UPSTREAM=ssfuisu/cortex
PACKAGE="cortex-runtime-${TAG#v}"
OUT=app/build/generated/cortex
test -d "$OUT/assets" && test -d "$OUT/java/org/cortex/terminal" || { echo "Run prepare-cortex-preview.sh first" >&2; exit 1; }
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT
git init -q "$TEMP/source"
git -C "$TEMP/source" remote add origin "https://github.com/$UPSTREAM.git"
git -C "$TEMP/source" fetch --depth=1 origin "refs/tags/$TAG"
git -C "$TEMP/source" checkout --detach FETCH_HEAD
test "$(git -C "$TEMP/source" rev-parse HEAD)" = "$PIN"
gh release download "$TAG" --repo "$UPSTREAM" --pattern "$PACKAGE.zip" --pattern SHA256SUMS.txt --dir "$TEMP"
(
  cd "$TEMP"
  awk -v name="$PACKAGE.zip" '$2==name || $2=="*"name {print}' SHA256SUMS.txt > selected.sha256
  test "$(wc -l < selected.sha256)" -eq 1
  sha256sum -c selected.sha256
  gh attestation verify "$PACKAGE.zip" --repo "$UPSTREAM" --source-digest "$PIN"
)
python3 ci/install_cortex_runtime.py "$TEMP/source" "$TEMP/$PACKAGE.zip" "$PACKAGE" "$OUT"
printf 'Cortex %s\nSource: https://github.com/%s/tree/%s\n' "$TAG" "$UPSTREAM" "$PIN" > "$OUT/assets/cortex-licenses/RUNTIME.txt"
echo "Prepared attested Cortex $TAG runtime"
