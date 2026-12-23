#!/usr/bin/env python3
import copy
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

from repair_sbom_license_metadata import HERE, REVIEWED, repair


class LicenseRepairTests(unittest.TestCase):
    def component(self, coordinate):
        group, name, version = coordinate
        return {"group": group, "name": name, "version": version,
                "purl": f"pkg:maven/{group}/{name}@{version}"}

    def render(self, root, script, bom, name):
        source = root / "bom.json"
        target = root / name
        source.write_text(json.dumps(bom), encoding="utf-8")
        result = subprocess.run([sys.executable, str(HERE / script), str(source), str(target)],
                                text=True, capture_output=True)
        return result, target

    def test_reviewed_components_render_with_full_text_and_attribution(self):
        bom = {"components": [self.component(key) for key in REVIEWED]}
        self.assertEqual(repair(bom), 3)
        self.assertEqual(repair(bom), 0)
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            result, target = self.render(root, "render_sbom_license_texts.py", bom, "licenses.txt")
            self.assertEqual(result.returncode, 0, result.stderr)
            text = target.read_text()
            result, target = self.render(root, "render_sbom_license_index.py", bom, "index.md")
            self.assertEqual(result.returncode, 0, result.stderr)
            index = target.read_text()
            for group, name, version in REVIEWED:
                identifier, file, url, notice = REVIEWED[group, name, version]
                self.assertIn(f"{name} {version}", text)
                self.assertIn(file.read_text().rstrip(), text)
                self.assertIn(url, text)
                self.assertIn(url, index)
                self.assertIn(identifier, index)
                if notice:
                    self.assertIn(notice, text)
            self.assertIn("0 missing license metadata", result.stdout)

    def test_wrong_group_version_and_existing_metadata_are_untouched(self):
        key = next(iter(REVIEWED))
        wrong_group = self.component(("unreviewed", key[1], key[2]))
        wrong_version = self.component((key[0], key[1], "future-version"))
        declared = self.component(key)
        declared["licenses"] = [{"license": {"id": "BSD-3-Clause"}}]
        bom = {"components": [wrong_group, wrong_version, declared]}
        before = copy.deepcopy(bom)
        self.assertEqual(repair(bom), 0)
        self.assertEqual(bom, before)
        with tempfile.TemporaryDirectory() as d:
            result, _ = self.render(pathlib.Path(d), "render_sbom_license_texts.py", bom, "licenses.txt")
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("no-license-metadata", result.stderr)


if __name__ == "__main__":
    unittest.main()
