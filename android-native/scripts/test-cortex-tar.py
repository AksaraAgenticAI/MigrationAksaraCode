#!/usr/bin/env python3
"""CI-only, process-local ENOSYS simulation. Does not weaken Android confinement."""
import ctypes
import errno
import io
import os
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile

def restrict_openat2():
    lib = ctypes.CDLL("libseccomp.so.2")
    lib.seccomp_init.argtypes = [ctypes.c_uint32]
    lib.seccomp_init.restype = ctypes.c_void_p
    lib.seccomp_syscall_resolve_name.argtypes = [ctypes.c_char_p]
    lib.seccomp_syscall_resolve_name.restype = ctypes.c_int
    lib.seccomp_rule_add.argtypes = [ctypes.c_void_p, ctypes.c_uint32, ctypes.c_int, ctypes.c_uint]
    lib.seccomp_load.argtypes = [ctypes.c_void_p]
    lib.seccomp_release.argtypes = [ctypes.c_void_p]
    ctx = lib.seccomp_init(0x7fff0000)
    if not ctx:
        raise RuntimeError("seccomp initialization failed")
    try:
        nr = lib.seccomp_syscall_resolve_name(b"openat2")
        if nr < 0 or lib.seccomp_rule_add(ctx, 0x00050000 | errno.ENOSYS, nr, 0) != 0:
            raise RuntimeError("Cannot configure ENOSYS test rule")
        if lib.seccomp_load(ctx) != 0:
            raise RuntimeError("Cannot load process-local test restriction")
    finally:
        lib.seccomp_release(ctx)

if len(sys.argv) > 1 and sys.argv[1] == "--restricted":
    restrict_openat2()
    os.execv(sys.argv[2], sys.argv[2:])

def run(*args, check=True):
    return subprocess.run([sys.executable, __file__, "--restricted", *map(str, args)],
                          check=check, timeout=45, capture_output=True)

with tempfile.TemporaryDirectory(prefix="aksara-tar-ci-") as d:
    p = Path(d)
    src, dest = p / "src", p / "dest"
    (src / "a/b").mkdir(parents=True)
    dest.mkdir()
    (src / "a/b/file").write_text("CORTEX_TAR_OK")
    (src / "a/link").symlink_to("b/file")
    archive = p / "nested.tar"
    run("/usr/bin/tar", "-cf", archive, "-C", src, ".")
    run("/usr/bin/tar", "-xf", archive, "-C", dest)
    assert (dest / "a/b/file").read_text() == "CORTEX_TAR_OK"
    assert (dest / "a/link").is_symlink()
    assert os.readlink(dest / "a/link") == "b/file"
    deb, unpacked = p / "deb", p / "unpacked"
    (deb / "DEBIAN").mkdir(parents=True)
    (deb / "usr/share/cortex-test").mkdir(parents=True)
    (deb / "DEBIAN/control").write_text("Package: cortex-probe\nVersion: 1\nArchitecture: all\nMaintainer: Cortex\nDescription: Disposable archive test\n")
    (deb / "usr/share/cortex-test/file").write_text("CORTEX_DEB_OK")
    run("/usr/bin/dpkg-deb", "--build", deb, p / "probe.deb")
    unpacked.mkdir()
    run("/usr/bin/dpkg-deb", "-x", p / "probe.deb", unpacked)
    assert (unpacked / "usr/share/cortex-test/file").read_text() == "CORTEX_DEB_OK"
    # A disposable outside sentinel proves the security fallback does not
    # follow a pre-existing escaping symlink when unpacking a second archive.
    outside = p / "outside"
    outside.mkdir()
    sentinel = outside / "sentinel"
    sentinel.write_text("UNCHANGED")
    (dest / "escape").symlink_to("../outside")
    with tarfile.open(p / "escape.tar", "w") as a:
        data = b"must remain inside"
        member = tarfile.TarInfo("escape/sentinel")
        member.size = len(data)
        a.addfile(member, io.BytesIO(data))
    run("/usr/bin/tar", "-xf", p / "escape.tar", "-C", dest, check=False)
    assert sentinel.read_text() == "UNCHANGED"
print("CORTEX_TAR_COMPAT_OK")
