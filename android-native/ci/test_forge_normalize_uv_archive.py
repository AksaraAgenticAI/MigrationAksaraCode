import os
from pathlib import Path
import tempfile
import unittest
from forge_normalize_uv_archive import normalize

class CacheGraphTest(unittest.TestCase):
    def fixture(self, root, bucket_id, revision, content=b"wheel bytes"):
        payload=root/"payload"
        archive=payload/"uv-cache/archive-v0"/bucket_id
        archive.mkdir(parents=True)
        site=payload/"venv/lib/site-packages"
        site.mkdir(parents=True)
        installed=site/"fixture.py"
        installed.write_bytes(content)
        (archive/"fixture.py").symlink_to(os.path.relpath(installed, archive))
        (archive/"RECORD").write_text("fixture.py,,\n")
        link=payload/"uv-cache/sdists-v10/pypi/fixture/1.0"/revision/"fixture-1.0-py3-none-any"
        link.parent.mkdir(parents=True)
        link.symlink_to(os.path.relpath(archive,link.parent))
        return payload,link

    def test_ids_and_links_stable_across_random_bucket_and_revision(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            a,al=self.fixture(root/"a","AAAAAAAAAAAAAAAA","BBBBBBBBBBBBBBBB")
            b,bl=self.fixture(root/"b","CCCCCCCCCCCCCCCC","DDDDDDDDDDDDDDDD")
            self.assertEqual(normalize(a)["renamed"],1)
            self.assertEqual(normalize(b)["renamed"],1)
            self.assertEqual(al.resolve().name,bl.resolve().name)
            self.assertEqual((al/"fixture.py").read_bytes(),b"wheel bytes")
            self.assertEqual(normalize(a)["renamed"],0)

    def test_content_identity_prevents_shared_cache_alias(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            a,al=self.fixture(root/"a","AAAAAAAAAAAAAAAA","BBBBBBBBBBBBBBBB")
            b,bl=self.fixture(root/"b","CCCCCCCCCCCCCCCC","DDDDDDDDDDDDDDDD",b"wheel BYTES")
            normalize(a);normalize(b)
            self.assertNotEqual(al.resolve().name,bl.resolve().name)

    def test_opaque_reference_fails_before_rename(self):
        with tempfile.TemporaryDirectory() as tmp:
            a,al=self.fixture(Path(tmp),"AAAAAAAAAAAAAAAA","BBBBBBBBBBBBBBBB")
            (a/"uv-cache/opaque").write_bytes(b"\x00AAAAAAAAAAAAAAAA\x01")
            with self.assertRaisesRegex(ValueError,"Opaque archive ID"):
                normalize(a)
            self.assertEqual(al.resolve().name,"AAAAAAAAAAAAAAAA")

    def test_missing_reference_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            a,al=self.fixture(Path(tmp),"AAAAAAAAAAAAAAAA","BBBBBBBBBBBBBBBB")
            al.unlink()
            with self.assertRaisesRegex(ValueError,"one-reference"):
                normalize(a)

if __name__=="__main__":
    unittest.main()
