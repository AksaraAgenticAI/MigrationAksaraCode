#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_NDK:?ANDROID_NDK must point to the installed Android NDK}"
: "${ANDROID_HOME:?ANDROID_HOME must point to the Android SDK}"
: "${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"

ROOT="$GITHUB_WORKSPACE"
WORK="$ROOT/.native-build/sherpa-onnx"
ORT_VERSION="1.31.1"
SHERPA_COMMIT="38016c6e0622e90bf417c35e8b47e0eb805af417"
MAVEN_BASE="https://maven-central.storage-download.googleapis.com/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION"
AAR="$WORK/onnxruntime-android-$ORT_VERSION.aar"
mkdir -p "$WORK/ort"

curl --fail --location --retry 5 --retry-all-errors --retry-delay 2 "$MAVEN_BASE/onnxruntime-android-$ORT_VERSION.aar" -o "$AAR"
# Verify the same immutable Maven coordinate from an independent mirror. Central can rate-limit CI.
MIRROR_URL="https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar"
if ! curl --fail --location --retry 5 --retry-all-errors --retry-delay 2 "$MIRROR_URL" -o "$AAR.mirror"; then
  MIRROR_URL="https://maven.aliyun.com/repository/central/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar"
  curl --fail --location --retry 5 --retry-all-errors --retry-delay 2 "$MIRROR_URL" -o "$AAR.mirror"
fi
cmp "$AAR" "$AAR.mirror"
ACTUAL="$(sha256sum "$AAR" | awk '{print $1}')"
rm "$AAR.mirror"
grep -F "onnxruntime-android:$ORT_VERSION" "$ROOT/android-native/app/build.gradle.kts"
unzip -q -o "$AAR" -d "$WORK/ort"
test -s "$WORK/ort/jni/arm64-v8a/libonnxruntime.so"
ORT_HEADER="$(find "$WORK/ort/headers" -type f -name onnxruntime_c_api.h -print -quit)"
test -n "$ORT_HEADER"
export SHERPA_ONNXRUNTIME_INCLUDE_DIR="$(dirname "$ORT_HEADER")"

git clone --filter=blob:none --recurse-submodules https://github.com/k2-fsa/sherpa-onnx.git "$WORK/source"
git -C "$WORK/source" checkout --detach "$SHERPA_COMMIT"
git -C "$WORK/source" submodule update --init --recursive
test "$(git -C "$WORK/source" rev-parse HEAD)" = "$SHERPA_COMMIT"

# sherpa's pinned Android script predates the NDK 28+ 16 KB default.
# Enable the NDK flexible page-size linker option without changing the pinned source revision.
python3 - "$WORK/source/build-android-arm64-v8a.sh" <<'PY'
import pathlib
import sys
path = pathlib.Path(sys.argv[1])
source = path.read_text()
needle = "    -DANDROID_PLATFORM=$SHERPA_ONNX_ANDROID_PLATFORM .."
replacement = "    -DANDROID_PLATFORM=$SHERPA_ONNX_ANDROID_PLATFORM \\\n    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON .."
if needle not in source:
    raise SystemExit("Pinned sherpa Android build script changed; review the 16 KB page-size patch")
path.write_text(source.replace(needle, replacement, 1))
PY

export BUILD_SHARED_LIBS=ON
export SHERPA_ONNXRUNTIME_LIB_DIR="$WORK/ort/jni/arm64-v8a"
export SHERPA_ONNX_ENABLE_TTS=ON
export SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF
export SHERPA_ONNX_ENABLE_BINARY=OFF
export SHERPA_ONNX_ENABLE_C_API=ON
export SHERPA_ONNX_ENABLE_RKNN=OFF
export SHERPA_ONNX_ENABLE_QNN=OFF
export SHERPA_ONNX_ANDROID_PLATFORM=android-31
export ANDROID_NDK
cd "$WORK/source"
./build-android-arm64-v8a.sh

INSTALL="$WORK/source/build-android-arm64-v8a/install"
test -s "$INSTALL/lib/libsherpa-onnx-jni.so"
test -s "$INSTALL/lib/libsherpa-onnx-c-api.so"
test -s "$INSTALL/lib/libonnxruntime.so"
cmp "$WORK/ort/jni/arm64-v8a/libonnxruntime.so" "$INSTALL/lib/libonnxruntime.so"

