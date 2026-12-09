"""Exercise the locked candidates through the exact production native engine.
Host evidence only: not Android performance or permission to publish weights.
"""
import hashlib
import json
import subprocess
import tempfile
import time
from pathlib import Path
import argparse

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--catalog",type=Path,required=True)
    p.add_argument("--engine",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    args=p.parse_args()
    catalog=json.loads(args.catalog.read_text())
    assert catalog["status"] in {"evaluation-only","approved"}
    args.output.mkdir(parents=True,exist_ok=True)
    results=[]
    for row in catalog["models"]:
        model_id=row["id"]
        base="https://huggingface.co/"+row["repo"]
        pinned=base+"/resolve/"+row["revision"]+"/"+row["file"]
        pointer=base+"/raw/"+row["revision"]+"/"+row["file"]
        report={"id":model_id,"revision":row["revision"],"sha256":row["sha256"],"bytes":row["bytes"],"status":"failed"}
        log=args.output/(model_id+".txt")
        try:
            with tempfile.TemporaryDirectory(prefix="aksara-candidate-") as folder:
                model=Path(folder)/"candidate.gguf"
                raw=subprocess.check_output(["curl","-fsSL","--retry","2","--connect-timeout","30","--max-time","90",pointer],text=True)
                assert "oid sha256:"+row["sha256"] in raw.splitlines(), "Pinned pointer digest mismatch"
                assert "size "+str(row["bytes"]) in raw.splitlines(), "Pinned pointer size mismatch"
                subprocess.run(["curl","-fL","--retry","2","--retry-all-errors","--connect-timeout","30","--max-time","900","--max-filesize",str(row["bytes"]),pinned,"-o",str(model)],check=True)
                assert model.stat().st_size==row["bytes"]
                with model.open("rb") as file:
                    assert hashlib.file_digest(file,"sha256").hexdigest()==row["sha256"]
                start=time.monotonic()
                prompt="Jawab ringkas dalam bahasa Melayu: apakah maksud memori?"
                if model_id.startswith("qwen"):
                    prompt+=" /no_think"
                with log.open("wb") as out:
                    process=subprocess.run([str(args.engine.resolve()),str(model),prompt],stdout=out,stderr=subprocess.STDOUT,timeout=600)
                report.update({"elapsed_host_seconds":round(time.monotonic()-start,3),"exit_code":process.returncode})
                if process.returncode!=0:
                    print("\n".join(log.read_text(errors="replace").splitlines()[-30:]),flush=True)
                assert process.returncode==0, "Native lifecycle or chat-template failure"
                contents=log.read_text(errors="replace")
                assert "Real inference pass 1:" in contents and "Real inference pass 2:" in contents
                assert "Real model callback cancellation, recovery and reload passed." in contents
                report["status"]="passed"
        except (AssertionError, subprocess.SubprocessError, OSError) as exc:
            report["error"]=str(exc)
        results.append(report)
        print(json.dumps(report),flush=True)
        (args.output/"results.json").write_text(json.dumps({"schema":1,"commit":subprocess.check_output(["git","rev-parse","HEAD"],text=True).strip(),"runtimePin":catalog["runtimePin"],"models":results,"limitations":["Host CPU smoke only, not semantic quality or Android thermal/RAM proof.","No weights uploaded."]},indent=2)+"\n")
    if not all(row["status"]=="passed" for row in results):
        raise SystemExit("One or more locked candidates failed evaluation")

if __name__=="__main__":
    main()
