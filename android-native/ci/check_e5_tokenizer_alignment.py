#!/usr/bin/env python3
"""Fail CI if the project-built ARM64 tokenizer JNI ELF is not 16 KB aligned."""
from __future__ import annotations

import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

APK = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("app/build/outputs/apk/debug/app-debug.apk")
ENTRY = "lib/arm64-v8a/libaksara_hf_tokenizer.so"
MIN_ALIGNMENT = 16 * 1024


def main() -> int:
    if not APK.is_file():
        raise SystemExit(f"APK not found: {APK}")
    with zipfile.ZipFile(APK) as archive:
        try:
            payload = archive.read(ENTRY)
        except KeyError as exc:
            raise SystemExit(f"Required ARM64 tokenizer library missing from APK: {ENTRY}") from exc

    with tempfile.TemporaryDirectory(prefix="aksara-elf-") as directory:
        elf = Path(directory) / "libaksara_hf_tokenizer.so"
        elf.write_bytes(payload)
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
            raise SystemExit("No ELF PT_LOAD segments found in tokenizer JNI library.")
        for alignment in alignments:
            if alignment < MIN_ALIGNMENT:
                raise SystemExit(
                    f"Tokenizer JNI ELF PT_LOAD alignment {alignment:#x} is below 16 KB."
                )
        print(
            "Tokenizer JNI ELF 16 KB alignment: PASS "
            f"({', '.join(hex(value) for value in alignments)})"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
