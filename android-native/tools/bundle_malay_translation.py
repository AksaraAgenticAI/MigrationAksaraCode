#!/usr/bin/env python3
"""Prepare immutable Mozilla Malay/English assets at build time, never on-device."""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import tempfile

import pinned_download


def valid(path, expected):
    if not path.is_file() or path.stat().st_size != expected["bytes"]:
        return False
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest() == expected["sha256"]


def prepare(root, entries):
    root.mkdir(parents=True, exist_ok=True)
    for entry in entries:
        dest = root / entry["path"]
        dest.parent.mkdir(parents=True, exist_ok=True)
        if valid(dest, entry):
            continue
        fd, temp_name = tempfile.mkstemp(dir=dest.parent, prefix=dest.name + ".")
        os.close(fd)
        temp = Path(temp_name)
        try:
            def save(response):
                with gzip.GzipFile(fileobj=response) as src, temp.open("wb") as out:
                    remaining = entry["bytes"]
                    while remaining:
                        chunk = src.read(min(65536, remaining))
                        if not chunk:
                            raise ValueError("Truncated model: " + entry["path"])
                        out.write(chunk)
                        remaining -= len(chunk)
                    if src.read(1):
                        raise ValueError("Model size mismatch: " + entry["path"])
            pinned_download.fetch(entry["url"], 120, save)
            if not valid(temp, entry):
                raise ValueError("Model checksum mismatch: " + entry["path"])
            os.replace(temp, dest)
        finally:
            temp.unlink(missing_ok=True)
    manifest = "".join(f'{e["path"]}\t{e["bytes"]}\t{e["sha256"]}\n' for e in entries)
    tmp = root / "manifest.tsv.tmp"
    tmp.write_text(manifest, encoding="utf-8")
    os.replace(tmp, root / "manifest.tsv")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pins", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    prepare(args.output / "translation-malay-v1", json.loads(args.pins.read_text(encoding="utf-8"))["artifacts"])
