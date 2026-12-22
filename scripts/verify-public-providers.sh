#!/usr/bin/env bash
# Ask the real public Free Fallback endpoints fixed synthetic questions through the production Android engine.
#   scripts/verify-public-providers.sh              one question per provider
#   scripts/verify-public-providers.sh kilo --all   every case for one provider
#   AKSARA_LIVE_CASES=vision,tool scripts/verify-public-providers.sh kilo,blockrun   named cases only
# Uses the free allowance of this machine's address. No key, account, history or personal data is involved.
# Extra Gradle arguments can be passed in AKSARA_GRADLE_ARGS. This is not physical-device evidence.
set -euo pipefail
cd "$(dirname "$0")/../android-native"
providers=all
for argument in "$@"; do
  if [ "$argument" = "--all" ]; then export AKSARA_LIVE_CASES=all; else providers="$argument"; fi
done
export AKSARA_LIVE_PUBLIC_PROVIDERS="$providers"
export AKSARA_LIVE_REPORT="$PWD/app/build/public-provider-report.json"
rm -f "$AKSARA_LIVE_REPORT"
# shellcheck disable=SC2086
./gradlew --no-daemon -q ${AKSARA_GRADLE_ARGS:-} :app:testDebugUnitTest --rerun --tests '*PublicProviderLiveTest'
cat "$AKSARA_LIVE_REPORT"
