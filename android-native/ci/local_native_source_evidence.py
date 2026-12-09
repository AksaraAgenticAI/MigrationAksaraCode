"""Correlate real ARM64 compile/Ninja dependency inputs with a pinned source scan.

This is a conservative compile-input inventory including smoke targets, not a
linker map or legal clearance. SDK/system headers and generated inputs are
outside the upstream source tree and counted separately.
"""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

PIN = "171527522610996f5f0acf12334e185156ca8f44"


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, sort_keys=True) + "\n")


def capture(root, build_root, ninja):
    root = root.resolve()
    assert subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"],
                                   text=True).strip() == PIN
    candidates = []
    for database in build_root.rglob("compile_commands.json"):
        directory = database.parent
        if directory.name != "arm64-v8a" or not (directory / "build.ninja").is_file():
            continue
        cache = (directory / "CMakeCache.txt").read_text()
        if re.search(r"^CMAKE_BUILD_TYPE:[^=]+=(Release|RelWithDebInfo|MinSizeRel)$", cache, re.M):
            candidates.append(database)
    assert len(candidates) == 1, f"Expected one ARM64 release compile database: {candidates}"
    database = candidates[0]
    directory = database.parent
    commands = json.loads(database.read_text())
    deps = subprocess.check_output([str(ninja.resolve()), "-C", str(directory), "-t", "deps"], text=True)
    # Ninja prints one indented dependency path per line below each object.
    # Only VALID dependency records belong to the completed build.
    dependency_paths = set()
    valid = False
    records = 0
    for line in deps.splitlines():
        if not line.strip():
            valid = False
        elif not line[0].isspace():
            valid = "(VALID)" in line
            records += int(valid)
        elif valid:
            path = Path(line.strip())
            dependency_paths.add((directory / path).resolve())
    assert records > 0 and dependency_paths, "Missing actual Ninja dependency records"
    sources = {(Path(command["directory"]) / command["file"]).resolve() for command in commands}
    assert any(p.name == "aksara_local_inference_jni.cpp" for p in sources)
    assert any(p.name == "llama-model.cpp" for p in sources)
    assert any(p.name == "llama.h" for p in dependency_paths)
    def inventory(paths):
        return [{"path": str(p.relative_to(root)), "sha256": sha(p)}
                for p in sorted(paths) if p.is_relative_to(root) and p.is_file()]
    upstream_sources = inventory(sources)
    upstream_headers = inventory(dependency_paths)
    assert upstream_sources and upstream_headers
    assert any(row["path"] == "include/llama.h" for row in upstream_headers)
    return {"schema": 1, "pin": PIN, "commit": subprocess.check_output(
                ["git", "rev-parse", "HEAD"], text=True).strip(),
            "compile_database_sha256": sha(database),
            "ninja_valid_records": records, "compile_commands": len(commands),
            "upstream_compilation_inputs": upstream_sources,
            "upstream_dependency_inputs": upstream_headers,
            "outside_upstream_source_count": sum(not p.is_relative_to(root) for p in sources),
            "outside_upstream_dependency_count": sum(not p.is_relative_to(root) for p in dependency_paths),
            "limitations": ["Conservative compile input set including smoke targets; not linked object proof.",
                            "Ninja records do not establish every assembler/linker input or SDK license."]}


def review(inputs, scan):
    assert inputs["pin"] == PIN
    files = {row["path"].removeprefix("llama.cpp/"): row
             for row in scan["files"] if row["type"] == "file"}
    found = {}
    for entry in inputs["upstream_compilation_inputs"] + inputs["upstream_dependency_inputs"]:
        path = entry["path"]
        row = files.get(path)
        assert row and row["sha256"] == entry["sha256"] and not row.get("scan_errors"), (
            "Missing, mismatched or errored scanned compiler input: " + path)
        found[path] = {"path": path, "sha256": entry["sha256"],
                       "detected_license": row.get("detected_license_expression_spdx"),
                       "copyrights": row.get("copyrights", [])}
    assert found
    root_license = files.get("LICENSE")
    assert root_license and root_license["detected_license_expression_spdx"] == "MIT"
    expressions = {}
    for row in found.values():
        expression = row["detected_license"] or "no-file-level-detection"
        expressions[expression] = expressions.get(expression, 0) + 1
    return {"schema": 1, "commit": inputs["commit"], "pin": PIN,
            "root_license": "MIT", "root_license_sha256": root_license["sha256"],
            "matched_unique_inputs": len(found), "expressions": expressions,
            "inputs": sorted(found.values(), key=lambda row: row["path"]),
            "manual_review": [row for row in found.values()
                              if row["detected_license"] not in (None, "MIT")],
            "limitations": inputs["limitations"] + [
                "No file-level detection does not prove absence of obligations.",
                "A matched scan is not a legal approval or complete linked dependency closure."]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    modes = parser.add_subparsers(dest="mode", required=True)
    c = modes.add_parser("capture")
    for option in ("root", "build-root", "ninja", "output"):
        c.add_argument("--" + option, type=Path, required=True)
    r = modes.add_parser("review")
    for option in ("inputs", "scan", "output"):
        r.add_argument("--" + option, type=Path, required=True)
    args = parser.parse_args()
    result = capture(args.root, args.build_root, args.ninja) if args.mode == "capture" else review(
        json.loads(args.inputs.read_text()), json.loads(args.scan.read_text()))
    write(args.output, result)
    print("Local native source evidence:", args.mode, args.output)
