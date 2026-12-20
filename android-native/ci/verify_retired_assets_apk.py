"""Fail closed on retired Voice renderer and obsolete companion assets."""
import hashlib
import json
import pathlib
import sys
import zipfile


def inspect(apk):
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
        if any(name.startswith("assets/sara/") or pathlib.PurePosixPath(name).name.startswith("sara_") for name in names):
            raise ValueError("Retired companion resources in APK")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"apk_bytes": apk.stat().st_size, "sha256": digest,
            "retired_renderer_entries": retired}


if __name__ == "__main__":
    try:
        print(json.dumps(inspect(pathlib.Path(sys.argv[1]))))
    except (ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error)) from error
