#!/usr/bin/env python3
"""Build pinned, unmodified LibRaw sources in an isolated camera JNI target."""
import argparse
import concurrent.futures
import hashlib
import os
import re
import shutil
import subprocess
import tarfile
import urllib.request
from pathlib import Path

VERSION = "0.21.5"
NAME = f"LibRaw-{VERSION}"
SHA256 = "a74a2e68303d3b9219f82318f935b28c5c4abd7f2c9f7dbf8faa4997c9038305"
SIZE = 1531452
TARGETS = {"arm64-v8a": "aarch64-linux-android31", "x86_64": "x86_64-linux-android31"}

def valid(path):
    return path.is_file() and path.stat().st_size == SIZE and hashlib.sha256(path.read_bytes()).hexdigest() == SHA256

def prepare(cache):
    cache.mkdir(parents=True, exist_ok=True)
    archive = cache / f"{NAME}.tar.gz"
    if not valid(archive):
        tmp = archive.with_suffix(".partial")
        try:
            with urllib.request.urlopen(f"https://www.libraw.org/data/{NAME}.tar.gz", timeout=90) as src:
                data = src.read(SIZE + 1)
            if len(data) != SIZE or hashlib.sha256(data).hexdigest() != SHA256:
                raise RuntimeError("LibRaw source checksum mismatch")
            tmp.write_bytes(data)
            tmp.replace(archive)
        finally:
            tmp.unlink(missing_ok=True)
    extracted = cache / NAME
    if extracted.exists():
        shutil.rmtree(extracted)
    with tarfile.open(archive, "r:gz") as tar:
        members = tar.getmembers()
        for member in members:
            target = (cache / member.name).resolve()
            if not target.is_relative_to(extracted.resolve()) or not (member.isfile() or member.isdir()):
                raise RuntimeError(f"Unsafe archive entry: {member.name}")
        tar.extractall(cache, members=members)
    return archive, extracted

def main():
    parser = argparse.ArgumentParser()
    for arg in ("ndk", "cache", "jni", "assets", "bridge"):
        parser.add_argument("--" + arg, type=Path, required=True)
    parser.add_argument("--abis", required=True)
    a = parser.parse_args()
    archive, source = prepare(a.cache)
    make = (source / "Makefile.am").read_text().replace("\\\n", " ")
    match = re.search(r"^lib_libraw_a_SOURCES\s*=([^\n]+)", make, re.M)
    if not match:
        raise RuntimeError("LibRaw source manifest missing")
    sources = [source / p for p in match.group(1).split()]
    if len(sources) < 50 or not all(p.is_file() and p.suffix == ".cpp" for p in sources):
        raise RuntimeError("Invalid LibRaw source manifest")
    sources.append(a.bridge.resolve())
    compilers = list((a.ndk / "toolchains/llvm/prebuilt").glob("*/bin/clang++"))
    if not compilers:
        raise RuntimeError("Android NDK clang++ unavailable")
    clang = compilers[0]
    a.jni.mkdir(parents=True, exist_ok=True)
    for abi in a.abis.split(","):
        target = TARGETS[abi]
        objdir = a.cache / abi
        objdir.mkdir(exist_ok=True)
        flags = [str(clang), "--target=" + target, "-std=c++17", "-O2", "-fPIC",
                 "-DLIBRAW_NOTHREADS", "-I" + str(source), "-I" + str(source / "libraw"),
                 "-I" + str(source / "internal"), "-fexceptions", "-frtti"]
        def compile_one(item):
            i, path = item
            obj = objdir / f"{i}.o"
            subprocess.run(flags + ["-c", str(path), "-o", str(obj)], check=True)
            return str(obj)
        with concurrent.futures.ThreadPoolExecutor(max_workers=min(4, os.cpu_count() or 1)) as pool:
            objects = list(pool.map(compile_one, enumerate(sources)))
        dest = a.jni / abi / "libaksara_camera_raw.so"
        dest.parent.mkdir(parents=True, exist_ok=True)
        temp = dest.with_suffix(".partial")
        try:
            subprocess.run([str(clang), "--target=" + target, "-shared", "-static-libstdc++",
                            "-Wl,-z,max-page-size=16384", "-Wl,--no-undefined", "-Wl,-soname,libaksara_camera_raw.so",
                            *objects, "-lz", "-lm", "-llog", "-o", str(temp)], check=True)
            temp.replace(dest)
        finally:
            temp.unlink(missing_ok=True)
    license_dir = a.assets / "camera-raw" / "libraw"
    license_dir.mkdir(parents=True, exist_ok=True)
    for filename in ("COPYRIGHT", "LICENSE.CDDL"):
        shutil.copyfile(source / filename, license_dir / filename)
    # Preserve compressed source bytes across Android asset packaging. A .gz suffix
    # may be transformed by asset tooling; the opaque .bin suffix avoids that.
    (license_dir / archive.name).unlink(missing_ok=True)
    shutil.copyfile(archive, license_dir / (archive.name + ".bin"))

if __name__ == "__main__":
    main()
