#!/usr/bin/env python3
"""Explicit on-device Hermes regression: actual provider + independently checked outputs.
No install, credential reads, automatic retry, or synthetic PASS."""
import argparse
import json
import math
import os
from pathlib import Path
import re
import subprocess
import tempfile
import sys
from aksara_agent_protocol import VerificationStream

def expected_primes():
    return [n for n in range(2,1001) if all(n%d for d in range(2,math.isqrt(n)+1))]

def check_primes(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size>65536:
        raise ValueError("Missing/invalid primes.json")
    actual=json.loads(path.read_text())
    if not isinstance(actual,list) or any(type(x) is not int for x in actual) or actual!=expected_primes():
        raise ValueError("Incorrect primes: expected 168 integers, first 2, last 997")
    return {"count":len(actual),"first":actual[0],"last":actual[-1]}

def check_video(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size==0:
        raise ValueError("Missing/empty neural.mp4")
    p=subprocess.run(["ffprobe","-v","error","-select_streams","v:0","-show_entries","stream=width,height,r_frame_rate:format=duration","-of","json",str(path)],capture_output=True,text=True,timeout=60,check=True)
    info=json.loads(p.stdout)
    v=info["streams"][0]
    n,d=map(int,v["r_frame_rate"].split("/"))
    duration=float(info["format"]["duration"])
    if (v["width"],v["height"])!=(1280,720) or d<=0 or n!=24*d or not 9.9<=duration<=10.1:
        raise ValueError("Video does not meet 720p, 24fps, 10 seconds")
    subprocess.run(["ffmpeg","-v","error","-xerror","-i",str(path),"-map","0:v:0","-f","null","-"],capture_output=True,timeout=120,check=True)
    return {"width":1280,"height":720,"fps":24,"seconds":duration,"decoded":True}

def run_turn(work,prompt,provider,model):
    argv=["bash","/usr/local/bin/aksara-agents","headless","hermes","--in",str(work),"chat","--oneshot","--format","stream-json","--query-file","-"]
    if provider:argv+=["--provider",provider]
    if model:argv+=["--model",model]
    stream=VerificationStream("hermes")
    # Preserve only parsed evidence, never print raw provider output or secrets.
    with tempfile.TemporaryFile() as out:
        p=subprocess.run(argv,cwd=work,input=prompt.encode(),stdout=out,stderr=subprocess.DEVNULL,timeout=600)
        out.seek(0)
        for line in out:
            if len(line)<=262144:stream.accept(line.decode("utf-8","replace"))
    if not stream.completed(p.returncode):
        raise RuntimeError("Hermes did not complete; inspect private gateway logs")
    return {"events":stream.events,"tools":len(stream.tools),"reported_tool_exits":[x["exit_code"] for x in stream.tools if x["exit_code"] is not None]}

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--provider",default="")
    ap.add_argument("--model",default="")
    ap.add_argument("--video",action="store_true",help="also run one real video task")
    args=ap.parse_args()
    if not os.environ.get("CORTEX_ROOT") or not Path("/usr/local/bin/aksara-agents").is_file():
        ap.error("Run only inside Cortex")
    if args.provider and not re.fullmatch(r"[A-Za-z0-9_-]{1,60}",args.provider):ap.error("Invalid provider")
    if args.model and not re.fullmatch(r"[A-Za-z0-9._:/@+-]{1,160}",args.model):ap.error("Invalid model")
    root=Path.home()/"aksara-agent-workspace"
    root.mkdir(exist_ok=True)
    if root.is_symlink():raise SystemExit("Unsafe workspace root")
    work=Path(tempfile.mkdtemp(prefix="hermes-regression-",dir=root))
    report={"workspace":work.name,"provider_requested":args.provider,"model_requested":args.model,"tests":{}}
    cases=[("primes","Bina skrip Python sebenar yang mencari prime numbers (nombor perdana) 1 hingga 1000. Jalankan dan simpan senarai integer menaik dalam primes.json di workspace ini. Jangan hanya tulis kod dalam chat.",lambda:check_primes(work/"primes.json"))]
    if args.video:cases.append(("video","Cipta video animasi rangkaian neural selama 10 saat menggunakan Python dan FFmpeg, 720p, 24fps, 16:9. Simpan neural.mp4 dalam workspace ini, jalankan dan sahkan fail sebenar. NumPy tidak wajib.",lambda:check_video(work/"neural.mp4")))
    for name,prompt,verify in cases:
        try:
            evidence=run_turn(work,prompt,args.provider,args.model)
            report["tests"][name]={"status":"PASS","execution":evidence,"independent":verify()}
        except (OSError,ValueError,RuntimeError,subprocess.SubprocessError,KeyError,IndexError) as exc:
            report["tests"][name]={"status":"FAIL","error_type":type(exc).__name__}
            # Do not repeat provider calls after a failed turn or verification.
            break
    report["status"]="PASS" if len(report["tests"])==len(cases) and all(t["status"]=="PASS" for t in report["tests"].values()) else "FAIL"
    (work/"acceptance.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))
    return 0 if report["status"]=="PASS" else 1

if __name__=="__main__":raise SystemExit(main())
