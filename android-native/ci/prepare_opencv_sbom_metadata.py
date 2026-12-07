#!/usr/bin/env python3
"""Stage the original AAR and minimally normalized Maven POM for strict CycloneDX."""
import hashlib
import pathlib
import re
import urllib.request
import xml.etree.ElementTree as ET

ROOT=pathlib.Path(__file__).resolve().parent
DEST=ROOT/"sbom-metadata"/"org"/"opencv"/"opencv"/"4.12.0"
MIRRORS=("https://repo.maven.apache.org/maven2","https://maven-central.storage-download.googleapis.com/maven2")
PREFIX="/org/opencv/opencv/4.12.0/opencv-4.12.0."
def download(extension, limit):
    failures=[]
    for base in MIRRORS:
        try:
            with urllib.request.urlopen(base+PREFIX+extension,timeout=120) as response:
                data=response.read(limit+1)
            if not 0<len(data)<=limit: raise RuntimeError("Invalid upstream size")
            return data
        except Exception as failure: failures.append(str(failure))
    raise RuntimeError("OpenCV download failed: "+extension+"; "+"; ".join(failures))
def verify(data,extension):
    for algo in ("sha256","sha1"):
        try: digest=download(extension+"."+algo,2048).decode("ascii").strip().split()[0].lower()
        except Exception: continue
        if len(digest)!=hashlib.new(algo).digest_size*2 or not re.fullmatch(r"[0-9a-f]+",digest):
            raise RuntimeError("Invalid upstream checksum")
        if hashlib.new(algo,data).hexdigest()!=digest:
            raise RuntimeError("OpenCV upstream checksum mismatch")
        return
    raise RuntimeError("No upstream checksum available")
def main():
    DEST.mkdir(parents=True,exist_ok=True)
    aar=download("aar",250_000_000); verify(aar,"aar")
    pom=download("pom",100_000); verify(pom,"pom")
    raw=pom.decode("utf-8")
    fixed,count=re.subn(r"<organization>\s*([^<]+?)\s*</organization>",r"<organization><name>\1</name></organization>",raw)
    if count!=1: raise RuntimeError("Unexpected upstream organization metadata")
    tree=ET.fromstring(fixed)
    ns={"m":"http://maven.apache.org/POM/4.0.0"}
    assert tree.findtext("m:groupId",namespaces=ns)=="org.opencv"
    assert tree.findtext("m:artifactId",namespaces=ns)=="opencv"
    assert tree.findtext("m:version",namespaces=ns)=="4.12.0"
    (DEST/"opencv-4.12.0.aar").write_bytes(aar)
    (DEST/"opencv-4.12.0.pom").write_text(fixed,encoding="utf-8")
    print("OpenCV AAR SHA-256:",hashlib.sha256(aar).hexdigest())
if __name__=="__main__": main()
