#!/usr/bin/env python3
"""Import the exact reviewed Sara v1.1 JSON catalog, not regenerated translations."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

VERSION = "1.1"
SOURCE_SHA256 = "52da93fab6bb667cf53d474f42982e333f020415be8901036e07d12b7cbf61a6"
NAMES = (
    "01_personality.json", "02_fixed_identity.json", "03_ambient.json",
    "04_dynamic_island.json", "05_tell_me.json", "06_my_story.json",
    "07_your_day.json", "08_dear_you.json", "09_voice.json",
    "10_governance.json", "11_qa.json",
)
ROOT = Path(__file__).resolve().parents[1]

def load(source):
    if hashlib.sha256(source.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise ValueError("Source ZIP does not match the reviewed v1.1 package")
    with zipfile.ZipFile(source) as archive:
        if archive.testzip() is not None:
            raise ValueError("Corrupt Sara ZIP")
        manifest = json.loads(archive.read("manifest.json"))
        if manifest["version"] != VERSION:
            raise ValueError("Unexpected Sara content version")
        records = {x["path"]: x for x in manifest["files"]}
        if len(records) != 25 or len(archive.namelist()) != 26:
            raise ValueError("Unexpected package inventory")
        for path, record in records.items():
            data = archive.read(path)
            if len(data) != record["bytes"] or hashlib.sha256(data).hexdigest() != record["sha256"]:
                raise ValueError("Checksum mismatch: " + path)
        assets = {}
        for name in NAMES:
            data = archive.read("json/" + name)
            doc = json.loads(data)
            if "content" not in doc:
                raise ValueError("Missing content: " + name)
            assets[name] = data
        if len(json.loads(assets["03_ambient.json"])["content"]["entries"]) != 300:
            raise ValueError("Unexpected Ambient count")
        return assets

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--check", action="store_true", help="Validate package without writing")
    parser.add_argument("--destination", type=Path, default=ROOT / "app/src/main/assets/sara")
    args = parser.parse_args()
    assets = load(args.source)
    if not args.check:
        args.destination.mkdir(parents=True, exist_ok=True)
        # This importer verifies the archived v1.1 package, not later editorial revisions.
        for name, data in assets.items():
            target = args.destination / name
            if target.exists() and target.read_bytes() != data:
                raise ValueError("Refusing to overwrite a revised catalogue: " + name)
        for name, data in assets.items():
            (args.destination / name).write_bytes(data)
    print(f"Sara {VERSION}: {len(assets)} JSON assets verified" + (" (check only)" if args.check else " and imported"))

if __name__ == "__main__":
    main()
