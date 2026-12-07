#!/usr/bin/env python3
"""Streaming hash inventory for the exact APK and optional Linux rootfs archive.

Evidence collection only. Unknown source/license mappings remain explicit.
"""
from __future__ import annotations
import argparse, csv, hashlib, json, pathlib, posixpath, re, subprocess, tarfile, zipfile
from contextlib import contextmanager
from datetime import datetime, timezone

IMAGE={'.png','.jpg','.jpeg','.webp','.gif','.svg','.avif','.heic'}
FONT={'.ttf','.otf','.woff','.woff2'}
ARCHIVE={'.zip','.gz','.tgz','.tar','.xz','.zst','.7z','.whl'}
MODEL={'.gguf','.onnx','.tflite','.task','.safetensors','.bin','.pt','.pth'}
NATIVE={'.so','.dll','.dylib','.a'}

def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def stream_hash(source):
    digest=hashlib.sha256()
    count=0
    while chunk:=source.read(1024*1024):
        digest.update(chunk)
        count+=len(chunk)
    return count,digest.hexdigest()

def file_hash(path):
    with path.open('rb') as f:
        return stream_hash(f)[1]

@contextmanager
def open_tar(path):
    if path.suffix.lower()!='.zst':
        with tarfile.open(path,'r|*') as t:
            yield t
        return
    # Python 3.12 tarfile does not support zstd. Stream via the installed
    # decoder, never expand the rootfs into the runner filesystem.
    with subprocess.Popen(['zstd','-q','-d','-c','--',str(path)],stdout=subprocess.PIPE) as p:
        try:
            with tarfile.open(fileobj=p.stdout,mode='r|') as t:
                yield t
            while p.stdout.read(1024*1024):
                pass
            if p.wait()!=0: raise SystemExit('Rootfs zstd decompression failed')
        finally:
            if p.poll() is None:
                p.kill()
                p.wait()

def classify(name: str) -> str:
    p=pathlib.PurePosixPath(name); low=name.lower(); ext=p.suffix.lower()
    if name.startswith('lib/') or ext in NATIVE: return 'native_library_or_executable'
    if ext in FONT: return 'font'
    if ext in IMAGE: return 'image_or_icon'
    if ext in MODEL or any(x in low for x in ('model','tokenizer','vocab')): return 'model_or_tokenizer'
    if ext in ARCHIVE: return 'archive_or_package'
    if '/licenses/' in low or 'license' in p.name.lower() or 'notice' in p.name.lower() or p.name.lower()=='copyright': return 'license_or_notice'
    if low.startswith('assets/') and ext in {'.sh','.py','.js','.mjs','.cjs'}: return 'bundled_tool_or_script'
    return 'application_resource_or_other'

def record(name, size, digest, origin):
    return {'path':name,'category':classify(name),'bytes':size,'sha256':digest,
            'origin':origin,'license_evidence':'not mapped automatically; manual review required'}

def apk_inventory(path):
    rows=[]
    with zipfile.ZipFile(path) as z:
        seen=set()
        for info in sorted(z.infolist(),key=lambda x:x.filename):
            if info.filename in seen: raise SystemExit(f'Duplicate APK entry: {info.filename}')
            seen.add(info.filename)
            if not info.is_dir():
                # Reading to EOF also verifies the ZIP CRC.
                with z.open(info) as f:
                    size,digest=stream_hash(f)
                if size!=info.file_size: raise SystemExit(f'APK entry size mismatch: {info.filename}')
                rows.append(record(info.filename,size,digest,'APK entry; map to Gradle/SBOM or project asset provenance'))
    return rows

