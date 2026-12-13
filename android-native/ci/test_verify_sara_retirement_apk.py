"""Exercise the actual APK guard with controlled ZIP fixtures (not real Android builds)."""
import pathlib
import tempfile
import unittest
import zipfile
from verify_sara_retirement_apk import blob_id, inspect, EXPECTED_CATALOGUE


class SaraRetirementGuardTest(unittest.TestCase):
    def test_frozen_inventory(self):
        self.assertEqual(11, len(EXPECTED_CATALOGUE))

    def test_inventory_integrity_and_retired_renderer(self):
        data = b'{"fixture": true}'
        name = "assets/sara/fixture.json"
        expected = {name: blob_id(data)}
        with tempfile.TemporaryDirectory() as directory:
            apk = pathlib.Path(directory) / "fixture.apk"

            def write(entries):
                with zipfile.ZipFile(apk, "w") as archive:
                    for path, content in entries:
                        archive.writestr(path, content)

            valid = [("classes.dex", b"fixture"), (name, data)]
            write(valid)
            self.assertEqual(1, inspect(apk, expected)["verified_sara_catalogue_entries"])
            for entries in [
                valid[:1],
                [valid[0], (name, b"changed")],
                valid + [("assets/sara/unapproved.json", b"{}")],
                valid + [("assets/models/brunette.glb", b"legacy")],
                valid + [("lib/arm64-v8a/libfilament-jni.so", b"legacy")],
                [(name, data)],
                [("classes.dex", b"Lmy/aksara/engine/avatar/VoiceAvatarView;"), (name, data)],
            ]:
                with self.subTest(entries=entries):
                    write(entries)
                    with self.assertRaises(ValueError):
                        inspect(apk, expected)


if __name__ == "__main__":
    unittest.main()