TOOLCHAIN="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
READ_ELF="$TOOLCHAIN/llvm-readelf"
NM="$TOOLCHAIN/llvm-nm"
# Reads all of the output before searching it: "tool | grep -q" stops reading at the first match, and a
# tool that is still writing then fails (LLVM exits with 74), so a passed check could end the build.
assert_output_has() {
  local expected="$1" output
  shift
  output="$("$@")"
  grep -qF -- "$expected" <<< "$output"
}
assert_16k_alignment() {
  local file="$1"
  local alignments
  alignments="$("$READ_ELF" -lW "$file" | awk '$1 == "LOAD" { print $NF }')"
  test -n "$alignments"
  for alignment in $alignments; do
    if (( alignment < 0x4000 )); then
      echo "16 KB page alignment missing: $file has LOAD alignment $alignment" >&2
      return 1
    fi
  done
}
assert_16k_alignment "$WORK/ort/jni/arm64-v8a/libonnxruntime.so"
assert_output_has 'AArch64' "$READ_ELF" -h "$INSTALL/lib/libsherpa-onnx-jni.so"
assert_16k_alignment "$INSTALL/lib/libsherpa-onnx-jni.so"
assert_16k_alignment "$INSTALL/lib/libsherpa-onnx-c-api.so"
assert_output_has 'libonnxruntime.so' "$READ_ELF" -d "$INSTALL/lib/libsherpa-onnx-c-api.so"
assert_output_has 'SherpaOnnxGetOnnxruntimeVersionStr' "$NM" -D --defined-only "$INSTALL/lib/libsherpa-onnx-c-api.so"

cmake -S "$ROOT/android-native/engine/speech-local/src/main/cpp" \
  -B "$WORK/aksara-jni-build" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-31 \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DSHERPA_SOURCE_DIR="$WORK/source" \
  -DSHERPA_INSTALL_LIB_DIR="$INSTALL/lib" \
  -DONNXRUNTIME_INCLUDE_DIR="$SHERPA_ONNXRUNTIME_INCLUDE_DIR" \
  -DONNXRUNTIME_LIB_DIR="$WORK/ort/jni/arm64-v8a" \
  -DCMAKE_BUILD_TYPE=Release
cmake --build "$WORK/aksara-jni-build" --parallel 2
assert_output_has 'AArch64' "$READ_ELF" -h "$WORK/aksara-jni-build/libaksara_speech_local_jni.so"
assert_output_has 'libsherpa-onnx-c-api.so' "$READ_ELF" -d "$WORK/aksara-jni-build/libaksara_speech_local_jni.so"
assert_16k_alignment "$WORK/aksara-jni-build/libaksara_speech_local_jni.so"

mkdir -p "$ROOT/.native-build/artifacts/sherpa-onnx-arm64"
mkdir -p "$ROOT/.native-build/artifacts/sherpa-build-deps"
for dep in "$WORK/source/build-android-arm64-v8a/_deps/"*-src; do
  [ -d "$dep" ] || continue
  cp -a "$dep" "$ROOT/.native-build/artifacts/sherpa-build-deps/"
done
cp "$INSTALL/lib/libsherpa-onnx-c-api.so" "$ROOT/.native-build/artifacts/sherpa-onnx-arm64/"
cp "$WORK/ort/jni/arm64-v8a/libonnxruntime.so" "$ROOT/.native-build/artifacts/sherpa-onnx-arm64/"
cp "$WORK/aksara-jni-build/libaksara_speech_local_jni.so" "$ROOT/.native-build/artifacts/sherpa-onnx-arm64/"
cp "$WORK/source/LICENSE" "$ROOT/.native-build/artifacts/sherpa-onnx-arm64/"
ARTIFACT_DIR="$ROOT/.native-build/artifacts/sherpa-onnx-arm64"
assert_output_has "VERS_$ORT_VERSION" strings "$WORK/ort/jni/arm64-v8a/libonnxruntime.so"
printf 'ONNX Runtime Android %s\\n' "$ORT_VERSION" > "$ARTIFACT_DIR/ONNX-Runtime-version.txt"
{
  for library in "$ARTIFACT_DIR"/*.so; do
    printf '== %s ==\\n' "$(basename "$library")"
    "$READ_ELF" -d "$library" | grep 'NEEDED' || true
  done
} > "$ARTIFACT_DIR/DT_NEEDED.txt"
printf 'sherpa-onnx=%s\nonnxruntime-android=%s\nonnxruntime-aar-sha256=%s\n' "$SHERPA_COMMIT" "$ORT_VERSION" "$ACTUAL" > "$ROOT/.native-build/artifacts/sherpa-onnx-arm64/SOURCE-PINS.txt"
(cd "$ROOT/.native-build/artifacts/sherpa-onnx-arm64" && sha256sum *.so LICENSE SOURCE-PINS.txt ONNX-Runtime-version.txt DT_NEEDED.txt > SHA256SUMS)