def tar_inventory(path):
    rows=[]; packages=[]; package_docs={}; owners={}; links={}
    with open_tar(path) as t:
        for m in t:
            name=m.name.removeprefix('./').lstrip('/')
            if '..' in pathlib.PurePosixPath(name).parts: raise SystemExit(f'Unsafe archive path: {name}')
            if m.issym() or m.islnk():
                target=m.linkname
                if m.issym() and not target.startswith('/'):
                    target=posixpath.join(posixpath.dirname(name),target)
                links[name]=posixpath.normpath('/'+target.lstrip('/')).lstrip('/')
                continue
            if not m.isfile(): continue
            f=t.extractfile(m)
            if f is None: continue
            metadata=name=='var/lib/dpkg/status' or (name.startswith('var/lib/dpkg/info/') and name.endswith('.list'))
            with f:
                if metadata:
                    if m.size>32*1024*1024: raise SystemExit(f'Oversized dpkg metadata: {name}')
                    data=f.read()
                    size,digest=len(data),sha(data)
                else:
                    size,digest=stream_hash(f)
            if size!=m.size: raise SystemExit(f'Rootfs member size mismatch: {name}')
            rows.append(record(name,size,digest,'Linux ARM64 rootfs archive; dpkg ownership mapped where available'))
            if name.startswith('var/lib/dpkg/info/') and name.endswith('.list'):
                pkg=pathlib.PurePosixPath(name).name[:-5]
                for owned in data.decode('utf-8','replace').splitlines():
                    owned=owned.strip().lstrip('/')
                    if owned: owners.setdefault(owned,[]).append(pkg)
            if name=='var/lib/dpkg/status':
                for block in data.decode('utf-8','replace').split('\n\n'):
                    fields={}
                    for line in block.splitlines():
                        if line and not line[0].isspace() and ': ' in line:
                            k,v=line.split(': ',1); fields[k]=v
                    if fields.get('Package'):
                        packages.append({k:fields.get(k,'') for k in ('Package','Version','Architecture','Source','Status')})
            if name.startswith('usr/share/doc/') and name.endswith('/copyright'):
                package_docs[name]=digest
    # Resolve copyright aliases only inside the archive, with a bounded chain.
    def copyright_target(name):
        seen=set()
        for _ in range(32):
            if name in seen: return None
            seen.add(name)
            if name in package_docs: return name
            parts=name.split('/')
            for i in range(len(parts),0,-1):
                prefix='/'.join(parts[:i])
                if prefix in links:
                    name=posixpath.join(links[prefix],*parts[i:])
                    break
            else: return None
        return None
    pkg_by_name={}
    for package in packages:
        pkg_by_name[package['Package']+':'+package['Architecture']]=package
        pkg_by_name.setdefault(package['Package'],package)
    for row in rows:
        names=owners.get(row['path'],[])
        if names:
            row['dpkg_owners']=names
            row['package_sources']=[pkg_by_name.get(n,{}) for n in names]
            for n in names:
                doc='usr/share/doc/'+n.split(':',1)[0]+'/copyright'
                target=copyright_target(doc)
                if target:
                    row.setdefault('copyright_evidence',[]).append({'path':doc,'resolved_path':target,'sha256':package_docs[target]})
    for package in packages:
        doc='usr/share/doc/'+package['Package']+'/copyright'
        target=copyright_target(doc)
        if target:
            package['copyright_evidence']={'path':doc,'resolved_path':target,'sha256':package_docs[target]}
    return rows,packages,package_docs

def verify_package_manifest(packages, manifest):
    """Compare installed versions against the checksummed workstation receipt."""
    expected={}
    for line in manifest.read_text(encoding='utf-8').splitlines():
        parts=line.split('\t')
        if len(parts)==4 and parts[2] in {'npm-registry','pure-python-wheel'}: continue
        if len(parts)!=3 or not all(parts):
            raise SystemExit('Malformed Ubuntu package manifest row')
        name,version,arch=parts
        key=(name,arch)
        if key in expected: raise SystemExit('Duplicate Ubuntu package manifest row: '+name)
        expected[key]=version
    installed=[p for p in packages if p.get('Status','').endswith(' ok installed')]
    if not installed: raise SystemExit('No installed Ubuntu package records')
    actual={}
    for p in installed:
        key=(p['Package'],p['Architecture'])
        if key in actual: raise SystemExit('Duplicate installed Ubuntu package: '+p['Package'])
        actual[key]=p['Version']
    mismatches=[f'{name}:{arch}' for (name,arch),version in actual.items() if expected.get((name,arch))!=version]
    if mismatches: raise SystemExit('Ubuntu build receipt mismatch: '+', '.join(mismatches[:20]))
    return {'installed_packages':len(installed),'matched_installed_versions':len(actual),
            'receipt_records_not_installed':len(set(expected)-set(actual)),
            'packages_with_copyright_evidence':sum('copyright_evidence' in p for p in installed),
            'packages_missing_copyright_evidence':sorted(f"{p['Package']}:{p['Architecture']}" for p in installed if 'copyright_evidence' not in p),
            'reproducibility':'PACKAGE_VERSION_MATCH_ONLY; byte reproducibility not asserted',
            'license_clearance':'NOT_ASSERTED'}


