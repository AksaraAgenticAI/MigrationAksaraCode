#!/usr/bin/env python3
"""Describe a signed Aksara APK for the in-app updater, from the APK itself and contracts/aksara-release.json.

create: write the metadata asset. Refuses an APK that is not the official package with the official signature.
title:  print the public release title.
notes:  print the release notes for the GitHub page.

Release notes come from a person, in RELEASE_NOTES: one short line each, separated by "|" or a new line.
A line that starts with "Fixed:" is listed under Fix, here and in the application.
Nothing is written on their behalf; without notes the release says so.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import sys

from sign_release_apk import CERTIFICATE, IDENTITY, ReleaseError, certificate, run, tool, verify_identity, verify_signature

SCHEMA = 1
MAX_LINES, MAX_LENGTH = 12, 200
FIXED = "fixed:"


def notes(text):
    lines = [re.sub(r"^[-*•]\s+", "", line.strip()) for line in re.split(r"[|\r\n]", text)]
    lines = [line for line in lines if line]
    if len(lines) > MAX_LINES or any(len(line) > MAX_LENGTH for line in lines):
        raise ReleaseError(f"Release notes allow {MAX_LINES} lines of {MAX_LENGTH} characters")
    if any(not line.isprintable() for line in lines):
        raise ReleaseError("Release notes contain a control character")
    return lines


def page(lines):
    fixes = [line[len(FIXED):].strip() for line in lines if line.lower().startswith(FIXED)]
    news = [line for line in lines if not line.lower().startswith(FIXED)]
    sections = ["\n".join([heading, "", *("- " + line for line in part)]) for heading, part in (("What's New", news), ("Fix", fixes)) if part]
    return "\n\n".join(sections) or "No release notes were provided."


def describe(apk, version_code, commit, note_lines):
    if apk.name != IDENTITY["apkAsset"]:
        raise ReleaseError(f"The APK asset must be named {IDENTITY['apkAsset']}")
    if not re.fullmatch(r"[a-f0-9]{40}", commit):
        raise ReleaseError("The source commit must be a full SHA")
    official = IDENTITY["certificateSha256"]
    if os.environ.get(CERTIFICATE) and certificate() != official:
        raise ReleaseError(f"{CERTIFICATE} differs from contracts/aksara-release.json; installed copies would refuse the update")
    verify_signature(apk, official)
    verify_identity(apk, version_code)
    badging = run([tool("aapt"), "dump", "badging", str(apk)]).stdout
    version_name = re.search(r"^package: .*? versionName='([^']+)'", badging, re.M)
    min_sdk = re.search(r"^sdkVersion:'([0-9]+)'", badging, re.M)
    native = re.search(r"^native-code: (.+)$", badging, re.M)
    if not version_name or not min_sdk or not native:
        raise ReleaseError("The APK does not state its version name, minimum Android version and ABI")
    with open(apk, "rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {
        "schema": SCHEMA,
        "product": IDENTITY["product"],
        "releaseName": IDENTITY["releaseName"],
        "applicationId": IDENTITY["applicationId"],
        "versionCode": version_code,
        "versionName": version_name[1],
        "apk": {"asset": apk.name, "bytes": apk.stat().st_size, "sha256": digest},
        "certificateSha256": official,
        "abis": re.findall(r"'([^']+)'", native[1]),
        "minSdk": int(min_sdk[1]),
        "notes": note_lines,
        "commit": commit,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    modes = parser.add_subparsers(dest="mode", required=True)
    create = modes.add_parser("create")
    create.add_argument("apk", type=Path)
    create.add_argument("folder", type=Path)
    create.add_argument("--version-code", type=int, required=True)
    create.add_argument("--commit", required=True)
    modes.add_parser("title")
    modes.add_parser("notes")
    args = parser.parse_args()
    try:
        lines = notes(os.environ.get("RELEASE_NOTES", ""))
        if args.mode == "title":
            print(f"{IDENTITY['product']} {IDENTITY['releaseName']}")
        elif args.mode == "notes":
            print(page(lines))
        else:
            data = describe(args.apk, args.version_code, args.commit, lines)
            (args.folder / IDENTITY["metadataAsset"]).write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")
            print(f"Release metadata: OK, {len(lines)} note lines")
    except ReleaseError as error:
        sys.exit(f"::error::{error}")


if __name__ == "__main__":
    main()
