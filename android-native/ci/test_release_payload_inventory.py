import importlib.util, io, json, pathlib, shutil, subprocess, sys, tempfile, tarfile, unittest, zipfile
from unittest.mock import patch
SCRIPT = pathlib.Path(__file__).with_name('inventory_release_payload.py')
spec = importlib.util.spec_from_file_location('inventory_release_payload', SCRIPT)
mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)

class InventoryTests(unittest.TestCase):
    def test_apk_hashes_and_categories(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'app.apk'
            with zipfile.ZipFile(p,'w') as z:
                z.writestr('lib/arm64-v8a/libsample.so',b'native')
                z.writestr('assets/fonts/sample.ttf',b'font')
            rows=mod.apk_inventory(p)
            self.assertEqual({r['category'] for r in rows},{'native_library_or_executable','font'})
            self.assertTrue(all(len(r['sha256'])==64 for r in rows))

    def test_apk_only_writes_inventory_without_rootfs_archive(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d); apk=root/'app.apk'; output=root/'inventory'
            with zipfile.ZipFile(apk,'w') as z:
                z.writestr('assets/THIRD_PARTY_NOTICES.md',b'notices')
            with patch.object(sys,'argv',['inventory_release_payload.py','--apk',str(apk),
                '--source-commit','309b9a9f3bdf739fb2d806a0ee785f08516acce8','--output',str(output)]):
                mod.main()
            result=json.loads((output/'release-payload-inventory.json').read_text())
            self.assertEqual(result['rootfs_packages'],[])
            self.assertEqual(result['rootfs_copyright_documents'],[])
            self.assertEqual(result['summary']['files'],1)

    def test_rootfs_package_and_copyright_link(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'rootfs.tar.gz'
            items={
              'var/lib/dpkg/status':b'Package: bash\nVersion: 5.2\nArchitecture: arm64\nSource: bash (5.2)\nStatus: install ok installed\n\n',
              'var/lib/dpkg/info/bash.list':b'/usr/bin/bash\n/usr/share/doc/bash/copyright\n',
              'usr/bin/bash':b'binary',
              'usr/share/doc/bash/copyright':b'Format: https://www.debian.org/doc/packaging-manuals/copyright-format/1.0/\nLicense: GPL-3+\n'}
            with tarfile.open(p,'w:gz') as t:
                for n,data in items.items():
                    info=tarfile.TarInfo(n); info.size=len(data); t.addfile(info,io.BytesIO(data))
            rows,packages,docs=mod.tar_inventory(p)
            binary=next(x for x in rows if x['path']=='usr/bin/bash')
            self.assertEqual(binary['dpkg_owners'],['bash'])
            self.assertEqual(binary['package_sources'][0]['Version'],'5.2')
            self.assertEqual(binary['copyright_evidence'][0]['path'],'usr/share/doc/bash/copyright')
            self.assertEqual(len(docs),1)

    def test_streaming_apk_does_not_use_read_all(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'app.apk'
            with zipfile.ZipFile(p,'w') as z:
                z.writestr('assets/large.bin',b'x'*(3*1024*1024))
            with patch.object(zipfile.ZipFile,'read',side_effect=AssertionError('must stream')):
                rows=mod.apk_inventory(p)
            self.assertEqual(rows[0]['bytes'],3*1024*1024)

    @unittest.skipUnless(shutil.which('zstd'),'zstd decoder unavailable')
    def test_zstd_rootfs_is_streamed(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'root.tar'
            archive=p.with_suffix('.tar.zst')
            with tarfile.open(p,'w') as t:
                data=b'Package: bash\nVersion: 5\nArchitecture: arm64\n\n'
                info=tarfile.TarInfo('var/lib/dpkg/status');info.size=len(data);t.addfile(info,io.BytesIO(data))
            subprocess.run(['zstd','-q',str(p),'-o',str(archive)],check=True)
            rows,packages,docs=mod.tar_inventory(archive)
            self.assertEqual(packages[0]['Package'],'bash')
            self.assertEqual(rows[0]['bytes'],len(data))

    def test_rejects_path_traversal(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'bad.tar.gz'
            with tarfile.open(p,'w:gz') as t:
                data=b'x'; info=tarfile.TarInfo('../escape'); info.size=1; t.addfile(info,io.BytesIO(data))
            with self.assertRaises(SystemExit): mod.tar_inventory(p)

if __name__=='__main__': unittest.main()
