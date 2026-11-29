#!/usr/bin/env python3
"""Register the actual attested upstream Cortex development overlay before CI apt."""
import pathlib, re, sys, tarfile
root=pathlib.Path(sys.argv[1])
overlay=pathlib.Path(sys.argv[2])
status=root/'var/lib/dpkg/status'
expected={'libc6-dev','libc-dev-bin','libcrypt-dev','linux-libc-dev','rpcsvc-proto'}
def stanzas(data):
    return [s for s in re.split(r'\n{2,}',data.strip()) if s.strip()]
def field(s,k):
    m=re.search(r'^'+re.escape(k)+r':\s*(.+)$',s,re.M)
    return m.group(1).strip() if m else ''
current=stanzas(status.read_text())
libc=next(s for s in current if field(s,'Package')=='libc6' and field(s,'Status').endswith(' installed'))
assert field(libc,'Version').startswith('2.43-')
assert field(libc,'Architecture')=='arm64'
with tarfile.open(overlay,'r:*') as tar:
    resource='var/lib/cortex/devpkgs/status'
    members=tar.getmembers()
    assert all(pathlib.PurePosixPath(m.name).parts and not m.name.startswith('/') and '..' not in pathlib.PurePosixPath(m.name).parts and m.name.startswith(('usr/','var/lib/dpkg/info/','var/lib/cortex/devpkgs/')) for m in members)
    additions=stanzas(tar.extractfile(resource).read().decode())
    assert {field(s,'Package') for s in additions}==expected and len(additions)==len(expected)
    assert all(field(s,'Architecture')=='arm64' and field(s,'Status')=='install ok installed' for s in additions)
    present={field(s,'Package') for s in current if field(s,'Status').endswith(' installed')} & expected
    if present!=expected:
        assert not present, f'Unexpected partial development overlay: {present}'
        tar.extractall(root,filter='data')
        merged=[s for s in current if field(s,'Package') not in expected]+additions
        tmp=status.with_name('status.workstation-new')
        tmp.write_text('\n\n'.join(merged)+'\n\n')
        tmp.chmod(0o644)
        tmp.replace(status)
    for p in ('usr/include/stdio.h','usr/lib/aarch64-linux-gnu/libc.a','usr/lib/aarch64-linux-gnu/crt1.o'):
        assert (root/p).is_file(),p
marker=root/'var/lib/cortex/devpkgs/installed'
marker.parent.mkdir(parents=True,exist_ok=True)
marker.write_text('CI: attested Cortex development overlay\n')
print('Cortex development overlay registered:', ', '.join(sorted(expected)))
