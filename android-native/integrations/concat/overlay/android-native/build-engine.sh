#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# Builds the engine library and its Kotlin bindings for Aksara:
#   build-engine.sh <ndk> <onnxruntime.aar> <jniLibs out> <kotlin out> <abi>...
#
# It differs from upstream's build-rust.sh in two inputs. FFmpeg's source comes from the project's
# GitHub mirror, pinned by digest, and the engine links the ONNX Runtime shared library that Aksara
# already packages instead of downloading a second, static copy.
set -euo pipefail

export ANDROID_NDK_HOME=$1
aar=$2 libraries=$3 bindings=$4
shift 4
here=$(cd "$(dirname "$0")" && pwd)
workspace=$here/../src
# Between releases of the pins nothing here changes, so a CI cache can hold this one folder.
cache=$here/../engine-cache
ffmpeg_version=8.1.4
ffmpeg_sha256=accaca88bdcfa2ee534ab8fbd49c8d6ec204067f203e4113e02dc9c8cb8446b0
cargo_ndk_version=4.1.2

mkdir -p "$cache"
export CARGO_TARGET_DIR=$cache/target
if [ ! -f "$cache/bin/.cargo-ndk-$cargo_ndk_version" ]; then
  (cd "$here" && cargo +stable install -q cargo-ndk --version "$cargo_ndk_version" --locked --root "$cache" --force --target-dir "$cache/tools")
  touch "$cache/bin/.cargo-ndk-$cargo_ndk_version"
fi
export PATH=$cache/bin:$PATH

prebuilt=$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*)
rm -rf "$libraries" "$bindings"
mkdir -p "$libraries" "$bindings"
cd "$workspace"
for abi in "$@"; do
  case $abi in
    arm64-v8a) target=aarch64-linux-android ;;
    x86_64) target=x86_64-linux-android ;;
    *) echo "build-engine.sh: no Rust target for $abi" >&2; exit 2 ;;
  esac
  rustup target add "$target" >&2

  if [ ! -f "$cache/ffmpeg/$target/.$ffmpeg_version" ]; then
    source=$cache/ffmpeg/src/ffmpeg-$ffmpeg_version
    if [ ! -f "$source/configure" ]; then
      mkdir -p "$source"
      curl -fsSL --retry 5 --retry-all-errors -o "$cache/ffmpeg.tar.gz" \
        "https://github.com/FFmpeg/FFmpeg/archive/refs/tags/n$ffmpeg_version.tar.gz"
      echo "$ffmpeg_sha256  $cache/ffmpeg.tar.gz" | sha256sum -c - >&2
      tar -xzf "$cache/ffmpeg.tar.gz" -C "$source" --strip-components=1
      rm "$cache/ffmpeg.tar.gz"
    fi
    FFMPEG_WORK_DIR=$cache/ffmpeg/src FFMPEG_VERSION=$ffmpeg_version \
      bash scripts/ffmpeg-mobile.sh "$target" "$cache/ffmpeg/$target" >&2
    rm -rf "$cache/ffmpeg/src/build-$target"
    touch "$cache/ffmpeg/$target/.$ffmpeg_version"
  fi

  ort=$cache/onnxruntime/$abi
  mkdir -p "$ort"
  unzip -qo -j "$aar" "jni/$abi/libonnxruntime.so" -d "$ort"

  (
    export FFMPEG_DIR=$cache/ffmpeg/$target
    export ANDROID_NDK_ROOT=$ANDROID_NDK_HOME ANDROID_NDK=$ANDROID_NDK_HOME
    export ORT_LIB_LOCATION=$ort ORT_PREFER_DYNAMIC_LINK=1
    export "BINDGEN_EXTRA_CLANG_ARGS_${target//-/_}=--sysroot=$prebuilt/sysroot"
    # 16 KB pages, as Android 15 devices require, and a build ID so that a crash names its symbols.
    export RUSTFLAGS='-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,--build-id=sha1'
    cargo ndk -t "$abi" --platform 26 build --locked --release -p concat-mobile
  )
  mkdir -p "$libraries/$abi"
  cp "$CARGO_TARGET_DIR/$target/release/libconcat_mobile.so" "$libraries/$abi/"
  # ONNX Runtime comes from Aksara's own dependency; everything else but the C++ runtime is Android's.
  needed=$("$prebuilt/bin/llvm-readelf" -d "$libraries/$abi/libconcat_mobile.so" | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p')
  if grep -qx libc++_shared.so <<<"$needed"; then
    cp "$prebuilt/sysroot/usr/lib/$target/libc++_shared.so" "$libraries/$abi/"
  fi
done

(cd "$here/uniffi-bindgen" && cargo run -q --locked --release -- \
  generate --library "$libraries/$1/libconcat_mobile.so" --language kotlin --no-format --out-dir "$bindings")
