import contextlib
import io
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))
import check_apk_credentials as check


class ApkSecretsTest(unittest.TestCase):
    def apk(self, entries):
        path = Path(self.folder.name) / "app.apk"
        with zipfile.ZipFile(path, "w") as archive:
            for name, data in entries.items():
                archive.writestr(name, data)
        return path

    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)

    def test_a_clean_apk_passes_and_names_alone_are_not_secrets(self):
        apk = self.apk({"classes.dex": b"\x00AKSARA_AUTH_SECRET gsk_short AIza -----BEGIN PRIVATE KEY-----\x00", "res/a.xml": b"ok"})
        self.assertEqual([], check.findings(apk, {}))

    def test_every_shape_is_found_in_any_entry(self):
        # Put together here, so that no credential shape stands in the repository.
        made = {"Google API key": "AI" + "za" + "x" * 35, "Groq key": "gs" + "k_" + "a" * 52, "OpenRouter key": "sk-" + "or-v1-" + "a" * 64,
                "OpenAI key": "sk-" + "proj-" + "a" * 48, "Anthropic key": "sk-" + "ant-" + "a" * 48, "GitHub token": "gh" + "p_" + "a" * 36,
                "GitHub access token": "github" + "_pat_" + "a" * 70, "AWS key": "AK" + "IA" + "A" * 16,
                "private key": "-----BEGIN " + "PRIVATE KEY-----\n" + "A" * 120}
        self.assertEqual(set(check.SHAPES), set(made))
        for name, value in made.items():
            found = check.findings(self.apk({"lib/x.so": b"\x00" + value.encode() + b"\x00"}), {})
            self.assertEqual([("lib/x.so", name)], [row[:2] for row in found])

    def test_the_value_of_a_server_variable_is_found_and_never_printed(self):
        value = "fixture value that is long enough"
        apk = self.apk({"assets/config.json": ('{"a":"' + value + '"}').encode()})
        environment = {"AKSARA_AUTH_SECRET": value, "GROQ_API_KEY": "", "PATH": value}
        self.assertEqual({"AKSARA_AUTH_SECRET"}, set(check.server_values(environment)))
        out = io.StringIO()
        with mock.patch.object(sys, "argv", ["check", str(apk)]), mock.patch.object(check, "server_values", lambda: {"AKSARA_AUTH_SECRET": value.encode()}), \
                contextlib.redirect_stdout(out), self.assertRaises(SystemExit) as stop:
            check.main()
        self.assertEqual(1, stop.exception.code)
        self.assertIn("assets/config.json", out.getvalue())
        self.assertNotIn(value, out.getvalue())


if __name__ == "__main__":
    unittest.main()
