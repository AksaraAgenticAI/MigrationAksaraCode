#!/usr/bin/env python3
"""Turn the prepared Cortex payload into the online distribution.

release:    bind the APK to one verified workstation and the release that will carry it.
published:  bind it to a public release that already carries this exact workstation, for a private QA build.
validation: let a checkout compile, test and package Cortex without the 1.8 GB workstation.
            The app rejects this descriptor, and so does every release check.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys

ARCHIVE = "bootstrap-arm64.tar.zst"
RELEASES = "https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/"
TAG = re.compile(r"aksara-[a-f0-9]{40}-[0-9]+-[0-9]+")
# Releases made before the application had its permanent identity carry the same workstation.
PUBLISHED_TAG = re.compile(r"(?:aksara|cortex-qa)-[a-f0-9]{40}-[0-9]+-[0-9]+")
GITHUB_ASSET_LIMIT = 2 * 1024**3
WHEEL_SHA256 = "160838e0b8565a8b1f67947675886e9fea18aa5e795db7ae531606d68e785cba"
VALIDATION_URL = "about:validation-build"


def sha256(path):
    with open(path, "rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def remove_upstream_leftovers(assets):
    """Drop what must not reach the APK. Kept out of scripts/, whose hash decides a workstation rebuild."""
    (assets / ARCHIVE).unlink(missing_ok=True)
    # The upstream app's ART profile describes its dex, not ours, and collides with our own in a release build.
    shutil.rmtree(assets / "dexopt", ignore_errors=True)


def published_tag(manifest, releases):
    """The newest public release whose archive is byte for byte this workstation."""
    for release in releases:
        if release["draft"] or not PUBLISHED_TAG.fullmatch(release["tag_name"]):
            continue
        if any(asset["name"] == ARCHIVE and asset["state"] == "uploaded" and asset["size"] == manifest["payloadBytes"]
               and asset["digest"] == "sha256:" + manifest["payloadSha256"] for asset in release["assets"]):
            return release["tag_name"]
    sys.exit("::error::No public release carries this workstation, so Cortex could not be installed from a private build. "
             "The workstation sources changed since the last release. See docs/RELEASE_SIGNING.md")


def list_releases():
    repository = RELEASES.split("/", 3)[3].removesuffix("/releases/download/")
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{repository}/releases?per_page=100"], text=True))


def stage_release(payload, assets, tag):
    assert TAG.fullmatch(tag), "Invalid release tag"
    stage_workstation(payload, assets, tag)


def stage_published(payload, assets):
    manifest = json.loads((payload / "workstation-manifest.json").read_text())
    tag = published_tag(manifest, list_releases())
    stage_workstation(payload, assets, tag)
    print("Workstation is downloaded from " + tag)


def stage_workstation(payload, assets, tag):
    manifest = json.loads((payload / "workstation-manifest.json").read_text())
    archive = payload / ARCHIVE
    assert archive.stat().st_size == manifest["payloadBytes"], "Workstation size mismatch"
    assert sha256(archive) == manifest["payloadSha256"], "Workstation hash mismatch"
    assert 0 < manifest["payloadBytes"] < GITHUB_ASSET_LIMIT, "Workstation exceeds GitHub asset limit"
    assert manifest["pnpmVersion"] == "10.34.7" and manifest["ghVersion"] == "2.46.0"
    files = {
        "python_pptx-1.0.2-py3-none-any.whl": WHEEL_SHA256,
        "pnpm-10.34.7.tgz": manifest["pnpmSha256"],
        "gh-linux-arm64": manifest["ghSha256"],
    }
    for name, expected in files.items():
        assert sha256(payload / name) == expected, f"Repair asset hash mismatch: {name}"
    remove_upstream_leftovers(assets)
    for name in ["workstation-manifest.json", *files]:
        shutil.copyfile(payload / name, assets / name)
    (assets / "workstation-download.json").write_text(json.dumps({"url": f"{RELEASES}{tag}/{ARCHIVE}"}))


def stage_validation(assets):
    remove_upstream_leftovers(assets)
    (assets / "workstation-manifest.json").write_text(json.dumps({"schema": 1, "profile": "validation-build"}))
    (assets / "workstation-download.json").write_text(json.dumps({"url": VALIDATION_URL}))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    modes = parser.add_subparsers(dest="mode", required=True)
    release = modes.add_parser("release")
    release.add_argument("payload", type=Path)
    release.add_argument("assets", type=Path)
    release.add_argument("tag")
    published = modes.add_parser("published")
    published.add_argument("payload", type=Path)
    published.add_argument("assets", type=Path)
    modes.add_parser("validation").add_argument("assets", type=Path)
    args = parser.parse_args()
    if args.mode == "release":
        stage_release(args.payload, args.assets, args.tag)
    elif args.mode == "published":
        stage_published(args.payload, args.assets)
    else:
        stage_validation(args.assets)
