import hashlib
import json
import pathlib
import tempfile
import unittest
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from review_ubuntu_source_evidence import review


class UbuntuSourceEvidenceTest(unittest.TestCase):
    def fixture(self, root):
        notices = root / "rootfs-copyright"
        notices.mkdir()
        data = b"Format: https://www.debian.org/doc/packaging-manuals/copyright-format/1.0/\n\nFiles: *\nLicense: GPL-2+\n"
        sha = hashlib.sha256(data).hexdigest()
        path = notices / (sha + ".txt")
        path.write_bytes(data)
        group = {"source_package": "example", "source_version": "1:2.0-1ubuntu1",
                 "binaries": [{"package": "example", "architecture": "arm64", "version": "1:2.0-1ubuntu1"}],
                 "copyright_sha256": [sha]}
        (root / "ubuntu-corresponding-source-review.json").write_text(json.dumps(
            {"source_commit": "a" * 40, "source_packages": [group]}))
        return path

    def test_exact_notice_and_source_index_without_clearance(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            self.fixture(root)
            index = root / "Sources"
            index.write_text("Package: example\nVersion: 1:2.0-1ubuntu1\nDirectory: pool/main/e/example\nChecksums-Sha256:\n " +
                             "b" * 64 + " 100 example.dsc\n " + "c" * 64 + " 200 example.tar.xz\n")
            result = review(root, [index])
            self.assertEqual(result["summary"]["binary_packages"], 1)
            self.assertEqual(result["summary"]["groups_without_copyright"], 0)
            row = result["source_groups"][0]
            self.assertEqual(row["review_priority"], "COPYLEFT_SIGNAL")
            self.assertEqual(row["source_index_status"], "EXACT_ENTRY_OBSERVED")
            self.assertFalse(row["source_bytes_verified"])
            self.assertEqual(result["license_clearance"], "NOT_ASSERTED")

    def test_tampered_and_missing_notice_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            notice = self.fixture(root)
            notice.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "digest mismatch"):
                review(root)
            notice.unlink()
            with self.assertRaisesRegex(ValueError, "Missing referenced copyright"):
                review(root)

    def test_metadata_absence_is_not_clearance(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            self.fixture(root)
            result = review(root)
            self.assertEqual(result["source_groups"][0]["source_index_status"], "NOT_CHECKED")
            self.assertFalse(result["source_groups"][0]["source_bytes_verified"])
            self.assertEqual(result["license_clearance"], "NOT_ASSERTED")


if __name__ == "__main__":
    unittest.main()