def verify_workstation_overrides(apk_rows, rootfs_rows, manifest, archive_input):
    """Bind overridden/extra payloads to the actual Full APK manifest, not dpkg labels."""
    if (manifest.get('payloadBytes') != archive_input['bytes']
            or manifest.get('payloadSha256') != archive_input['sha256']):
        raise SystemExit('Workstation manifest/archive mismatch')
    apk_by_path={row['path']:row for row in apk_rows}
    root_by_path={row['path']:row for row in rootfs_rows}
    overrides=[]
    for name,field,apk_path,root_path,source in (
        ('gh','ghSha256','assets/gh-linux-arm64','usr/bin/gh',
         'https://github.com/cli/cli; Aksara Cortex safeexec replacement'),
        ('pnpm','pnpmSha256','assets/pnpm-10.34.7.tgz','opt/aksara/pnpm-10.34.7.tgz',
         'https://registry.npmjs.org/pnpm; upstream npm archive'),
    ):
        expected=manifest.get(field,'')
        a=apk_by_path.get(apk_path)
        r=root_by_path.get(root_path)
        if not isinstance(expected,str) or not re.fullmatch(r'[0-9a-f]{64}',expected) or not a or not r or a['sha256']!=expected or r['sha256']!=expected:
            raise SystemExit('Workstation override mismatch: '+name)
        for row in (a,r):
            row['origin']=source+'; matched APK and rootfs manifest SHA-256'
            row['license_evidence']='exact upstream and transitive license review required; dpkg copyright alone is insufficient'
        overrides.append({'component':name,'apk_path':apk_path,'rootfs_path':root_path,
                          'sha256':expected,'source':source,'license_clearance':'NOT_ASSERTED'})
    # The new manifest pins these additional actual artifacts. Historic fixtures
    # are still readable, but a newly built Full APK must carry the new fields.
    if 'aptSnapshot' in manifest:
        for field in ('aptIndexReceiptSha256','cortexBaseSha256','cortexOverlaySha256',
                      'cortexUpstreamApkSha256','opencodeBinarySha256','pythonPptxSha256'):
            if not re.fullmatch(r'[0-9a-f]{64}',manifest.get(field,'')):
                raise SystemExit('Missing workstation provenance: '+field)
        checks=(
            ('python-pptx','pythonPptxSha256',apk_by_path.get('assets/python_pptx-1.0.2-py3-none-any.whl'),
             root_by_path.get('opt/aksara/python_pptx-1.0.2-py3-none-any.whl')),
            ('opencode','opencodeBinarySha256',root_by_path.get('usr/local/bin/opencode')),
            ('cortex-development-overlay','cortexOverlaySha256',
             apk_by_path.get('assets/devpkgs-arm64.tar') or apk_by_path.get('assets/devpkgs-arm64.tar.gz')),
        )
        for name,field,*copies in checks:
            expected=manifest[field]
            if any(not row or row['sha256']!=expected for row in copies):
                raise SystemExit('Workstation provenance mismatch: '+name)
            for row in copies:
                row['license_evidence']='exact artifact hash matched; upstream and transitive license review required'
            overrides.append({'component':name,'sha256':expected,'paths':[row['path'] for row in copies],
                              'license_clearance':'NOT_ASSERTED'})
    return overrides


