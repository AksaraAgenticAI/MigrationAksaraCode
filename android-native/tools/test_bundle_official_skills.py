import tempfile
import unittest
from pathlib import Path

from bundle_official_skills import build_source, license_kind, declared_license_ok

MIT = """MIT License
Copyright (c) test fixture
Permission is hereby granted, free of charge, to any person obtaining a copy
The above copyright notice and this permission notice shall be included.
THE SOFTWARE IS PROVIDED AS IS.
"""

class SkillsBundleTests(unittest.TestCase):
    def test_license_is_not_assumed_from_public_visibility(self):
        self.assertEqual(license_kind(MIT), "MIT")
        self.assertIsNone(license_kind("All rights reserved"))
        self.assertIsNone(license_kind("MIT"))
        self.assertTrue(declared_license_ok("---\nlicense: MIT License\n---\n", "MIT"))
        self.assertFalse(declared_license_ok("---\nlicense: Apache-2.0\n---\n", "MIT"))

    def test_local_override_and_inert_resources(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / "source"
            target = Path(temp) / "out"
            root.mkdir()
            target.mkdir()
            (root / "LICENSE").write_text(MIT)
            (root / "THIRD_PARTY_NOTICES.md").write_text("Third-party attribution fixture")
            approved = root / "skills" / "approved"
            blocked = root / "skills" / "blocked"
            approved.mkdir(parents=True)
            blocked.mkdir(parents=True)
            (approved / "SKILL.md").write_text("---\nname: approved\nlicense: MIT\n---\nGuidance")
            (blocked / "SKILL.md").write_text("---\nname: blocked\n---\nGuidance")
            (blocked / "LICENSE").write_text("All rights reserved")
            scripts = approved / "scripts"
            scripts.mkdir()
            (scripts / "danger.sh").write_text("#!/bin/sh\nexit 99\n")
            refs = approved / "references"
            refs.mkdir()
            (refs / "notes.md").write_text("notes")
            (refs / "binary.bin").write_bytes(b"\x00\xff")
            catalog, report = [], []
            source = {"organization":"Example", "repository":"example/skills", "commit":"a"*40}
            build_source(source, root, target, catalog, report)
            self.assertEqual(len(catalog), 1)
            self.assertEqual(len(report), 2)
            item = target / "items" / catalog[0]["id"]
            self.assertTrue((item / "scripts/danger.sh").is_file())
            self.assertTrue((item / "references/notes.md").is_file())
            self.assertFalse((item / "references/binary.bin").exists())
            self.assertTrue((item / "LICENSE-0.txt").is_file())
            self.assertEqual((item / "NOTICE-0.txt").read_text(), "Third-party attribution fixture")
            self.assertEqual(report[1]["status"], "license-review-required")

if __name__ == "__main__":
    unittest.main()
