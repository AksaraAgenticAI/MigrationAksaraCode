"""Exercise the real APK notice and E5 asset validation on small ZIP fixtures."""
import hashlib
import importlib.util
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location(
    "check_e5_apk_assets", Path(__file__).with_name("check_e5_apk_assets.py")
)
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)

# Independent release contract; do not build fixtures from checker.NOTICES.
CURRENT_NOTICES = (
    "assets/THIRD_PARTY_NOTICES.md",
    "assets/licenses/MIT.txt",
    "assets/licenses/ONNX-Runtime-MIT.txt",
    "assets/licenses/jni-MIT.txt",
    "assets/licenses/AGPL-3.0.txt",
    "assets/licenses/GPL-3.0.txt",
    "assets/licenses/MPL-2.0.txt",
    "assets/licenses/TERMUX-TERMINAL-LIBRARIES-SOURCE.md",
    "assets/licenses/THIRD-PARTY-LICENSES.txt",
    "assets/licenses/THIRD-PARTY-RUST-LICENSES.html",
    "assets/licenses/AKSARA-MIT.txt",
    "assets/licenses/Apache-2.0.txt",
)
FIXTURE_ASSETS = {
    "assets/e5-small/model_O4.onnx": b"fixture model",
    "assets/e5-small/tokenizer.json": b'{"fixture": true}',
}
FIXTURE_HASHES = {
    name: hashlib.sha256(data).hexdigest()
    for name, data in FIXTURE_ASSETS.items()
}


class ApkAssetTests(unittest.TestCase):
    def check_apk(self, missing=None, corrupt=None, duplicate=None):
        with tempfile.TemporaryDirectory() as temp:
            apk = Path(temp) / "fixture.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                for name in CURRENT_NOTICES:
                    if name != missing:
                        archive.writestr(name, b"notice fixture")
                for name, data in FIXTURE_ASSETS.items():
                    archive.writestr(name, b"corrupt" if name == corrupt else data)
                    if name == duplicate:
                        with warnings.catch_warnings():
                            warnings.simplefilter("ignore", UserWarning)
                            archive.writestr(name, data)
            with patch.object(checker, "APK", apk), patch.object(
                checker, "EXPECTED", FIXTURE_HASHES
            ):
                return checker.main()

    def test_combined_apk_passes_without_retired_google_notices(self):
        self.assertEqual(self.check_apk(), 0)

    def test_every_current_notice_is_mandatory(self):
        for notice in CURRENT_NOTICES:
            with self.subTest(notice=notice):
                with self.assertRaisesRegex(SystemExit, "Required third-party notice missing"):
                    self.check_apk(missing=notice)

    def test_asset_digest_remains_mandatory(self):
        for name in FIXTURE_ASSETS:
            with self.subTest(asset=name):
                with self.assertRaisesRegex(SystemExit, "APK asset checksum mismatch"):
                    self.check_apk(corrupt=name)

    def test_duplicate_asset_is_rejected(self):
        for name in FIXTURE_ASSETS:
            with self.subTest(asset=name):
                with self.assertRaisesRegex(SystemExit, "Expected exactly one APK entry"):
                    self.check_apk(duplicate=name)


if __name__ == "__main__":
    unittest.main()
