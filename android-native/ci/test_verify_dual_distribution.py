import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path
import importlib.util
spec = importlib.util.spec_from_file_location('dual', Path(__file__).with_name('verify_dual_distribution.py'))
dual = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dual)

class DistributionTest(unittest.TestCase):
    def make(self, directory, change=False, corrupt=False, tag="test"):
        full, basic = Path(directory)/"full.apk", Path(directory)/"basic.apk"
        payload = b"x" * 8192
        manifest = json.dumps({"payloadBytes":len(payload),"payloadSha256":hashlib.sha256(payload).hexdigest()})
        for path, bundled in [(full,True),(basic,False)]:
            with zipfile.ZipFile(path,"w") as z:
                z.writestr(dual.MANIFEST,manifest)
                z.writestr("classes.dex", b"wrong" if change and not bundled else b"same")
                if bundled:
                    z.writestr(dual.PAYLOAD, b"z"*len(payload) if corrupt else payload)
                else:
                    z.writestr(dual.DOWNLOAD,json.dumps({"url":"https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/"+tag+"/bootstrap-arm64.tar.zst"}))
        return full,basic
    def test_parity(self):
        with tempfile.TemporaryDirectory() as directory:
            dual.verify(*self.make(directory),"test")
    def test_code_mismatch(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(AssertionError):
                dual.verify(*self.make(directory,change=True),"test")
    def test_removed_payload_must_reduce_physical_apk_size(self):
        with tempfile.TemporaryDirectory() as directory:
            full, basic = self.make(directory)
            # ZIP can carry arbitrary bytes before the local entries; the archive
            # still reads correctly despite retaining unwanted payload-sized space.
            basic.write_bytes(b"x" * full.stat().st_size + basic.read_bytes())
            with self.assertRaisesRegex(AssertionError, "not compact"):
                dual.verify(full,basic,"test")
    def test_release_retry_uses_embedded_build_attempt_and_exact_payload(self):
        with tempfile.TemporaryDirectory() as directory:
            sha="a"*40
            tag="cortex-qa-"+sha+"-123-1"
            full,basic=self.make(directory,tag=tag)
            archive=Path(directory)/"bootstrap-arm64.tar.zst"
            manifest=Path(directory)/"workstation-manifest.json"
            with zipfile.ZipFile(full) as z:
                archive.write_bytes(z.read(dual.PAYLOAD))
                manifest.write_bytes(z.read(dual.MANIFEST))
            self.assertEqual(dual.release_tag(basic,archive,manifest,sha,"123"),tag)
            with self.assertRaisesRegex(AssertionError,"source and run"):
                dual.release_tag(basic,archive,manifest,sha,"124")
            archive.write_bytes(b"z"*8192)
            with self.assertRaisesRegex(AssertionError,"hash mismatch"):
                dual.release_tag(basic,archive,manifest,sha,"123")
    def test_publication_mode_keeps_oversized_full_in_verified_ci_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            basic,full,payload=[Path(directory)/name for name in ("basic.apk","full.apk","bootstrap.tar.zst")]
            basic.write_bytes(b"a"*10)
            full.write_bytes(b"b"*99)
            payload.write_bytes(b"p"*80)
            self.assertEqual(dual.publication_mode(basic,full,payload,limit=100),"dual")
            full.write_bytes(b"b"*100)
            self.assertEqual(dual.publication_mode(basic,full,payload,limit=100),"basic-with-workstation")
            full.write_bytes(b"b"*101)
            self.assertEqual(dual.publication_mode(basic,full,payload,limit=100),"basic-with-workstation")
            payload.write_bytes(b"p"*100)
            with self.assertRaisesRegex(AssertionError,"Required GitHub release asset"):
                dual.publication_mode(basic,full,payload,limit=100)
            payload.write_bytes(b"p"*80)
            basic.write_bytes(b"a"*100)
            with self.assertRaisesRegex(AssertionError,"Required GitHub release asset"):
                dual.publication_mode(basic,full,payload,limit=100)
            basic.write_bytes(b"a"*10)
            full.unlink()
            with self.assertRaisesRegex(AssertionError,"Missing or empty asset"):
                dual.publication_mode(basic,full,payload,limit=100)

    def test_basic_only_mode_does_not_require_full(self):
        with tempfile.TemporaryDirectory() as directory:
            basic,full,payload=[Path(directory)/name for name in ("basic.apk","full.apk","bootstrap.tar.zst")]
            basic.write_bytes(b"a"*10)
            payload.write_bytes(b"p"*80)
            self.assertEqual(dual.publication_mode(basic,full,payload,"false",limit=100),"basic-only")
            full.write_bytes(b"unexpected")
            with self.assertRaisesRegex(AssertionError,"Unexpected Full"):
                dual.publication_mode(basic,full,payload,"false",limit=100)

    def test_corrupt_payload(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(AssertionError):
                dual.verify(*self.make(directory,corrupt=True),"test")

if __name__ == "__main__":
    unittest.main()
