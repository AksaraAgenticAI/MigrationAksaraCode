#!/usr/bin/env python3
"""Narrow source adaptation for the reviewed Ubuntu tar security backport."""
import pathlib
import re
import sys

root = pathlib.Path(sys.argv[1])
version = sys.argv[2]
if version != "1.35+dfsg-4ubuntu0.4":
    raise SystemExit("Unreviewed Ubuntu tar source version: " + version)
header = root / "gnu/fcntl.in.h"
content = header.read_text()
pattern = r"(_GL_FUNCDECL_SYS\s*\(openat2,\s*int,\s*\([^;]+?\))\s*,\s*(_GL_ARG_NONNULL\s*\(\(2,\s*3\)\))\s*\);"
fixed, count = re.subn(pattern, r"\1 \2);", content)
if count != 1:
    raise SystemExit("Expected exactly one reviewed openat2 declaration")
header.write_text(fixed)
changelog = root / "debian/changelog"
old = changelog.read_text()
if not old.startswith("tar (" + version + ")"):
    raise SystemExit("Unexpected upstream changelog")
changelog.write_text(
    "tar (" + version + "+aksara1) resolute; urgency=medium\n\n"
    "  * Use the existing Gnulib openat2 fallback on ENOSYS.\n"
    "  * Adapt the backported declaration to the existing macro signature.\n"
    "  * Retain Ubuntu security patches and run extraction regression tests.\n\n"
    " -- Aksara Engineering <engineering@localhost>  Mon, 14 Dec 2026 00:00:00 +0000\n\n"
    + old
)
