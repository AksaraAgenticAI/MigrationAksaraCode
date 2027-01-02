#!/usr/bin/env bash
# Prepare a checkout to compile, test and package the default Cortex application.
# Needs an authenticated GitHub CLI: the upstream runtime is attestation-checked.
set -euo pipefail
cd "$(dirname "$0")/.."
bash scripts/prepare-cortex-preview.sh
bash scripts/prepare-cortex-runtime.sh
python3 ci/stage_online_workstation.py validation app/build/generated/cortex/assets
echo "Cortex is ready to build. The workstation itself is only downloadable from a published release."
