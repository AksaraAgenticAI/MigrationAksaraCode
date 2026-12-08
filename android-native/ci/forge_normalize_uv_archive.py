#!/usr/bin/env python3
"""Experimental, offline-only staging transform for the pinned UV cache layout.

Rename archive-v0 buckets by their stable wheel identity and content. Preserve
wheel bytes, revision pointers, and opaque UV records. Fail closed on any
unrecognized reference, collision, or link outside the sealed payload.
"""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import sys

ID = re.compile(r"[A-Za-z0-9_-]{16}")
REVISION = re.compile(r"^(sdists-v10/(?:pypi/[^/]+/[^/]+|editable/[^/]+))/[A-Za-z0-9_-]{16}/")

def walk(root):
    for directory, dirs, files in os.walk(root, followlinks=False):
        for name in sorted(dirs + files):
            yield Path(directory) / name

def canonical_link(path):
    return REVISION.sub(r"\1/@revision/", path)

def digest_bucket(bucket, payload, identity):
    h = hashlib.sha256()
    h.update(identity.encode() + b"\0")
    for path in sorted(walk(bucket)):
        rel = path.relative_to(bucket).as_posix()
        st = path.lstat()
        h.update(json.dumps([rel, stat.S_IFMT(st.st_mode), stat.S_IMODE(st.st_mode)], separators=(",", ":")).encode() + b"\0")
        if path.is_symlink():
            target = path.resolve(strict=True)
            if not target.is_relative_to(payload / "venv") or not target.is_file():
                raise ValueError(f"Unexpected bucket link: {rel}")
            h.update(target.relative_to(payload).as_posix().encode() + b"\0")
            with target.open("rb") as f:
                h.update(hashlib.file_digest(f, "sha256").digest())
        elif path.is_file():
            with path.open("rb") as f:
                h.update(hashlib.file_digest(f, "sha256").digest())
        elif not path.is_dir():
            raise ValueError(f"Unexpected bucket entry: {rel}")
    return base64.urlsafe_b64encode(h.digest()[:12]).decode("ascii")

def normalize(payload):
    payload = payload.resolve(strict=True)
    cache = payload / "uv-cache"
    archive = cache / "archive-v0"
    if archive.is_symlink() or not archive.is_dir():
        raise ValueError("Missing expected archive-v0 directory")
    buckets = {p.name: p for p in archive.iterdir()}
    if not buckets or any(not ID.fullmatch(k) or p.is_symlink() or not p.is_dir() for k,p in buckets.items()):
        raise ValueError("Unrecognized archive bucket layout")
    refs = {k: [] for k in buckets}
    for path in walk(payload):
        if not path.is_symlink() or path.is_relative_to(archive):
            continue
        dest = Path(os.path.normpath(os.path.join(path.parent, os.readlink(path))))
        if not dest.is_relative_to(archive):
            continue
        parts = dest.relative_to(archive).parts
        rel = path.relative_to(cache).as_posix()
        if len(parts) != 1 or parts[0] not in refs or not rel.startswith(("wheels-v7/", "sdists-v10/")):
            raise ValueError(f"Unknown archive reference: {path}")
        refs[parts[0]].append(path)
    if any(len(rows) != 1 for rows in refs.values()):
        raise ValueError("Archive graph is not the observed one-reference-per-bucket layout")
    # Do not guess how to rewrite serialized cache schemas. If an opaque
    # regular record outside archive-v0 references any old ID, abort.
    pattern = re.compile(b"|".join(re.escape(k.encode()) for k in sorted(buckets)))
    for path in walk(cache):
        if path.is_relative_to(archive) or path.is_symlink() or not path.is_file():
            continue
        with path.open("rb") as f:
            carry = b""
            while chunk := f.read(1024 * 1024):
                data = carry + chunk
                if pattern.search(data):
                    raise ValueError(f"Opaque archive ID reference: {path.relative_to(cache)}")
                carry = data[-15:]
    mapping = {}
    for old, bucket in sorted(buckets.items()):
        identity = canonical_link(refs[old][0].relative_to(cache).as_posix())
        mapping[old] = digest_bucket(bucket, payload, identity)
    if len(set(mapping.values())) != len(mapping):
        raise ValueError("Canonical bucket collision")
    if any(new in buckets and new != old for old,new in mapping.items()):
        raise ValueError("Canonical ID overlaps existing bucket")
    for old, new in mapping.items():
        if old == new:
            continue
        bucket = buckets[old]
        dest = archive / new
        bucket.rename(dest)
        link = refs[old][0]
        link.unlink()
        link.symlink_to(os.path.relpath(dest, link.parent))
        if link.resolve(strict=True) != dest:
            raise ValueError("Broken rewritten reference")
    return {"schema":1, "buckets":len(mapping), "renamed":sum(a!=b for a,b in mapping.items()), "opaque_metadata_rewritten":False}

if __name__ == "__main__":
    result = normalize(Path(sys.argv[1]))
    Path(sys.argv[2]).write_text(json.dumps(result, indent=2, sort_keys=True)+"\n")
