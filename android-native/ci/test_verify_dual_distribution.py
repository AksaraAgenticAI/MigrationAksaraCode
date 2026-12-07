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
    def make(self, directory, change=False, corrupt=False):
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
                    z.writestr(dual.DOWNLOAD,json.dumps({"url":"https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/test/bootstrap-arm64.tar.zst"}))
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
    def test_corrupt_payload(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(AssertionError):
                dual.verify(*self.make(directory,corrupt=True),"test")

if __name__ == "__main__":
    unittest.main()
