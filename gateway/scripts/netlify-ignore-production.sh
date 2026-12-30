#!/usr/bin/env bash
# Netlify convention: exit 0 cancels the build; exit 1 builds it.
# Fail open to a build if cached provenance is unavailable or ambiguous.
# This does not change GitHub CI, preview/branch builds, or publish permissions.
set -u
before=${CACHED_COMMIT_REF:-}
after=${COMMIT_REF:-}
if [[ ${CONTEXT:-} != production ]]; then
  exit 1
fi
if [[ ! "$before" =~ ^[0-9a-fA-F]{40}$ || ! "$after" =~ ^[0-9a-fA-F]{40}$ || "$before" == "$after" ]]; then
  echo "[aksara-deploy] no reliable cached production comparison; build"
  exit 1
fi
root=$(git rev-parse --show-toplevel 2>/dev/null) || exit 1
cd "$root" || exit 1
if ! git cat-file -e "$before^{commit}" 2>/dev/null || ! git cat-file -e "$after^{commit}" 2>/dev/null || ! git merge-base --is-ancestor "$before" "$after"; then
  echo "[aksara-deploy] missing or divergent commit; build"
  exit 1
fi
# Compare the full cached-to-current tree, not only the last commit.
# Every current runtime/build input is gateway-local; docs/tests are not
# deployed. New unclassified files under gateway are conservatively relevant.
# Include shared brain source and future root-level dependency/build inputs.
git diff --quiet --no-ext-diff --no-renames "$before" "$after" -- \
  gateway ':(exclude)gateway/docs/**' ':(exclude)gateway/tests/**' \
  ':(exclude)gateway/README.md' \
  contracts/aksara-brain.json netlify.toml package.json package-lock.json .nvmrc .node-version
status=$?
if [[ $status == 0 ]]; then
  echo "[aksara-deploy] no production gateway input changed; skip Netlify build"
  exit 0
fi
echo "[aksara-deploy] gateway input changed or diff unavailable; build"
exit 1
