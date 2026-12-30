#!/usr/bin/env bash
# Inspect compiled production variants, never just Gradle source.
set -euo pipefail
apk=${1:?APK required}
analyzer="$(command -v apkanalyzer || find "$ANDROID_HOME/cmdline-tools" -path '*/bin/apkanalyzer' -type f -print -quit)"
test -x "$analyzer"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
"$analyzer" dex code --class my.aksara.nativeapp.core.network.BackendRoutes "$apk" > "$tmp/routes"
grep -F 'https://aksara-native-gateway.netlify.app' "$tmp/routes"
grep -F '"/api/aksara-native-stream"' "$tmp/routes"
"$analyzer" dex code --class my.aksara.nativeapp.feature.chat.ChatViewModel "$apk" > "$tmp/chat"
grep -F 'https://aksara-native-gateway.netlify.app' "$tmp/chat"
"$analyzer" dex code --class my.aksara.nativeapp.core.network.ChatTransportBudget "$apk" > "$tmp/budget"
grep -Ei '0x71c|\b1820\b' "$tmp/budget"
grep -Ei '0x1c1380|\b1840000\b' "$tmp/budget"
