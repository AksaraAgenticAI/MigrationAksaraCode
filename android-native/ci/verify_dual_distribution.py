#!/usr/bin/env python3
"""Verify both APKs contain identical executable content and the same pinned workstation."""
import hashlib
import json
import re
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

def release_tag(basic_path, archive_path, manifest_path, source_sha, run_id):
    """Use the actual APK build attempt even if only release-apk is rerun."""
    assert re.fullmatch(r"[a-f0-9]{40}", source_sha)
    assert re.fullmatch(r"[0-9]+", run_id)
    with zipfile.ZipFile(basic_path) as basic:
        assert PAYLOAD not in basic.namelist(), "Basic APK must not embed the workstation"
        assert len([n for n in basic.namelist() if n == DOWNLOAD]) == 1
        assert len([n for n in basic.namelist() if n == MANIFEST]) == 1
        url = json.loads(basic.read(DOWNLOAD))["url"]
        manifest_bytes = basic.read(MANIFEST)
    prefix = "https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/"
    match = re.fullmatch(re.escape(prefix) +
        r"(cortex-qa-" + source_sha + "-" + run_id + r"-[0-9]+)/bootstrap-arm64[.]tar[.]zst", url)
    assert match, "Basic APK release URL does not belong to this source and run"
    assert Path(manifest_path).read_bytes() == manifest_bytes, "Release manifest differs from Basic APK"
    manifest = json.loads(manifest_bytes)
    assert Path(archive_path).stat().st_size == manifest["payloadBytes"], "Release payload size mismatch"
    with open(archive_path, "rb") as stream:
        assert hashlib.file_digest(stream, "sha256").hexdigest() == manifest["payloadSha256"], "Release payload hash mismatch"
    return match.group(1)

GITHUB_ASSET_LIMIT = 2 * 1024**3

def publication_mode(basic_path, full_path, payload_path, full_enabled="true", limit=GITHUB_ASSET_LIMIT):
    """Basic-only is intentional; if Full is enabled it must exist and pass prior checks."""
    assert full_enabled in ("true","false")
    for path in (basic_path, payload_path):
        assert Path(path).is_file() and 0 < Path(path).stat().st_size, f"Missing or empty asset: {path}"
        assert Path(path).stat().st_size < limit, f"Required GitHub release asset exceeds limit: {path}"
    if full_enabled == "false":
        assert not Path(full_path).exists(), "Unexpected Full APK while disabled"
        return "basic-only"
    assert Path(full_path).is_file() and Path(full_path).stat().st_size > 0, f"Missing or empty asset: {full_path}"
    return "dual" if Path(full_path).stat().st_size < limit else "basic-with-workstation"

if __name__ == "__main__":
    if len(sys.argv)>1 and sys.argv[1]=="--publication-mode":
        print(publication_mode(*sys.argv[2:]))
    elif len(sys.argv)>1 and sys.argv[1]=="--release-tag":
        print(release_tag(*sys.argv[2:]))
    else:
        verify(*sys.argv[1:])
