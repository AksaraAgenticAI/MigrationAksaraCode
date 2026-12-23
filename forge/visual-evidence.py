"""Validate the existing VisualParityTest capture matrix; never synthesize device evidence."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import shutil

VIEWPORTS = ((360,800),(390,844),(393,852),(412,915))
# Pixels per dp where it is not 1; visual-offline.sh sets the same density.
SCALES = {393: 2}
SCREENS = ("welcome","connection","dashboard","thinking","attachments","voice-permission",
           "streaming","chat","composer-focused","voice","studio")
# Captured in both orientations by the same instrumentation class; not part of the preservation comparison.
ROTATED = ("main-settings","cortex-settings","cortex-dashboard","inspector","evaluation","benchmark",
           "update-current","update-available","update-downloading","update-up-to-date")
CRITICAL = ("topbar","conversation","composer-form")
PRESERVATION = ("welcome","connection","dashboard","thinking","attachments","streaming","chat")

# Each rotated screen is captured in portrait and in landscape.
CAPTURES = len(VIEWPORTS)*(len(SCREENS)+2*len(ROTATED))

def digest(p):
    with p.open("rb") as stream:
        return hashlib.file_digest(stream,"sha256").hexdigest()

def capture(root,width,height,screen,folder=None):
    folder=folder or width
    scale=SCALES.get(folder,1)
    pixels=(width*scale,height*scale)
    base=root/str(folder)/f"{folder}-{screen}"
    png=base.with_suffix(".png")
    with png.open("rb") as f:
        h=f.read(24)
    if len(h)!=24 or h[:8]!=b"\x89PNG\r\n\x1a\n" or h[12:16]!=b"IHDR" or struct.unpack(">II",h[16:24])!=pixels:
        raise ValueError(f"Invalid or mismatched PNG header: {base.name}")
    meta_file=base.with_suffix(".capture.json")
    meta=json.loads(meta_file.read_text(encoding="utf-8"))
    if meta.get("systemEducationVisible") is not False or (meta.get("width"),meta.get("height"))!=pixels or meta.get("density")!=float(scale):
        raise ValueError(f"Invalid capture metadata: {base.name}")
    sem_file=base.with_suffix(".json")
    nodes=json.loads(sem_file.read_text(encoding="utf-8"))
    if not isinstance(nodes,list) or not nodes:
        raise ValueError(f"Missing semantics: {base.name}")
    tags={}
    for node in nodes:
        rect=node.get("rect",{})
        vals=[rect.get(k) for k in ("x","y","width","height")]
        if any(type(v) not in (int,float) or not math.isfinite(v) for v in vals) or min(vals[2:])<0:
            raise ValueError(f"Invalid geometry: {base.name}")
        tag=node.get("tag")
        if tag in CRITICAL:
            tags.setdefault(tag,[]).append(rect)
    if screen=="welcome":
        for tag in CRITICAL:
            matches=tags.get(tag,[])
            if len(matches)!=1:
                raise ValueError(f"Missing or ambiguous required semantics tag: {base.name}/{tag}")
            rect=matches[0]
            if rect["width"]<=0 or rect["height"]<=0 or rect["x"]<8*scale or rect["x"]+rect["width"]>(width-8)*scale:
                raise ValueError(f"Clipped critical control: {base.name}/{tag}")
    return {"width":width,"height":height,"scale":scale,"screen":screen,"pngSha256":digest(png),
            "metadataSha256":digest(meta_file),"semanticsSha256":digest(sem_file),
            "semanticsNodes":len(nodes),"criticalTags":tags}

def manifest(root):
    commit=(root/"source-commit.txt").read_text().strip()
    fingerprint=(root/"device-fingerprint.txt").read_text().strip()
    api=(root/"api-level.txt").read_text().strip()
    apk=(root/"apk-sha256.txt").read_text().splitlines()
    if not re.fullmatch(r"[0-9a-f]{40,64}",commit) or not fingerprint or not api.isdigit():
        raise ValueError("Missing capture provenance")
    if len(apk)!=2 or any(not re.match(r"^[0-9a-f]{64}\s",line) for line in apk):
        raise ValueError("Missing APK identities")
    rows=[]
    for width,height in VIEWPORTS:
        log=(root/f"test-{width}.txt").read_text(encoding="utf-8")
        if not re.search(r"^OK \([1-9][0-9]* tests?\)",log,re.M):
            raise ValueError(f"Instrumentation did not pass: {width}")
        for screen in SCREENS:
            rows.append(capture(root,width,height,screen))
        for screen in ROTATED:
            rows.append(capture(root,width,height,f"{screen}-portrait"))
            rows.append(capture(root,height,width,f"{screen}-landscape",folder=width))
    return {"schema":1,"commit":commit,"deviceFingerprint":fingerprint,"api":int(api),
            "apkSha256":[line.split()[0] for line in apk],"captures":rows,
            "limitations":["Capture hashes and semantics checks, not a pixel decode or visual acceptance.",
                           "No real camera/sensors, TalkBack interaction, or exhaustive accessibility certification.",
                           "APK hash alone does not prove it was built from the stated commit."]}

def compare(baseline,current):
    b,c=manifest(baseline),manifest(current)
    if (b["deviceFingerprint"],b["api"])!=(c["deviceFingerprint"],c["api"]):
        raise ValueError("Baseline device/API mismatch")
    repo=Path(__file__).resolve().parent.parent
    comparator=repo/"android-native/visual-tests/compare-native-preservation.py"
    # Reuse the existing pixel comparator without altering the repository or its golden assets.
    with tempfile.TemporaryDirectory(prefix="forge-visual-") as tmp:
        tmp=Path(tmp)
        old=tmp/"android-native/baseline-evidence/approved/android"
        new=tmp/"docs/android-rebuild/visual-comparison/android"
        old.mkdir(parents=True);new.mkdir(parents=True)
        for width,_ in VIEWPORTS:
            for screen in PRESERVATION:
                name=f"{width}-{screen}.png"
                shutil.copyfile(baseline/str(width)/name,old/name)
                shutil.copyfile(current/str(width)/name,new/name)
        run=subprocess.run(["python3",str(comparator)],cwd=tmp,check=False,timeout=180)
        result=tmp/"docs/android-rebuild/visual-comparison/native-preservation.json"
        if not result.is_file():
            raise RuntimeError("Existing comparator did not produce evidence")
        rows=json.loads(result.read_text())
        if len(rows)!=len(VIEWPORTS)*len(PRESERVATION):
            raise RuntimeError("Incomplete comparator evidence")
        passed=run.returncode==0 and all(row.get("pass") is True for row in rows)
        return {"schema":1,"baselineCommit":b["commit"],"currentCommit":c["commit"],
                "baselineManifest":b,"currentManifest":c,"pixelComparison":rows,"passed":passed,
                "limitations":["Caller must independently approve the baseline and matching theme/wallpaper/locale.",
                               "Only the existing preservation matrix is pixel-compared; other screens are capture-validated."]}

def main():
    p=argparse.ArgumentParser()
    p.add_argument("current",type=Path)
    p.add_argument("output",type=Path)
    p.add_argument("--approved-baseline",type=Path)
    args=p.parse_args()
    report=compare(args.approved_baseline,args.current) if args.approved_baseline else manifest(args.current)
    with args.output.open("x",encoding="utf-8") as f:
        json.dump(report,f,indent=2);f.write("\n")
    if report.get("passed") is False:
        raise SystemExit("Visual preservation comparison failed")

if __name__=="__main__":
    main()
