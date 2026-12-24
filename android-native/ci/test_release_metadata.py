"""Describes minimal fixture APKs signed with throwaway keys. None of them is a release. Needs the Android SDK and keytool."""
import json
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import zipfile

sys.path.insert(0, str(Path(__file__).parent))
import release_metadata as metadata
import sign_release_apk as release
from test_sign_release_apk import package

COMMIT = "f" * 40


class NotesTest(unittest.TestCase):
    def test_lines_are_kept_as_written(self):
        self.assertEqual(metadata.notes("- First fixture | Second fixture\n\n* Third"), ["First fixture", "Second fixture", "Third"])

    def test_nothing_is_invented(self):
        self.assertEqual(metadata.notes(" | \n"), [])
        printed = subprocess.run([sys.executable, metadata.__file__, "notes"], env={**os.environ, "RELEASE_NOTES": ""},
                                 capture_output=True, text=True, check=True).stdout
        self.assertEqual(printed, "No release notes were provided.\n")

    def test_fixes_have_their_own_heading(self):
        self.assertEqual(metadata.page(["New", "Fixed: Idle close"]), "What's New\n\n- New\n\nFix\n\n- Idle close")
        self.assertEqual(metadata.page(["New"]), "What's New\n\n- New")

    def test_limits(self):
        for text in ("|".join(["x"] * 13), "x" * 201, "a\x07b"):
            with self.assertRaises(release.ReleaseError):
                metadata.notes(text)

    def test_title_comes_from_the_identity(self):
        printed = subprocess.run([sys.executable, metadata.__file__, "title"], capture_output=True, text=True, check=True).stdout
        self.assertEqual(printed.strip(), release.IDENTITY["product"] + " " + release.IDENTITY["releaseName"])


class DescribeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = tempfile.TemporaryDirectory()
        cls.addClassCleanup(temporary.cleanup)
        cls.folder = Path(temporary.name)
        cls.key = release.throwaway_key(cls.folder, "CN=Aksara Fixture, OU=Not for release")
        cls.identity = {**release.IDENTITY, "certificateSha256": release.certificate(cls.key)}
        plain = package(cls.folder, "fixture")
        with zipfile.ZipFile(plain, "a") as archive:
            archive.writestr("lib/arm64-v8a/libfixture.so", b"fixture")
        aligned = cls.folder / "aligned.apk"
        subprocess.run([release.tool("zipalign"), "-f", "-P", "16", "4", plain, aligned], check=True)
        cls.apk = cls.folder / release.IDENTITY["apkAsset"]
        with mock.patch.dict(os.environ, cls.key):
            release.sign(aligned, cls.apk, 7)

    def describe(self, apk=None, code=7, commit=COMMIT, identity=None):
        with mock.patch.object(metadata, "IDENTITY", identity or self.identity):
            return metadata.describe(apk or self.apk, code, commit, ["Fixture line"])

    def test_describes_the_file_itself(self):
        data = self.describe()
        self.assertEqual(data["apk"], {"asset": self.apk.name, "bytes": self.apk.stat().st_size,
                                       "sha256": hashlib.sha256(self.apk.read_bytes()).hexdigest()})
        self.assertEqual((data["schema"], data["versionCode"], data["versionName"], data["minSdk"], data["abis"]), (1, 7, "1", 31, ["arm64-v8a"]))
        self.assertEqual((data["releaseName"], data["applicationId"], data["certificateSha256"], data["notes"], data["commit"]),
                         (release.IDENTITY["releaseName"], "io.renaissance", self.identity["certificateSha256"], ["Fixture line"], COMMIT))
        json.dumps(data)

    def test_refuses_another_signer_version_commit_or_file_name(self):
        renamed = self.folder / "Other.apk"
        shutil.copyfile(self.apk, renamed)
        for arguments in ({"identity": release.IDENTITY}, {"code": 8}, {"commit": "main"}, {"apk": renamed}):
            with self.subTest(arguments), self.assertRaises(release.ReleaseError):
                self.describe(**arguments)

    def test_refuses_a_configured_certificate_that_installed_copies_do_not_trust(self):
        with mock.patch.dict(os.environ, {release.CERTIFICATE: "ab" * 32}), self.assertRaises(release.ReleaseError):
            self.describe()


if __name__ == "__main__":
    unittest.main()
