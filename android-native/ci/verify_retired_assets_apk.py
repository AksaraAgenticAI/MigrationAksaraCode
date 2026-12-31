"""Fail closed on retired Voice renderer, obsolete companion assets and retired media applications."""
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
        # Music Player and Video Editor were retired; their classes and artwork must not ship.
        media = [b"Lmy/aksara/nativeapp/feature/chat/videoeditor/",
                 b"Lmy/aksara/nativeapp/feature/chat/AksaraMediaSessionService;",
                 b"Lmy/aksara/nativeapp/feature/chat/AksaraOpenMusic;",
                 b"Lmy/aksara/nativeapp/feature/chat/AksaraStreamingCatalog;"]
        retired_media = [name for name in dex if any(token in archive.read(name) for token in media)]
        retired_media += [name for name in names if pathlib.PurePosixPath(name).name.startswith("humanistic_music_player")]
        # Failed Video/Office/Learning/World workspaces must not ship in any form.
        retired_media += [name for name in names if name.startswith("assets/world/") or name.endswith("EXPLORE-PORTS.txt")]
        workspace = [b"Lmy/aksara/nativeapp/feature/explore/", b"media3-transformer", b"androidx/media3/transformer/"]
        retired_media += [name for name in dex if any(token in archive.read(name) for token in workspace)]
        if retired_media:
            raise ValueError("Retired media application packaged: " + ", ".join(retired_media))
        # The first Sara was retired. The VRM character has the same name, and only these two files.
        character = {"sara.vrm", "sara_in_the_mist.webp"}
        companion = [name for name in names if (name.startswith("assets/sara/") or pathlib.PurePosixPath(name).name.startswith("sara_"))
                     and pathlib.PurePosixPath(name).name not in character]
        if companion:
            raise ValueError("Retired companion resources in APK: " + ", ".join(companion))
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"apk_bytes": apk.stat().st_size, "sha256": digest,
            "retired_renderer_entries": retired}


if __name__ == "__main__":
    try:
        print(json.dumps(inspect(pathlib.Path(sys.argv[1]))))
    except (ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error)) from error
