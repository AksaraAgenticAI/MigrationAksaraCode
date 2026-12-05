#!/usr/bin/env python3
"""Fail CI if any native ELF shipped in the APK lacks 16 KB PT_LOAD alignment."""
from __future__ import annotations

import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

APK = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("app/build/outputs/apk/debug/app-debug.apk")
REQUIRED = "lib/arm64-v8a/libaksara_hf_tokenizer.so"
MIN_ALIGNMENT = 16 * 1024


def main() -> int:
    if not APK.is_file():
        raise SystemExit(f"APK not found: {APK}")
    with zipfile.ZipFile(APK) as archive:
        names = archive.namelist()
        if names.count(REQUIRED) != 1:
            raise SystemExit(f"Expected exactly one ARM64 tokenizer library in APK: {REQUIRED}")
        entries = [name for name in names if name.startswith("lib/arm64-v8a/") and name.endswith(".so")]
        if not entries:
            raise SystemExit("APK contains no ARM64 native libraries to verify.")
        failures = []
        with tempfile.TemporaryDirectory(prefix="aksara-elf-") as directory:
            root = Path(directory)
            for index, name in enumerate(entries):
                elf = root / f"{index}.so"
                elf.write_bytes(archive.read(name))
                result = subprocess.run(
                    ["readelf", "-lW", str(elf)],
                    check=True,
                    capture_output=True,
                    text=True,
                )
                alignments = []
                for line in result.stdout.splitlines():
                    columns = line.split()
                    if columns and columns[0] == "LOAD":
                        alignments.append(int(columns[-1], 0))
                if not alignments:
                    failures.append(f"{name}: no ELF PT_LOAD segments")
                    continue
                if any(alignment < MIN_ALIGNMENT for alignment in alignments):
                    failures.append(f"{name}: " + ", ".join(hex(value) for value in alignments))
        if failures:
            raise SystemExit("Native ELF 16 KB alignment failure:\n" + "\n".join(failures))
    print(f"ARM64 ELF 16 KB alignment: PASS ({len(entries)} shared libraries)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