def compare_workstation_inventories(baseline, candidate):
    """Compare exact archive bytes separately from installed package versions.

    Identical hashes are evidence of equal bytes, not proof that the two
    input artifacts came from independent cold builds.
    """
    source=baseline.get('source_commit','')
    if not re.fullmatch(r'[0-9a-f]{40}',source) or candidate.get('source_commit')!=source:
        raise SystemExit('Reproducibility comparison requires the same source commit')
    def rootfs_hash(report):
        rows=[i for i in report.get('inputs',[]) if i.get('kind')=='rootfs_archive']
        if len(rows)!=1 or not re.fullmatch(r'[0-9a-f]{64}',rows[0].get('sha256','')) or not isinstance(rows[0].get('bytes'),int) or rows[0]['bytes']<=0:
            raise SystemExit('Reproducibility comparison requires one valid rootfs input')
        return rows[0]['bytes'],rows[0]['sha256']
    def package_versions(report):
        versions={}
        for p in report.get('rootfs_packages',[]):
            if not p.get('Status','').endswith(' ok installed'): continue
            key=(p['Package'],p['Architecture'])
            if key in versions or not all(key) or not p['Version']:
                raise SystemExit('Invalid installed package comparison record')
            versions[key]=p['Version']
        if not versions: raise SystemExit('Reproducibility comparison requires installed packages')
        return versions
    old=rootfs_hash(baseline); new=rootfs_hash(candidate)
    a=package_versions(baseline); b=package_versions(candidate)
    delta=[{'package':name,'architecture':arch,'baseline':a.get((name,arch)),
            'candidate':b.get((name,arch))} for name,arch in sorted(set(a)|set(b))
            if a.get((name,arch))!=b.get((name,arch))]
    return {'source_commit':source,'rootfs_bytes_match':old==new,
            'baseline_rootfs_sha256':old[1],'candidate_rootfs_sha256':new[1],
            'installed_package_versions_match':not delta,'package_differences':delta,
            'independent_cold_builds_verified':False,
            'license_clearance':'NOT_ASSERTED'}

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--apk',type=pathlib.Path,required=True)
    ap.add_argument('--archive',type=pathlib.Path)
    ap.add_argument('--package-manifest',type=pathlib.Path)
    ap.add_argument('--compare-with',type=pathlib.Path,help='Compare rootfs bytes and installed versions against a prior same-commit inventory')
    ap.add_argument('--source-commit',required=True)
    ap.add_argument('--output',type=pathlib.Path,required=True)
    a=ap.parse_args()
    if not re.fullmatch(r'[0-9a-f]{40}',a.source_commit): raise SystemExit('source commit must be a full lowercase SHA')
    if not a.apk.is_file() or a.apk.stat().st_size==0: raise SystemExit('APK missing or empty')
    rows=apk_inventory(a.apk); packages=[]; docs={}; overrides=[]
    inputs=[{'kind':'apk','file':a.apk.name,'bytes':a.apk.stat().st_size,'sha256':file_hash(a.apk)}]
    if a.archive:
        if not a.archive.is_file(): raise SystemExit('rootfs archive missing')
        more,packages,docs=tar_inventory(a.archive)
        inputs.append({'kind':'rootfs_archive','file':a.archive.name,'bytes':a.archive.stat().st_size,'sha256':file_hash(a.archive)})
        with zipfile.ZipFile(a.apk) as z:
            if 'assets/workstation-manifest.json' in z.namelist():
                info=z.getinfo('assets/workstation-manifest.json')
                if info.file_size>64*1024: raise SystemExit('Oversized workstation manifest')
                manifest=json.loads(z.read(info))
                overrides=verify_workstation_overrides(rows,more,manifest,inputs[-1])
        rows.extend(more)
    categories={}
    for row in rows: categories[row['category']]=categories.get(row['category'],0)+1
    result={'schema':'aksara.release-payload-inventory.v1','generated_at':datetime.now(timezone.utc).isoformat(),
      'source_commit':a.source_commit,'inputs':inputs,
      'summary':{'files':len(rows),'categories':categories,'rootfs_packages':len(packages),
        'copyright_documents':len(docs),'license_clearance':'NOT_ASSERTED; unmapped entries require manual provenance/license review'},
      'rootfs_packages':packages,
      'workstation_overrides':overrides,
      'rootfs_copyright_documents':[{'path':k,'sha256':v} for k,v in sorted(docs.items())],
      'files':rows}
    a.output.mkdir(parents=True,exist_ok=True)
    if a.package_manifest:
        if not a.archive: raise SystemExit('Package manifest requires rootfs archive')
        result['package_verification']=verify_package_manifest(packages,a.package_manifest)
        (a.output/'ubuntu-package-verification.json').write_text(json.dumps(result['package_verification'],indent=2,sort_keys=True)+'\n')
        print(json.dumps(result['package_verification'],sort_keys=True))
    if a.compare_with:
        baseline=json.loads(a.compare_with.read_text(encoding='utf-8'))
        comparison=compare_workstation_inventories(baseline,result)
        (a.output/'workstation-reproducibility.json').write_text(json.dumps(comparison,indent=2,sort_keys=True)+'\n')
        print(json.dumps(comparison,sort_keys=True))
    (a.output/'release-payload-inventory.json').write_text(json.dumps(result,indent=2,sort_keys=True)+'\n')
    with (a.output/'release-payload-inventory.csv').open('w',newline='') as f:
        w=csv.DictWriter(f,fieldnames=['path','category','bytes','sha256','origin','license_evidence']);w.writeheader()
        for row in rows: w.writerow({k:row.get(k,'') for k in w.fieldnames})
    print(json.dumps(result['summary'],sort_keys=True))
if __name__=='__main__': main()
