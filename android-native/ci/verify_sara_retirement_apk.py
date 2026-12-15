"""Fail closed on retired Voice renderer and the versioned Sara catalogue."""
import hashlib
import json
import pathlib
import sys
import zipfile
from collections import Counter

# Exact catalogue bytes: original v1.1 except the reviewed PR207 Dear You and voice-personality revisions.
EXPECTED_CATALOGUE = {
    "assets/sara/01_personality.json": "5eb31e61ea405289548419a19a4d2c92cb66d2c5",
    "assets/sara/02_fixed_identity.json": "6948f94013a61d0149afeea978bfb778e9b19867",
    "assets/sara/03_ambient.json": "b88534071ad05a326be166e0c5ca465068049c42",
    "assets/sara/04_dynamic_island.json": "61f432e0cf6f4c35310b729120a8dca3663f6256",
    "assets/sara/05_tell_me.json": "015397f46df09e77f8e815e45db50770b51e71b0",
    "assets/sara/06_my_story.json": "eb8d80897b0065e6d621e218709d5a1a67004e6d",
    "assets/sara/07_your_day.json": "cdb952aa9e9ca54d8952afd64be96d0af5de1dc9",
    "assets/sara/08_dear_you.json": "3b42a12c7d0f3739570b1626b45de8cabf33bdd6",
    "assets/sara/09_voice.json": "4a0d8e9ff9ff6fb716c3a57bfbcf216f8612f9a9",
    "assets/sara/10_governance.json": "aa3516e2ab19f5a14ea7ee1f421fbd8d67ad7ec7",
    "assets/sara/11_qa.json": "31fce5b7770ade0bcd8133eefe1bde9dc84b7e9e",
}


def blob_id(data):
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()


def inspect(apk, expected=EXPECTED_CATALOGUE):
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        retired = [name for name in names if name.lower() in {
            "assets/models/brunette.glb", "assets/avatar_notice.txt"
        } or (name.startswith("lib/") and any(token in name.lower() for token in ("filament", "gltfio")))]
        descriptor = b"Lmy/aksara/engine/avatar/VoiceAvatarView;"
        dex = [name for name in names if name.startswith("classes") and name.endswith(".dex")]
        retired += [name for name in dex if descriptor in archive.read(name)]
        if retired:
            raise ValueError("Retired voice renderer packaged: " + ", ".join(retired))
        if not dex:
            raise ValueError("APK has no DEX entries; invalid verification target")
        counts = Counter(names)
        actual = {name for name in names if name.startswith("assets/sara/") and not name.endswith("/")}
        if actual != set(expected):
            raise ValueError("Sara catalogue inventory differs: missing=" + repr(sorted(set(expected)-actual))
                             + ", unexpected=" + repr(sorted(actual-set(expected))))
        for name, expected_blob in expected.items():
            if counts[name] != 1 or blob_id(archive.read(name)) != expected_blob:
                raise ValueError("Sara catalogue duplicate or byte mismatch: " + name)
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"apk_bytes": apk.stat().st_size, "sha256": digest,
            "retired_renderer_entries": retired, "verified_sara_catalogue_entries": len(expected)}


if __name__ == "__main__":
    try:
        print(json.dumps(inspect(pathlib.Path(sys.argv[1]))))
    except (ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error)) from error
