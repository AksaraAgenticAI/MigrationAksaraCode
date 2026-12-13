"""Fail closed on the retired exclusive Voice renderer, not unrelated media assets."""
import hashlib
import json
import pathlib
import sys
import zipfile

apk = pathlib.Path(sys.argv[1])
with zipfile.ZipFile(apk) as archive:
    names = archive.namelist()
    retired = [name for name in names if name.lower() in {
        "assets/models/brunette.glb", "assets/avatar_notice.txt"
    } or (name.startswith("lib/") and any(token in name.lower() for token in ("filament", "gltfio")))]
    descriptor = b"Lmy/aksara/engine/avatar/VoiceAvatarView;"
    retired += [name for name in names if name.startswith("classes") and name.endswith(".dex") and descriptor in archive.read(name)]
    if retired:
        raise SystemExit("Retired voice renderer packaged: " + ", ".join(retired))
    if not any(name.startswith("classes") and name.endswith(".dex") for name in names):
        raise SystemExit("APK has no DEX entries; invalid verification target")
    if not any(name.startswith("assets/sara/") for name in names):
        raise SystemExit("APK has no Sara catalogue")
with apk.open("rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
print(json.dumps({"apk_bytes": apk.stat().st_size, "sha256": digest, "retired_renderer_entries": retired}))
