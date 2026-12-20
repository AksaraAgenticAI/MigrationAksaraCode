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
