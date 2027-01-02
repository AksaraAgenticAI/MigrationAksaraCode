#!/usr/bin/env python3
"""Refuses an APK that carries a credential of the gateway or of a provider. Names the file, never the value.

It looks for the shapes of private keys and provider credentials in every entry, and for the exact value of each server
variable that happens to be set where it runs. A key that an integrated app publishes on purpose is known by its digest.
"""
from __future__ import annotations

import hashlib
import os
import re
import sys
import zipfile

SHAPES = {
    "private key": (b'PRIVATE KEY-----', rb"-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----\s+[A-Za-z0-9+/=\s]{100}"),
    "Google API key": (b'AIza', rb"(?<![A-Za-z0-9_-])AIza[A-Za-z0-9_-]{35}(?![A-Za-z0-9_-])"),
    "Groq key": (b'gsk_', rb"(?<![A-Za-z0-9_])gsk_[A-Za-z0-9]{40,}"),
    "OpenRouter key": (b'sk-or-v1-', rb"sk-or-v1-[a-f0-9]{48,}"),
    "OpenAI key": (b"sk-proj-", rb"(?<![A-Za-z0-9_-])sk-proj-[A-Za-z0-9_-]{32,}"),
    "Anthropic key": (b"sk-ant-", rb"(?<![A-Za-z0-9_-])sk-ant-[A-Za-z0-9_-]{32,}"),
    "GitHub token": (b"gh", rb"(?<![A-Za-z0-9_])gh[pousr]_[A-Za-z0-9]{36,}"),
    "GitHub access token": (b"github_pat_", rb"github_pat_[A-Za-z0-9_]{60,}"),
    "AWS key": (b'AKIA', rb"(?<![A-Z0-9])AKIA[A-Z0-9]{16}(?![A-Z0-9])"),
}
SERVER = re.compile(r"(?:SECRET|TOKEN|API_KEY(?:_\d)?|PASSWORD|RATE_SALT)$")
# SHA-256 of keys that open-source apps publish in their own source for everybody: value is public, no account of ours.
PUBLISHED = {
    "2bea43e3f40eb708710f40552321c9486c28bca9b61ac45eac3afacf6006381f": "Stream (NewPipe, PoTokenWebView.kt): the key of YouTube's own web page",
    "a34e2c740885e3170e6ecfe1054cbc4fa7d6fb2aa45014f4c73c21e6bcef8a70": "Warden's engine (elazarl/goproxy): the sample certificate authority in its source, trusted by nothing",
}


def server_values(environment=os.environ):
    return {name: value.encode() for name, value in environment.items() if SERVER.search(name) and len(value) >= 16}


def findings(apk, values):
    found = []
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            data = archive.read(entry)
            for name, (start, shape) in SHAPES.items():
                if start not in data:
                    continue
                for match in re.finditer(shape, data):
                    digest = hashlib.sha256(match[0]).hexdigest()
                    if digest not in PUBLISHED:
                        found.append((entry.filename, name, digest[:12]))
            found += [(entry.filename, "value of " + name, "-") for name, value in values.items() if value in data]
    return sorted(set(found))


def main():
    found = findings(sys.argv[1], server_values())
    for name, kind, digest in found:
        print(f"::error::{name} holds a {kind} (digest {digest})")
    if found:
        sys.exit(1)
    print("No credential of the gateway or of a provider in the APK")


if __name__ == "__main__":
    main()
