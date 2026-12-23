#!/usr/bin/env python3
"""Pinned independent NCNN and Halide AOT build. Linux x86_64 host; no compiler in APK."""
import argparse, hashlib, pathlib, shutil, subprocess, tarfile, zipfile
from pathlib import Path
import pinned_download

NCNN = "https://github.com/Tencent/ncnn/releases/download/20260526/ncnn-20260526-android-vulkan.zip"
HALIDE = "https://github.com/halide/Halide/releases/download/v21.0.0/Halide-21.0.0-x86-64-linux-b629c80de18f1534ec71fddd8b567aa7027a0876.tar.gz"
MODEL = "https://huggingface.co/edgetools/realesrgan/resolve/b8b8b5de432a09da4ef74279243dcdd66c82d484/realesrgan-x4plus."
def fetch(url, path, limit, digest=None):
    def ok(p):
        if not p.is_file() or not 0 < p.stat().st_size <= limit: return False
        with p.open("rb") as f: sha = hashlib.file_digest(f,"sha256").hexdigest()
        return digest is None or sha == digest
    if ok(path): return
    path.parent.mkdir(parents=True,exist_ok=True)
    temp=path.with_suffix(path.suffix+".partial")
    try:
        def save(src):
            with temp.open("wb") as dst:
                size=0
                while chunk:=src.read(1024*1024):
                    size+=len(chunk)
                    if size>limit: raise RuntimeError("Download exceeds bound")
                    dst.write(chunk)
        pinned_download.fetch(url,120,save)
        if not ok(temp): raise RuntimeError("Pinned artifact digest mismatch: "+path.name)
        temp.replace(path)
    finally: temp.unlink(missing_ok=True)

def extract(archive, dest):
    if (dest/".complete").is_file(): return
    shutil.rmtree(dest,ignore_errors=True); dest.mkdir(parents=True)
    if zipfile.is_zipfile(archive):
        with zipfile.ZipFile(archive) as z:
            for info in z.infolist():
                if not (dest/info.filename).resolve().is_relative_to(dest.resolve()):
                    raise RuntimeError("Unsafe SDK path")
                if (info.external_attr >> 16) & 0o170000 == 0o120000:
                    raise RuntimeError("Unexpected ZIP symlink")
            z.extractall(dest)
    else:
        with tarfile.open(archive) as t:
            # Tar filter rejects path escapes, devices and unsafe links.
            t.extractall(dest,filter="data")
    (dest/".complete").touch()

def run(args):
    subprocess.run([str(a) for a in args],check=True)

def main():
    ap=argparse.ArgumentParser()
    for name in ("ndk","cache","jni","assets","sources"): ap.add_argument("--"+name,type=Path,required=True)
    ap.add_argument("--abis",required=True); a=ap.parse_args()
    a.cache.mkdir(parents=True,exist_ok=True)
    n=a.cache/"ncnn.zip"; h=a.cache/"halide.tar.gz"
    fetch(NCNN,n,33_000_000,"26909c92eed35afed4a966b5e9e503fcb0a529691ea3f910ec2c94a4fff52804")
    fetch(HALIDE,h,184_000_000,"b56139ddc5d863486b9b339e1c9b7cc3f6aadd4dd8a2eff2202e79ca68706091")
    extract(n,a.cache/"ncnn"); extract(h,a.cache/"halide")
    halide_header=next((a.cache/"halide").rglob("Halide.h"))
    include=halide_header.parent
    libs=list((a.cache/"halide").rglob("libHalide.so"))
    if not libs: raise RuntimeError("Halide host compiler library missing")
    libdir=libs[0].parent
    gen=a.cache/"halide_generator"
    run(["c++","-std=c++17","-O2","-I"+str(include),a.sources/"generate.cpp","-L"+str(libdir),
         "-Wl,-rpath,"+str(libdir),"-lHalide","-lpthread","-ldl","-o",gen])
    modeldir=a.assets/"camera-accelerator"; modeldir.mkdir(parents=True,exist_ok=True)
    # Param is immutable Git content; bin additionally checked against its published SHA-256.
    fetch(MODEL+"param",modeldir/"realesrgan-x4plus.param",150_000)
    fetch(MODEL+"bin",modeldir/"realesrgan-x4plus.bin",34_000_000,
          "713ee713b0353afaa27976f0563a64a5043bd70b9bd8936c2e26e25ebcdbcddf")
    param=modeldir/"realesrgan-x4plus.param"
    lines=param.read_text().splitlines()
    if lines[0].strip()!="7767517" or "data" not in lines[2].split(): raise RuntimeError("Unexpected NCNN graph")
    # Parse named top blobs rather than guessing the graph's terminal lines.
    produced=set()
    for line in lines[2:]:
        if not line.strip(): continue
        fields=line.split(); bottoms=int(fields[2]); tops=int(fields[3])
        if len(fields)<4+bottoms+tops: raise RuntimeError("Malformed NCNN layer")
        produced.update(fields[4+bottoms:4+bottoms+tops])
    if not {"data","output"}.issubset(produced): raise RuntimeError("NCNN graph blob contract mismatch")
    for abi in a.abis.split(","):
        target={"arm64-v8a":"arm-64-android","x86_64":"x86-64-android"}[abi]
        out=a.cache/abi; out.mkdir(exist_ok=True)
        run([gen,out/"aksara_halide_detail",target])
        configs=[p for p in (a.cache/"ncnn").rglob("ncnnConfig.cmake") if abi in p.parts]
        if len(configs)!=1: raise RuntimeError("Missing or ambiguous NCNN ABI config: "+abi)
        dest=a.jni/abi; dest.mkdir(parents=True,exist_ok=True)
        run(["cmake","-S",a.sources,"-B",out/"cmake",
             "-DCMAKE_TOOLCHAIN_FILE="+str(a.ndk/"build/cmake/android.toolchain.cmake"),
             "-DANDROID_ABI="+abi,"-DANDROID_PLATFORM=android-31","-DANDROID_STL=c++_static",
             "-DCMAKE_BUILD_TYPE=Release","-Dncnn_DIR="+str(configs[0].parent),
             "-DHALIDE_INCLUDE="+str(include),"-DHALIDE_GENERATED="+str(out),
             "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY="+str(dest)])
        run(["cmake","--build",out/"cmake","--parallel","4"])
    notices=a.assets/"camera-accelerator"/"licenses"; notices.mkdir(exist_ok=True)
    for label,root in (("ncnn",a.cache/"ncnn"),("halide",a.cache/"halide")):
        files=[p for p in root.rglob("*") if p.is_file() and p.name.lower() in ("license","license.txt","license.md","copying","notice","notice.txt")]
        # Pinned upstream project licenses are also committed in APK assets.
        if not files: print("SDK archive has no standalone license file:",label)
        for i,p in enumerate(files): shutil.copyfile(p,notices/f"{label}-{i}-{p.name}")
if __name__=="__main__": main()
