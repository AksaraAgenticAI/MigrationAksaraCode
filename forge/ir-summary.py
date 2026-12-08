"""Check and summarize Kotlin compiler IR evidence from an actual compile."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import subprocess

def summarize(lines, commit):
    lines=iter(lines)
    header=json.loads(next(lines))
    if header.get("schema")!=1 or header.get("scope")!="compiler IR resolved call symbols before JVM lowering":
        raise ValueError("Invalid IR report")
    count=bound=named=typed=0
    sources=Counter()
    kinds=Counter()
    end=None
    for raw in lines:
        row=json.loads(raw)
        if end is not None:
            raise ValueError("Trailing IR records")
        if row.get("end") is True:
            end=row
            continue
        if (row.get("kind") not in ("call","constructor") or
            type(row.get("symbolBound")) is not bool or
            not isinstance(row.get("source"),str) or
            type(row.get("offset")) is not int):
            raise ValueError("Invalid IR call")
        count+=1
        sources[row["source"]]+=1
        kinds[row["kind"]]+=1
        if row["symbolBound"]:
            bound+=1
            if not isinstance(row.get("targetName"),str) or not isinstance(row.get("parameterClassifiers"),list):
                raise ValueError("Bound symbol missing declaration")
            named+=bool(row.get("target"))
            typed+=bool(row.get("returnClassifier")) and all(isinstance(x,str) for x in row["parameterClassifiers"])
    if not count or not bound or not end or end.get("calls")!=count or end.get("boundSymbols")!=bound:
        raise ValueError("IR footer or compiler coverage missing")
    return {"schema":1,"commit":commit,"calls":count,"boundSymbols":bound,"unboundSymbols":count-bound,
            "qualifiedTargets":named,"classifiableSignatures":typed,"sourceBasenames":len(sources),
            "kinds":dict(kinds),"topSourceBasenames":sources.most_common(20),
            "limitations":["Compiler-resolved IR symbols, not actual virtual dispatch or runtime reachability.",
                           "IR includes generated/synthetic calls. Source basenames may collide.",
                           "Classifier names omit generic arguments and nullability; local and type-parameter names may be absent.",
                           "Scope is the compiled app variant, not every engine or variant."]}

def main():
    p=argparse.ArgumentParser()
    p.add_argument("report",type=Path)
    p.add_argument("output",type=Path)
    args=p.parse_args()
    commit=subprocess.check_output(["git","rev-parse","HEAD"],text=True).strip()
    with args.report.open(encoding="utf-8") as f:
        result=summarize(f,commit)
    with args.report.open("rb") as f:
        result["reportSha256"]=hashlib.file_digest(f,"sha256").hexdigest()
    args.output.write_text(json.dumps(result,indent=2)+"\n",encoding="utf-8")

if __name__=="__main__":
    main()
