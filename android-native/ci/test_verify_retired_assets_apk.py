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

    def test_retired_workspaces_are_rejected_even_with_retained_music_library(self):
        with tempfile.TemporaryDirectory() as root:
            apk = Path(root) / "app.apk"
            allowed = b"Landroidx/media3/transformer/Transformer; media3-transformer"
            for payload in [
                b"Lmy/aksara/nativeapp/feature/explore/VideoWorkspace;",
                b"Lmy/aksara/nativeapp/feature/explore/OfficeWorkspace;",
                b"Lmy/aksara/nativeapp/feature/explore/LearningWorkspace;",
                b"Lmy/aksara/nativeapp/feature/explore/WorldWorkspace;",
                b"Lmy/aksara/nativeapp/feature/chat/AksaraOpenMusic;",
                b"Lmy/aksara/nativeapp/feature/chat/AksaraStreamingCatalog;",
            ]:
                with zipfile.ZipFile(apk, "w") as out:
                    out.writestr("classes.dex", allowed)
                    out.writestr("classes2.dex", payload)
                with self.assertRaisesRegex(ValueError, "classes2.dex"):
                    inspect(apk)
            for path in ["assets/world/ne_110m_land.geojson", "assets/licenses/EXPLORE-PORTS.txt"]:
                with zipfile.ZipFile(apk, "w") as out:
                    out.writestr("classes.dex", allowed)
                    out.writestr(path, b"retired")
                with self.assertRaisesRegex(ValueError, "Retired media application"):
                    inspect(apk)
            with zipfile.ZipFile(apk, "w") as out:
                out.writestr("classes.dex", allowed)
                out.writestr("classes2.dex", b"Lcom/mochyy/mochymusic/ui/player/share/song/export/SongShareExport;")
            self.assertEqual([], inspect(apk)["retired_renderer_entries"])

    def test_host_does_not_reintroduce_retired_workspace_dependency(self):
        android = Path(__file__).resolve().parents[1]
        host = (android / "app/build.gradle.kts").read_text()
        mochy = (android / "integrations/mochy/overlay/app/build.gradle.kts").read_text()
        self.assertNotIn("media3-transformer", host)
        self.assertNotIn("libs.media3.transformer", host)
        self.assertIn("implementation(libs.media3.transformer)", mochy)
