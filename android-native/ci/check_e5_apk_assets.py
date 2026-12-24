#!/usr/bin/env python3
"""Verify build-pinned E5 assets are present exactly once in the APK and checksum cleanly."""
from __future__ import annotations

import hashlib
import sys
import zipfile
from pathlib import Path

APK = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("app/build/outputs/apk/debug/app-debug.apk")
EXPECTED = {
    "assets/e5-small/model_O4.onnx": "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0",
    "assets/e5-small/tokenizer.json": "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39",
}
NOTICES = (
    "assets/THIRD_PARTY_NOTICES.md",
    "assets/licenses/MIT.txt",
    "assets/licenses/ONNX-Runtime-MIT.txt",
    "assets/licenses/jni-MIT.txt",
    # Combined APK now includes GPL/AGPL modules, not proprietary Google SDKs.
    "assets/licenses/AGPL-3.0.txt",
    "assets/licenses/GPL-3.0.txt",
    "assets/licenses/MPL-2.0.txt",
    "assets/licenses/TERMUX-TERMINAL-LIBRARIES-SOURCE.md",
    "assets/licenses/THIRD-PARTY-LICENSES.txt",
    "assets/licenses/THIRD-PARTY-RUST-LICENSES.html",
    "assets/licenses/AKSARA-MIT.txt",
    "assets/licenses/Apache-2.0.txt",
)


def digest_entry(archive: zipfile.ZipFile, name: str) -> tuple[str, int]:
    matches = [entry for entry in archive.infolist() if entry.filename == name]
    if len(matches) != 1:
        raise SystemExit(f"Expected exactly one APK entry for {name}; found {len(matches)}.")
    digest = hashlib.sha256()
    size = 0
    with archive.open(matches[0]) as stream:
        while chunk := stream.read(1024 * 1024):
            size += len(chunk)
            digest.update(chunk)
    return digest.hexdigest(), size


def main() -> int:
    if not APK.is_file():
        raise SystemExit(f"APK not found: {APK}")
    with zipfile.ZipFile(APK) as archive:
        names = set(archive.namelist())
        for name in NOTICES:
            if name not in names:
                raise SystemExit(f"Required third-party notice missing from APK: {name}")
        for name, expected in EXPECTED.items():
            actual, size = digest_entry(archive, name)
            if actual != expected:
                raise SystemExit(f"APK asset checksum mismatch for {name}: {actual}")
            if size <= 0:
                raise SystemExit(f"APK asset is empty: {name}")
            print(f"APK asset PASS: {name} ({size:,} bytes, SHA-256 {actual})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
