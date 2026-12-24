import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("render_sbom_license_texts.py")


class LicenseTexts(unittest.TestCase):
    def render(self, components):
        with tempfile.TemporaryDirectory() as folder:
            bom, out = pathlib.Path(folder, "bom.json"), pathlib.Path(folder, "out.txt")
            bom.write_text(json.dumps({"components": components}))
            run = subprocess.run([sys.executable, SCRIPT, bom, out], capture_output=True, text=True)
            return run, out.read_text() if out.exists() else ""

    def section(self, text, user):
        return next(part for part in text.split("=" * 78) if f"- {user} " in part).strip().splitlines()[0]

    def test_integrated_applications_keep_their_own_licence(self):
        parts = [("AksaraNative.warden", "core-engine"), ("AksaraNative", "newpipe"), ("AksaraNative.engine", "voice")]
        run, text = self.render([{"group": g, "name": n, "version": "1", "purl": f"pkg:maven/{g}/{n}@1"} for g, n in parts])
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertEqual(self.section(text, "core-engine"), "LICENSE: GPL-3.0")
        self.assertEqual(self.section(text, "newpipe"), "LICENSE: GPL-3.0-or-later")
        self.assertEqual(self.section(text, "voice"), "LICENSE: MIT (Aksara-owned)")


if __name__ == "__main__":
    unittest.main()
