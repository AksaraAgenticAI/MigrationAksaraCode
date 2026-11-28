#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LIBS="$ROOT/android-native/app/src/main/jniLibs/arm64-v8a"
readelf -h "$LIBS/libaksara_proot.so" | grep -F AArch64
readelf -h "$LIBS/libaksara_proot_loader.so" | grep -F AArch64
# A compile-successful executable may still abort before PRoot starts.
# Fail the build if PT_TLS regresses to 8-byte alignment.
python3 - "$LIBS/libaksara_proot.so" <<'AKSARA_TLS_CHECK'
import subprocess
import sys
output = subprocess.check_output(["readelf", "-lW", sys.argv[1]], text=True)
segments = [line.split() for line in output.splitlines()
            if line.strip().startswith("TLS ")]
assert segments, "PRoot executable has no PT_TLS; review ARM64 runtime"
alignment = int(segments[0][-1], 0)
assert alignment >= 64, f"PRoot ARM64 PT_TLS alignment {alignment}, Bionic requires >=64"
print(f"Verified ARM64 executable PT_TLS p_align: {alignment} bytes")
AKSARA_TLS_CHECK
