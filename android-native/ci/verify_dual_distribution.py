#!/usr/bin/env python3
"""Verify both APKs contain identical executable content and the same pinned workstation."""
import hashlib
import json
import sys
import zipfile
from pathlib import Path

PAYLOAD = "assets/bootstrap-arm64.tar.zst"
DOWNLOAD = "assets/workstation-download.json"
MANIFEST = "assets/workstation-manifest.json"

def digest(archive, name):
    with archive.open(name) as source:
        return hashlib.file_digest(source, "sha256").hexdigest()

def verify(full_path, basic_path, tag):
    with zipfile.ZipFile(full_path) as full, zipfile.ZipFile(basic_path) as basic:
        f, b = set(full.namelist()), set(basic.namelist())
        assert PAYLOAD in f and PAYLOAD not in b
        assert DOWNLOAD in b and DOWNLOAD not in f
        assert full.read(MANIFEST) == basic.read(MANIFEST)
        manifest = json.loads(basic.read(MANIFEST))
        assert full.getinfo(PAYLOAD).file_size == manifest["payloadBytes"]
        payload_zip_bytes = full.getinfo(PAYLOAD).compress_size
        assert digest(full, PAYLOAD) == manifest["payloadSha256"]
        descriptor = json.loads(basic.read(DOWNLOAD))
        assert descriptor["url"] == ("https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/" + tag + "/bootstrap-arm64.tar.zst")
        def content(names):
            return {n for n in names if not n.endswith("/") and not n.startswith("META-INF/") and n not in {PAYLOAD, DOWNLOAD}}
        assert content(f) == content(b), (content(f)-content(b), content(b)-content(f))
        for name in sorted(content(f)):
            assert digest(full, name) == digest(basic, name), "Edition mismatch: " + name
    full_bytes = Path(full_path).stat().st_size
    basic_bytes = Path(basic_path).stat().st_size
    saved = full_bytes - basic_bytes
    # A missing ZIP entry alone is insufficient: incremental ZIP writers can
    # leave its old bytes as unused padding. Permit bounded signing/alignment
    # overhead, but require real savings proportional to the removed payload.
    required_savings = max(1, payload_zip_bytes - 16 * 1024 * 1024)
    assert saved >= required_savings, (
        f"Basic APK not compact: full={full_bytes}, basic={basic_bytes}, "
        f"payload_zip={payload_zip_bytes}, saved={saved}, required={required_savings}"
    )
    print("Basic/Full application parity and pinned workstation verified")

if __name__ == "__main__":
    verify(*sys.argv[1:])
