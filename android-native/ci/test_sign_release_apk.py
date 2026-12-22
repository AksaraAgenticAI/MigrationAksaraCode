"""Signs a minimal APK with throwaway PKCS12 keys. Needs the Android SDK and keytool."""
import base64
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))
import sign_release_apk as release

SCRIPT = Path(__file__).with_name("sign_release_apk.py")
SDK = Path(os.environ["ANDROID_HOME"])


def package(folder, name, application_id="io.renaissance", code=7, attributes=""):
    manifest = Path(folder, name + ".xml")
    manifest.write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{application_id}" '
                        f'android:versionCode="{code}" android:versionName="1"><uses-sdk android:minSdkVersion="31" '
                        f'android:targetSdkVersion="35"/><application android:label="Aksara" {attributes}/></manifest>')
    # Badging reports a label only for an APK that has a resource table.
    strings, compiled = Path(folder, "res/values/strings.xml"), Path(folder, "res.zip")
    strings.parent.mkdir(parents=True, exist_ok=True)
    strings.write_text('<resources><string name="test">test</string></resources>')
    subprocess.run([release.tool("aapt2"), "compile", "--dir", Path(folder, "res"), "-o", compiled], check=True)
    raw, apk = Path(folder, name + "-raw.apk"), Path(folder, name + ".apk")
    subprocess.run([release.tool("aapt2"), "link", "--manifest", manifest, "-I",
                    SDK / "platforms/android-35/android.jar", "-o", raw, compiled], check=True, capture_output=True)
    subprocess.run([release.tool("zipalign"), "-f", "-P", "16", "4", raw, apk], check=True, capture_output=True)
    return apk


class SigningTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = tempfile.TemporaryDirectory()
        cls.addClassCleanup(temporary.cleanup)
        cls.folder = temporary.name
        cls.key = release.throwaway_key(cls.folder, "CN=Aksara Ephemeral Test")
        cls.other = release.throwaway_key(cls.folder, "CN=Someone Else")
        cls.debug = release.throwaway_key(cls.folder, "CN=Android Debug, O=Android, C=US")
        cls.apk = package(cls.folder, "app")

    def sign(self, key, apk=None, code=7, mode="sign"):
        """Runs the real command. Returns its result, the output path and what it left in TMPDIR."""
        scratch = tempfile.TemporaryDirectory(dir=self.folder)
        self.addCleanup(scratch.cleanup)
        output = Path(self.folder, "signed.apk")
        output.write_bytes(b"stale")
        environment = {name: value for name, value in os.environ.items() if name not in release.SECRETS}
        result = subprocess.run([sys.executable, SCRIPT, mode, apk or self.apk, output, "--version-code", str(code)],
                                env={**environment, **key, "TMPDIR": scratch.name}, capture_output=True, text=True)
        leftovers = [p for p in os.listdir(scratch.name) if p.startswith("aksara-release")]
        self.assertEqual(leftovers, [], "signing material must not outlive the run")
        for secret in (self.key["CORTEX_KEYSTORE_PASSWORD"], self.key["CORTEX_KEYSTORE_B64"][:40]):
            self.assertNotIn(secret, result.stdout + result.stderr)
        return result, output

    def assertRefused(self, key, message, **kwargs):
        result, output = self.sign(key, **kwargs)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(message, result.stderr)
        self.assertFalse(output.exists() and output.read_bytes() != b"stale", "a refused release must leave no APK")

    def test_owner_pkcs12_key_signs_and_the_final_file_verifies(self):
        result, output = self.sign(self.key)
        self.assertEqual(result.returncode, 0, result.stderr)
        # Publication checks the finished file again, knowing only the public fingerprint.
        for fingerprint, accepted in ((self.key["CORTEX_CERT_SHA256"], True), (self.other["CORTEX_CERT_SHA256"], False), ("", False)):
            verified = subprocess.run([sys.executable, SCRIPT, "verify", output, "--version-code", "7"],
                                      env={**os.environ, "CORTEX_CERT_SHA256": fingerprint}, capture_output=True, text=True)
            self.assertEqual(verified.returncode == 0, accepted, verified.stderr)

    def test_absent_partial_and_malformed_configuration_is_refused(self):
        self.assertRefused({}, "CORTEX_KEYSTORE_B64, CORTEX_KEYSTORE_PASSWORD")
        for name in (*release.SECRETS, release.CERTIFICATE):
            self.assertRefused({**self.key, name: ""}, "Missing: " + name)
        self.assertRefused({**self.key, "CORTEX_KEYSTORE_B64": "not base64!"}, "not valid Base64")
        self.assertRefused({**self.key, "CORTEX_CERT_SHA256": "abcd"}, "not a SHA-256")

    def test_wrong_key_material_is_refused(self):
        for name in ("CORTEX_KEYSTORE_PASSWORD", "CORTEX_KEY_ALIAS"):
            self.assertRefused({**self.key, name: "wrong"}, "apksigner rejected")
        self.assertRefused({**self.key, "CORTEX_KEYSTORE_B64": base64.b64encode(b"jks").decode()}, "apksigner rejected")
        self.assertRefused({**self.other, "CORTEX_CERT_SHA256": self.key["CORTEX_CERT_SHA256"]}, "does not match")
        self.assertRefused(self.debug, "debug certificate")

    def test_only_the_production_identity_can_be_signed(self):
        self.assertRefused(self.key, "versionCode is 7", code=8)
        self.assertRefused(self.key, "Application ID", apk=package(self.folder, "dev", "io.renaissance.dev"))
        self.assertRefused(self.key, "debuggable", apk=package(self.folder, "dbg", attributes='android:debuggable="true"'))

    def test_private_build_is_signed_by_a_new_key_every_time_and_never_the_release_key(self):
        certificates = set()
        for _ in range(2):
            result, output = self.sign({}, mode="qa")
            self.assertEqual(result.returncode, 0, result.stderr)
            shown = release.run([release.tool("apksigner"), "verify", "--print-certs", str(output)]).stdout
            self.assertIn("OU=Not for release", shown)
            certificates.add(re.search(r"SHA-256 digest: ([a-f0-9]{64})", shown)[1])
        self.assertEqual(len(certificates), 2)
        self.assertRefused(self.key, "must not be given the release key", mode="qa")
        self.assertRefused({}, "Application ID", mode="qa", apk=package(self.folder, "dev", "io.renaissance.dev"))

    def test_only_the_signing_process_receives_passwords(self):
        with mock.patch.dict(os.environ, self.key):
            shown = release.run(["env"]).stdout
        self.assertNotIn("CORTEX_KEYSTORE", shown)
        self.assertNotIn(self.key["CORTEX_KEYSTORE_PASSWORD"], shown)


if __name__ == "__main__":
    unittest.main()
