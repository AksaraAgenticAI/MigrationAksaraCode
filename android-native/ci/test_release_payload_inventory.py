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

    def test_member_metadata_distinguishes_paths_content_and_headers(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'rootfs.tar'
            with tarfile.open(p,'w') as t:
                m=tarfile.TarInfo('file');m.size=1;m.mtime=10
                t.addfile(m,io.BytesIO(b'x'))
                m=tarfile.TarInfo('alias');m.type=tarfile.SYMTYPE;m.linkname='file';t.addfile(m)
                m=tarfile.TarInfo('dir');m.type=tarfile.DIRTYPE;t.addfile(m)
            headers={}
            rows,_,_=mod.tar_inventory(p,member_metadata=headers)
            self.assertEqual([r['path'] for r in rows],['file'])
            self.assertEqual(headers['alias']['linkname'],'file')
            self.assertEqual(headers['file']['mtime'],10)
            self.assertIn('dir',headers)
            a={'file':'x','old':'y'}
            b={'file':'z','new':'y'}
            changed=dict(headers,file=dict(headers['file'],mtime=11))
            report=mod.compare_rootfs_member_details(a,b,headers,changed)
            self.assertEqual(report['changed_content_at_same_path'],1)
            self.assertEqual(report['same_digest_removed_added_candidates'],1)
            self.assertEqual(report['changed_member_metadata_count'],1)
            self.assertEqual(report['metadata_drift_by_field'],{'mtime':1})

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

    def test_shared_copyright_and_manifest_verification(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'root.tar.gz'
            manifest=pathlib.Path(d)/'ubuntu-packages.tsv'
            manifest.write_text('sample\t1.0\tarm64\npnpm\t10\tnpm-registry\tsha512-fixture\n')
            with tarfile.open(p,'w:gz') as t:
                items={
                    'var/lib/dpkg/status':b'Package: sample\nVersion: 1.0\nArchitecture: arm64\nStatus: install ok installed\n\n',
                    'usr/share/doc/shared/copyright':b'license notice',
                }
                for n,data in items.items():
                    m=tarfile.TarInfo(n);m.size=len(data);t.addfile(m,io.BytesIO(data))
                link=tarfile.TarInfo('usr/share/doc/sample');link.type=tarfile.SYMTYPE;link.linkname='shared';t.addfile(link)
            _,packages,_=mod.tar_inventory(p)
            self.assertEqual(packages[0]['copyright_evidence']['resolved_path'],'usr/share/doc/shared/copyright')
            self.assertEqual(mod.verify_package_manifest(packages,manifest)['matched_installed_versions'],1)
            manifest.write_text('sample\t2.0\tarm64\n')
            with self.assertRaisesRegex(SystemExit,'receipt mismatch'):
                mod.verify_package_manifest(packages,manifest)

    def test_workstation_overrides_use_binary_provenance_not_dpkg_label(self):
        gh='a'*64; pnpm='b'*64; archive={'bytes':123,'sha256':'c'*64}
        manifest={'payloadBytes':123,'payloadSha256':'c'*64,
                  'ghSha256':gh,'pnpmSha256':pnpm}
        apk=[{'path':'assets/gh-linux-arm64','sha256':gh},
             {'path':'assets/pnpm-10.34.7.tgz','sha256':pnpm}]
        root=[{'path':'usr/bin/gh','sha256':gh,'dpkg_owners':['gh'],
               'copyright_evidence':[{'path':'usr/share/doc/gh/copyright'}]},
              {'path':'opt/aksara/pnpm-10.34.7.tgz','sha256':pnpm}]
        result=mod.verify_workstation_overrides(apk,root,manifest,archive)
        self.assertEqual([r['component'] for r in result],['gh','pnpm'])
        self.assertIn('safeexec',root[0]['origin'])
        self.assertIn('dpkg copyright alone is insufficient',root[0]['license_evidence'])
        self.assertEqual(result[0]['license_clearance'],'NOT_ASSERTED')
        with self.assertRaisesRegex(SystemExit,'manifest/archive mismatch'):
            mod.verify_workstation_overrides(apk,root,manifest,dict(archive,bytes=124))
        root[0]['sha256']='d'*64
        with self.assertRaisesRegex(SystemExit,'override mismatch: gh'):
            mod.verify_workstation_overrides(apk,root,manifest,archive)
        root[0]['sha256']=gh
        with self.assertRaisesRegex(SystemExit,'override mismatch: pnpm'):
            mod.verify_workstation_overrides(apk,root[:1],manifest,archive)

    def test_new_workstation_manifest_verifies_separate_payloads(self):
        gh='a'*64; pnpm='b'*64; wheel='c'*64; opencode='d'*64; overlay='e'*64
        archive={'bytes':123,'sha256':'f'*64}
        manifest={'payloadBytes':123,'payloadSha256':'f'*64,'ghSha256':gh,'pnpmSha256':pnpm,
                  'aptSnapshot':'20261207T000000Z','aptIndexReceiptSha256':'1'*64,
                  'cortexBaseSha256':'2'*64,'cortexUpstreamApkSha256':'3'*64,
                  'cortexOverlaySha256':overlay,'opencodeBinarySha256':opencode,
                  'pythonPptxSha256':wheel}
        apk=[{'path':'assets/gh-linux-arm64','sha256':gh},
             {'path':'assets/pnpm-10.34.7.tgz','sha256':pnpm},
             {'path':'assets/python_pptx-1.0.2-py3-none-any.whl','sha256':wheel},
             {'path':'assets/devpkgs-arm64.tar','sha256':overlay}]
        root=[{'path':'usr/bin/gh','sha256':gh},
              {'path':'opt/aksara/pnpm-10.34.7.tgz','sha256':pnpm},
              {'path':'opt/aksara/python_pptx-1.0.2-py3-none-any.whl','sha256':wheel},
              {'path':'usr/local/bin/opencode','sha256':opencode}]
        result=mod.verify_workstation_overrides(apk,root,manifest,archive)
        self.assertEqual(len(result),5)
        root[-1]['sha256']='0'*64
        with self.assertRaisesRegex(SystemExit,'provenance mismatch: opencode'):
            mod.verify_workstation_overrides(apk,root,manifest,archive)
        with self.assertRaisesRegex(SystemExit,'Missing workstation provenance: cortexBaseSha256'):
            mod.verify_workstation_overrides(apk,root,dict(manifest,cortexBaseSha256=''),archive)

    def test_reproducibility_distinguishes_bytes_and_package_versions(self):
        def report(digest,version,commit='a'*40):
            return {'source_commit':commit,
                    'inputs':[{'kind':'rootfs_archive','bytes':100,'sha256':digest}],
                    'rootfs_packages':[{'Package':'bash','Architecture':'arm64',
                      'Version':version,'Status':'install ok installed'}]}
        old=report('b'*64,'1')
        exact=mod.compare_workstation_inventories(old,report('b'*64,'1'))
        self.assertTrue(exact['rootfs_bytes_match'])
        self.assertFalse(exact['independent_cold_builds_verified'])
        drift=mod.compare_workstation_inventories(old,report('c'*64,'1'))
        self.assertFalse(drift['rootfs_bytes_match'])
        self.assertTrue(drift['installed_package_versions_match'])
        changed=mod.compare_workstation_inventories(old,report('c'*64,'2'))
        self.assertFalse(changed['installed_package_versions_match'])
        self.assertEqual(changed['package_differences'][0]['candidate'],'2')
        with self.assertRaisesRegex(SystemExit,'same source commit'):
            mod.compare_workstation_inventories(old,report('c'*64,'2','d'*40))
        with self.assertRaisesRegex(SystemExit,'one valid rootfs'):
            mod.compare_workstation_inventories(old,dict(old,inputs=[]))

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


    def test_corresponding_source_and_exact_copyright_evidence(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d); p=root/'root.tar.gz'; out=root/'copyright'
            notice=b'License: LGPL-2.1+\n'
            status=(b'Package: libc6\nVersion: 2.43-1\nArchitecture: arm64\nSource: glibc (2.43-1)\nStatus: hold ok installed\n\n'
                    b'Package: libc-bin\nVersion: 2.43-1\nArchitecture: arm64\nSource: glibc\nStatus: install ok installed\n\n'
                    b'Package: obsolete\nVersion: 1\nArchitecture: arm64\nStatus: deinstall ok config-files\n\n')
            with tarfile.open(p,'w:gz') as t:
                for name,data in {'var/lib/dpkg/status':status,'usr/share/doc/libc6/copyright':notice}.items():
                    info=tarfile.TarInfo(name); info.size=len(data); t.addfile(info,io.BytesIO(data))
            _,packages,_=mod.tar_inventory(p,out)
            groups=mod.corresponding_source_inventory(packages)
            self.assertEqual(len(groups),1)
            self.assertEqual(groups[0]['source_package'],'glibc')
            self.assertEqual(groups[0]['source_version'],'2.43-1')
            self.assertEqual(len(groups[0]['binaries']),2)
            self.assertTrue(groups[0]['requires_separate_modified_binary_review'])
            self.assertEqual(groups[0]['source_availability'],'NOT_VERIFIED')
            self.assertEqual((out/(mod.sha(notice)+'.txt')).read_bytes(),notice)

    def test_full_inventory_rejects_missing_manifest_or_mismatched_embedded_archive(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d); archive=root/'root.tar'; apk=root/'app.apk'
            with tarfile.open(archive,'w') as t:
                data=b'x'; info=tarfile.TarInfo('sample'); info.size=1; t.addfile(info,io.BytesIO(data))
            args=['inventory_release_payload.py','--apk',str(apk),'--archive',str(archive),
                  '--require-workstation-manifest','--source-commit','a'*40,'--output',str(root/'out')]
            with zipfile.ZipFile(apk,'w') as z:
                z.writestr('assets/bootstrap-arm64.tar.zst',b'wrong')
            with patch.object(sys,'argv',args), self.assertRaisesRegex(SystemExit,'manifest missing'):
                mod.main()
            with zipfile.ZipFile(apk,'a') as z:
                z.writestr('assets/workstation-manifest.json','{}')
            with patch.object(sys,'argv',args), self.assertRaisesRegex(SystemExit,'Embedded APK rootfs differs'):
                mod.main()

    def test_external_workstation_requires_correct_descriptor_and_manifest(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d); archive=root/'root.tar'; apk=root/'app.apk'
            with tarfile.open(archive,'w') as tar:
                data=b'x'; info=tarfile.TarInfo('sample'); info.size=1; tar.addfile(info,io.BytesIO(data))
            manifest={'payloadBytes':archive.stat().st_size,'payloadSha256':mod.file_hash(archive)}
            args=['inventory_release_payload.py','--apk',str(apk),'--archive',str(archive),
                  '--require-workstation-manifest','--allow-external-workstation',
                  '--source-commit','a'*40,'--output',str(root/'out')]
            with zipfile.ZipFile(apk,'w') as z:
                z.writestr('assets/workstation-manifest.json',json.dumps(manifest))
                z.writestr('assets/workstation-download.json',json.dumps({'url':'https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/cortex-qa-'+'b'*40+'-1-1/bootstrap-arm64.tar.zst'}))
            with patch.object(sys,'argv',args), self.assertRaisesRegex(SystemExit,'descriptor source mismatch'):
                mod.main()
            with zipfile.ZipFile(apk,'w') as z:
                z.writestr('assets/workstation-manifest.json',json.dumps(manifest))
                z.writestr('assets/workstation-download.json',json.dumps({'url':'https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/download/cortex-qa-'+'a'*40+'-1-1/bootstrap-arm64.tar.zst'}))
            # Correct descriptor must proceed to the full archive/override provenance check.
            with patch.object(sys,'argv',args), patch.object(mod,'verify_workstation_overrides',side_effect=SystemExit('provenance reached')) as verify, self.assertRaisesRegex(SystemExit,'provenance reached'):
                mod.main()
            verify.assert_called_once()

    def test_duplicate_rootfs_entries_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'root.tar'
            with tarfile.open(p,'w') as t:
                for _ in range(2):
                    info=tarfile.TarInfo('same'); info.size=1; t.addfile(info,io.BytesIO(b'x'))
            with self.assertRaisesRegex(SystemExit,'Duplicate rootfs entry'):
                mod.tar_inventory(p)

if __name__=='__main__': unittest.main()
