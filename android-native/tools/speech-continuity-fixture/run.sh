#!/usr/bin/env bash
set -euo pipefail
: "${KOTLIN_COMPILER_CP:?Set this to the Kotlin 2.1.21 compiler/runtime classpath, including kotlinx-coroutines-core-jvm; do not include the Android SDK jar}"
here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
repo=$(git -C "$here" rev-parse --show-toplevel)
voice=android-native/app/src/main/java/my/aksara/nativeapp/feature/voice
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git -C "$repo" show "${1:-a00a656b2e100c619057b404212fe4e0241a4cd6}:$voice/AksaraSpeechInput.kt" > "$tmp/baseline.kt"
for mode in baseline patched; do
  git -C "$repo" show "e3b1cd98ac2db9949b1b04c2d5b905e7ee66843b:$voice/AksaraSpeechInput.kt" > "$tmp/patched.kt"
  source="$tmp/patched.kt"
  if [[ "$mode" == baseline ]]; then source="$tmp/baseline.kt"; fi
  java -cp "$KOTLIN_COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "$KOTLIN_COMPILER_CP" -d "$tmp/$mode.jar" \
    "$here"/fake-android/*.kt "$here"/project-doubles/*.kt "$here"/Harness.kt \
    "$repo/$voice/"{SpeechSegments,VoiceCaptureLease,SpeechModelReadiness}.kt "$source"
  java -cp "$KOTLIN_COMPILER_CP:$tmp/$mode.jar" my.aksara.nativeapp.feature.voice.HarnessKt "$mode"
done
