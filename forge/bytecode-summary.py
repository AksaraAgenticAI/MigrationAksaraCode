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


TYPE_KINDS = {"extends", "interface", "field-type", "method-type", "throws",
              "type-instruction", "field-owner", "field-access-type", "invoke-owner",
              "invoke-type", "bootstrap-owner", "dynamic-type", "array-type", "class-literal", "catch-type"}

def summarize_types(lines, commit, expected_classes):
    rows = iter(lines)
    header = json.loads(next(rows))
    if (header.get("schema") != 1 or header.get("commit") != commit or
            header.get("scope") != "compiled JVM erased types" or
            type(header.get("classes")) is not int or header["classes"] != expected_classes):
        raise ValueError("Type graph schema, commit or class inventory mismatch")
    owners, edges, counts = set(), [], Counter()
    end = None
    for raw in rows:
        row = json.loads(raw)
        if end is not None:
            raise ValueError("Trailing type graph records")
        if row.get("end") is True:
            end = row
            continue
        owner = row.get("owner")
        if not isinstance(owner, str) or not owner or owner in owners:
            raise ValueError("Invalid or duplicate type graph owner")
        owners.add(owner)
        if not isinstance(row.get("dependencies"), list):
            raise ValueError("Missing type dependencies")
        seen = set()
        for edge in row["dependencies"]:
            target, kind, scanned = edge.get("target"), edge.get("kind"), edge.get("targetScanned")
            if (not isinstance(target, str) or not target or target == owner or
                    kind not in TYPE_KINDS or type(scanned) is not bool or (target, kind) in seen):
                raise ValueError("Invalid or duplicate type dependency")
            seen.add((target, kind))
            edges.append((target, scanned))
            counts[kind] += 1
    internal = sum(scanned for _, scanned in edges)
    if (len(owners) != expected_classes or not edges or not end or
            end.get("edges") != len(edges) or end.get("internalEdges") != internal):
        raise ValueError("Type graph footer or inventory mismatch")
    if any(scanned != (target in owners) for target, scanned in edges):
        raise ValueError("Type dependency target scope mismatch")
    return {"classes": len(owners), "edges": len(edges), "internalEdges": internal,
            "externalEdges": len(edges) - internal, "kinds": dict(sorted(counts.items())),
            "limitations": ["Erased JVM types and direct references only; not full generic Kotlin types or runtime reachability."]}

def main():
    p = argparse.ArgumentParser()
    p.add_argument("report", type=Path)
    p.add_argument("summary", type=Path)
    p.add_argument("--type-graph", type=Path)
    args = p.parse_args()
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    with args.report.open(encoding="utf-8") as stream:
        report = summarize(stream, commit)
    with args.report.open("rb") as stream:
        report["reportSha256"] = hashlib.file_digest(stream, "sha256").hexdigest()
    if args.type_graph:
        with args.type_graph.open(encoding="utf-8") as stream:
            report["typeGraph"] = summarize_types(stream, commit, report["classes"])
        with args.type_graph.open("rb") as stream:
            report["typeGraph"]["reportSha256"] = hashlib.file_digest(stream, "sha256").hexdigest()
    args.summary.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
