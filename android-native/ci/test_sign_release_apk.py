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
PASSWORD = "ephemeral-test-password"
SDK = Path(os.environ["ANDROID_HOME"])


def keystore(folder, name, subject="CN=Aksara Ephemeral Test"):
    path = Path(folder, name + ".p12")
    subprocess.run(["keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", path, "-alias", "test",
                    "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA", "-validity", "2",
                    "-dname", subject, "-storepass:env", "PASS"],
                   env={**os.environ, "PASS": PASSWORD}, check=True, capture_output=True)
    listing = subprocess.run(["keytool", "-list", "-v", "-keystore", path, "-storepass:env", "PASS"],
                             env={**os.environ, "PASS": PASSWORD}, check=True, capture_output=True, text=True).stdout
    return {"CORTEX_KEYSTORE_B64": base64.encodebytes(path.read_bytes()).decode(),
            "CORTEX_KEYSTORE_PASSWORD": PASSWORD, "CORTEX_KEY_PASSWORD": PASSWORD, "CORTEX_KEY_ALIAS": "test",
            "CORTEX_CERT_SHA256": re.search(r"SHA256: ([A-F0-9:]{95})", listing)[1]}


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
        cls.key = keystore(cls.folder, "release")
        cls.other = keystore(cls.folder, "other", "CN=Someone Else")
        cls.debug = keystore(cls.folder, "debug", "CN=Android Debug, O=Android, C=US")
        cls.apk = package(cls.folder, "app")

    def sign(self, key, apk=None, code=7):
        """Runs the real command. Returns its result, the output path and what it left in TMPDIR."""
        scratch = tempfile.TemporaryDirectory(dir=self.folder)
        self.addCleanup(scratch.cleanup)
        output = Path(self.folder, "signed.apk")
        output.write_bytes(b"stale")
        environment = {name: value for name, value in os.environ.items() if name not in release.SECRETS}
        result = subprocess.run([sys.executable, SCRIPT, "sign", apk or self.apk, output, "--version-code", str(code)],
                                env={**environment, **key, "TMPDIR": scratch.name}, capture_output=True, text=True)
        leftovers = [p for p in os.listdir(scratch.name) if p.startswith("aksara-release")]
        self.assertEqual(leftovers, [], "signing material must not outlive the run")
        for secret in (PASSWORD, self.key["CORTEX_KEYSTORE_B64"][:40]):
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
        release.verify_signature(output, self.key["CORTEX_CERT_SHA256"].replace(":", "").lower())
        release.verify_identity(output, 7)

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

    def test_only_the_signing_process_receives_passwords(self):
        with mock.patch.dict(os.environ, self.key):
            shown = release.run(["env"]).stdout
        self.assertNotIn("CORTEX_KEYSTORE", shown)
        self.assertNotIn(PASSWORD, shown)


if __name__ == "__main__":
    unittest.main()
