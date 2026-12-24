#!/usr/bin/env python3
"""Locate the AGP built-in Kotlin debug bytecode for both Forge graphs."""
import sys
from pathlib import Path


def resolve(app_build: Path) -> Path:
    # AGP 9 built-in Kotlin compiler output (compileDebugKotlin), not the
    # removed Kotlin Android plugin's build/tmp/kotlin-classes/debug output.
    root = app_build / "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
    if not root.is_dir() or not any(
        entry.is_file() and entry.stat().st_size > 0
        for entry in root.rglob("*.class")
    ):
        raise SystemExit(f"Compiled Kotlin debug classes missing or empty: {root}")
    return root


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: kotlin-class-root.py APP_BUILD_DIRECTORY")
    print(resolve(Path(sys.argv[1])))
