import tempfile
import unittest
import zipfile
from pathlib import Path
from verify_retired_assets_apk import inspect


class AssetGuardTest(unittest.TestCase):
    def test_inventory(self):
        with tempfile.TemporaryDirectory() as root:
            apk = Path(root) / "app.apk"
            for path in ["assets/voice-identity.txt", "assets/sara/unapproved.json",
                         "res/drawable/sara_idle.webp", "lib/x86/libfilament.so",
                         "assets/models/brunette.glb", "assets/avatar_notice.txt", "classes2.dex"]:
                with zipfile.ZipFile(apk, "w") as out:
                    out.writestr("classes.dex", b"fixture")
                    out.writestr(path, b"Lmy/aksara/engine/avatar/VoiceAvatarView;")
                if path == "assets/voice-identity.txt":
                    self.assertEqual([], inspect(apk)["retired_renderer_entries"])
                else:
                    with self.assertRaises(ValueError):
                        inspect(apk)

    def test_the_new_character_is_allowed_by_exact_name(self):
        with tempfile.TemporaryDirectory() as root:
            apk = Path(root) / "app.apk"
            for path, allowed in [("assets/sara/sara.vrm", True), ("res/drawable-nodpi-v4/sara_in_the_mist.webp", True),
                                  ("assets/sara/01_personality.json", False), ("res/drawable/sara_idle.webp", False)]:
                with zipfile.ZipFile(apk, "w") as out:
                    out.writestr("classes.dex", b"fixture")
                    out.writestr(path, b"x")
                if allowed:
                    inspect(apk)
                else:
                    with self.assertRaises(ValueError):
                        inspect(apk)

    def test_retired_media_applications(self):
        with tempfile.TemporaryDirectory() as root:
            apk = Path(root) / "app.apk"
            for payload, name in [(b"Lmy/aksara/nativeapp/feature/chat/videoeditor/VideoEditorStore;", "classes.dex"),
                                  (b"Lmy/aksara/nativeapp/feature/chat/AksaraMediaSessionService;", "classes3.dex"),
                                  (b"webp", "res/drawable-nodpi/humanistic_music_player.webp")]:
                with zipfile.ZipFile(apk, "w") as out:
                    out.writestr("classes.dex", b"fixture") if name != "classes.dex" else None
                    out.writestr(name, payload)
                with self.assertRaises(ValueError):
                    inspect(apk)
            with zipfile.ZipFile(apk, "w") as out:
                out.writestr("classes.dex", b"Lmy/aksara/nativeapp/feature/studio/VideoStudio;")
            self.assertEqual([], inspect(apk)["retired_renderer_entries"])
