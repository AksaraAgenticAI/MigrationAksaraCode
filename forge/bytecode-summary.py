"""Validate compiler-emitted invocation evidence and quantify unresolved targets."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import subprocess

KINDS = {"static", "special", "virtual", "interface", "dynamic-unresolved"}
RESOLUTIONS = {"exact-declaration", "owner-scanned-declaration-unresolved", "owner-outside-scope"}

def method(value):
    return isinstance(value, dict) and all(isinstance(value.get(k), str) and value[k]
                                           for k in ("owner", "name", "descriptor"))

def summarize(lines, commit):
    rows = iter(lines)
    header = json.loads(next(rows))
    if header.get("schema") != 2 or header.get("commit") != commit or not re.fullmatch(r"[0-9a-f]{40,64}", commit):
        raise ValueError("Bytecode schema or checkout mismatch")
    for key in ("classes", "declaredMethods"):
        if type(header.get(key)) is not int or header[key] <= 0:
            raise ValueError("Missing compiled inventory")
    kinds, resolutions, owners = Counter(), Counter(), Counter()
    end = None
    for line in rows:
        row = json.loads(line)
        if end is not None:
            raise ValueError("Trailing bytecode rows")
        if row.get("end") is True:
            end = row
            continue
        kind = row.get("kind")
        if kind not in KINDS or not method(row.get("from")):
            raise ValueError("Invalid invocation row")
        kinds[kind] += 1
        owners[row["from"]["owner"]] += 1
        if kind == "dynamic-unresolved":
            if not method(row.get("bootstrap")):
                raise ValueError("Missing bootstrap descriptor")
            resolutions[kind] += 1
        else:
            status = row.get("resolution")
            if status not in RESOLUTIONS or not method(row.get("target")):
                raise ValueError("Invalid invocation target")
            if row.get("targetOwnerScanned") is not (status != "owner-outside-scope"):
                raise ValueError("Inconsistent target scope")
            resolutions[status] += 1
    total = sum(kinds.values())
    if end is None or total == 0 or end.get("invocations") != total or len(owners) > header["classes"]:
        raise ValueError("Missing or inconsistent bytecode footer")
    return {"schema": 1, "commit": commit, "classes": header["classes"],
            "declaredMethods": header["declaredMethods"], "invocations": total,
            "kinds": dict(sorted(kinds.items())), "resolution": dict(sorted(resolutions.items())),
            "exactDeclarationFraction": resolutions["exact-declaration"] / total,
            "topCallingClasses": [{"owner": k, "invocations": n}
                                  for k, n in sorted(owners.items(), key=lambda v: (-v[1], v[0]))[:20]],
            "limitations": ["Exact JVM declaration match is not dynamic dispatch resolution.",
                            "Outside-scope targets may be valid library or engine methods.",
                            "No dead-code or source-level Kotlin reachability claims."]}

def main():
    p = argparse.ArgumentParser()
    p.add_argument("report", type=Path)
    p.add_argument("summary", type=Path)
    args = p.parse_args()
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    with args.report.open(encoding="utf-8") as stream:
        report = summarize(stream, commit)
    with args.report.open("rb") as stream:
        report["reportSha256"] = hashlib.file_digest(stream, "sha256").hexdigest()
    args.summary.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
