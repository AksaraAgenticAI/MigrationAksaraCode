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
        parts = [("AksaraNative.warden", "core-engine"), ("AksaraNative", "episteme"), ("AksaraNative.engine", "voice")]
        run, text = self.render([{"group": g, "name": n, "version": "1", "purl": f"pkg:maven/{g}/{n}@1"} for g, n in parts])
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertEqual(self.section(text, "core-engine"), "LICENSE: GPL-3.0")
        self.assertEqual(self.section(text, "episteme"), "LICENSE: AGPL-3.0-only")
        self.assertEqual(self.section(text, "voice"), "LICENSE: MIT (Aksara-owned)")

    def test_a_reviewed_licence_covers_only_the_reviewed_version(self):
        def nanojson(version):
            return [{"group": "com.github.TeamNewPipe", "name": "nanojson", "version": version, "purl": f"pkg:maven/x/nanojson@{version}"}]
        run, text = self.render(nanojson("e9d656ddb49a412a5a0a5d5ef20ca7ef09549996"))
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertEqual(self.section(text, "nanojson"), "LICENSE: Apache-2.0")
        self.assertNotEqual(self.render(nanojson("other"))[0].returncode, 0)


if __name__ == "__main__":
    unittest.main()
