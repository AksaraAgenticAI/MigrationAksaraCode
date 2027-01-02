#!/usr/bin/env python3
"""Compares locked dependencies with a local copy of the public GitHub Advisory Database. Reads files only, sends nothing.

  git clone --depth 1 --filter=blob:none --sparse https://github.com/github/advisory-database DB
  git -C DB sparse-checkout set advisories/github-reviewed
  python3 -I scripts/advisory-scan.py DB gateway/package-lock.json path/Cargo.lock path/bom.json name==1.2.3 Go:module@v1.2.3

A Go library lists its modules in itself: strings lib.so | grep -oE "[a-z0-9.-]+/[^ @]+@v[0-9][^ /]*".
Exit 1 when something matches. What it prints may name a weakness that is not repaired yet, and the logs of this
repository are public: run it locally, not in a workflow.
"""
import json
import re
import sys
import tomllib
from pathlib import Path

QUALIFIERS = {"alpha": -5, "a": -5, "beta": -4, "b": -4, "milestone": -3, "m": -3, "rc": -2, "cr": -2, "c": -2,
              "pre": -4, "dev": -6, "snapshot": -1, "": 0, "ga": 0, "final": 0, "release": 0, "jre": 0, "android": 0, "post": 1, "sp": 1}


def order(version):
    """Numbers compare as numbers, a pre-release before its release; enough for semver, Maven and PEP 440."""
    parts = []
    for part in re.findall(r"\d+|[a-z]+", str(version).lower().split("+")[0].lstrip("v")):
        parts.append((0, int(part)) if part.isdigit() else (QUALIFIERS.get(part, -1), 0))
    while parts and parts[-1] == (0, 0):
        parts.pop()
    return parts


def compare(left, right):
    a, b = order(left), order(right)
    for index in range(max(len(a), len(b))):
        x = a[index] if index < len(a) else (0, 0)
        y = b[index] if index < len(b) else (0, 0)
        if x != y:
            return -1 if x < y else 1
    return 0


def packages(source):
    if source.startswith("Go:"):
        name, version = source[3:].rsplit("@", 1)
        return [("Go", name, version)]
    if "==" in source:
        name, version = source.split("==", 1)
        return [("PyPI", re.sub(r"[-_.]+", "-", name).lower(), version)]
    path = Path(source)
    if path.name == "Cargo.lock":
        return [("crates.io", row["name"], row["version"]) for row in tomllib.loads(path.read_text())["package"] if "source" in row]
    data = json.loads(path.read_text())
    if "lockfileVersion" in data:
        return [("npm", row.get("name") or key.rsplit("node_modules/", 1)[1], row["version"])
                for key, row in data["packages"].items() if key and "version" in row]
    found, types = [], {"maven": "Maven", "golang": "Go", "cargo": "crates.io", "npm": "npm", "pypi": "PyPI"}
    for row in data.get("components", []):
        match = re.match(r"pkg:(maven|golang|cargo|npm|pypi)/", row.get("purl", ""))
        if match:
            name = f"{row['group']}:{row['name']}" if match[1] == "maven" else row["name"]
            found.append((types[match[1]], name, row["version"]))
    return found


def affected(version, entry):
    if version in entry.get("versions", []):
        return True
    limit = str(entry.get("database_specific", {}).get("last_known_affected_version_range", ""))
    for span in entry.get("ranges", []):
        inside = False
        for event in span.get("events", []):
            if "introduced" in event:
                inside = inside or event["introduced"] == "0" or compare(version, event["introduced"]) >= 0
            elif "fixed" in event and compare(version, event["fixed"]) >= 0:
                inside = False
            elif "last_affected" in event and compare(version, event["last_affected"]) > 0:
                inside = False
        last = re.match(r"(<=?)\s*(.+)", limit)
        if inside and last:
            order_ = compare(version, last[2])
            inside = order_ < 0 or (order_ == 0 and last[1] == "<=")
        if inside:
            return True
    return False


def scan(database, sources):
    wanted = {}
    for source in sources:
        for ecosystem, name, version in packages(source):
            wanted.setdefault((ecosystem, name), {}).setdefault(version, set()).add(source)
    names, matches, read = {name for _, name in wanted}, [], 0
    for path in sorted(Path(database).rglob("GHSA-*.json")):
        read += 1
        text = path.read_text()
        row = json.loads(text)
        if row.get("withdrawn"):
            continue
        for entry in row.get("affected", []):
            name, ecosystem = entry["package"]["name"], entry["package"]["ecosystem"]
            if name not in names:
                continue
            for version, where in wanted.get((ecosystem, name), {}).items():
                if affected(version, entry):
                    fixed = [event["fixed"] for span in entry.get("ranges", []) for event in span["events"] if "fixed" in event]
                    matches.append((row.get("database_specific", {}).get("severity", "?"), row["id"], (row.get("aliases") or ["-"])[0], ecosystem,
                                    name, version, ",".join(fixed) or "-", row.get("summary", ""), " ".join(sorted(where))))
    return sum(len(versions) for versions in wanted.values()), read, sorted(set(matches))


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    count, read, matches = scan(sys.argv[1], sys.argv[2:])
    if not read:
        sys.exit("No advisories found in " + sys.argv[1])
    for match in matches:
        print("\t".join(match))
    print(f"{count} locked versions, {read} advisories, {len(matches)} matches")
    sys.exit(1 if matches else 0)


if __name__ == "__main__":
    main()
