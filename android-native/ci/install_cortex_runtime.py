#!/usr/bin/env python3
"""Put a verified Cortex runtime in place of the one prepared with the Ubuntu base image.

Usage: install_cortex_runtime.py SOURCE PACKAGE.zip DIRECTORY-IN-PACKAGE GENERATED
The base image and the glibc development files are left alone: they belong to the published workstation.
"""
import shutil
import struct
import sys
import zipfile
from pathlib import Path

LIBRARIES = {"libcortex-exec.so": "jniLibs/arm64-v8a/libcortex-exec.so",
             "libcortex-pty.so": "jniLibs/arm64-v8a/libcortex-pty.so",
             "libcortex-hook.so": "assets/libcortex-hook-arm64.so"}
PAGE = 16384


def check_library(name, data):
    """An AArch64 program or library whose segments fit 16 KB pages and that asks for no executable stack."""
    if data[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", data, 18)[0] != 183:
        raise ValueError(f"{name}: not an ARM64 ELF")
    offset, size, count = struct.unpack_from("<Q", data, 32)[0], *struct.unpack_from("<HH", data, 54)
    loads = 0
    for index in range(count):
        kind, flags = struct.unpack_from("<II", data, offset + index * size)
        align = struct.unpack_from("<Q", data, offset + index * size + 48)[0]
        if kind == 1:
            loads += 1
            if align < PAGE or flags & 3 == 3:
                raise ValueError(f"{name}: a segment is not aligned for 16 KB pages, or is writable and executable")
        if kind == 0x6474E551 and flags & 1:
            raise ValueError(f"{name}: asks for an executable stack")
    if not loads:
        raise ValueError(f"{name}: nothing to load")


def install(source, package, folder, out):
    source, out = Path(source), Path(out)
    with zipfile.ZipFile(package) as archive:
        libraries = {name: archive.read(f"{folder}/jniLibs/arm64-v8a/{name}") for name in LIBRARIES}
        zstd = archive.read(f"{folder}/LICENSE.zstd")
    for name, data in libraries.items():
        check_library(name, data)
    application = source / "app/src/main"
    java = out / "java/org/cortex/terminal"
    for part in ("runtime", "pty"):
        shutil.rmtree(java / part)
        shutil.copytree(application / "java/org/cortex/terminal" / part, java / part)
    # Only the pure helper, not the upstream exported DocumentsProvider.
    shutil.copyfile(application / "java/org/cortex/terminal/documents/DocumentPaths.kt", java / "documents/DocumentPaths.kt")
    shutil.rmtree(out / "assets/scripts")
    shutil.copytree(application / "assets/scripts", out / "assets/scripts")
    for name, data in libraries.items():
        target = out / LIBRARIES[name]
        if not target.is_file():
            raise ValueError(f"{target}: the base runtime is not prepared")
        target.write_bytes(data)
    shutil.copyfile(source / "LICENSE", out / "assets/cortex-licenses/LICENSE")
    (out / "assets/cortex-licenses/LICENSE.zstd").write_bytes(zstd)


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    install(*sys.argv[1:])
