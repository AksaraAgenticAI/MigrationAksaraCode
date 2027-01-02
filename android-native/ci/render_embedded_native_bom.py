#!/usr/bin/env python3
"""CycloneDX inventory of the Go and Rust modules compiled into Warden's and the Editor's native libraries.

They are inside .so files, so neither the Gradle plugin nor the tokenizer's Cargo inventory can see them.
Usage: render_embedded_native_bom.py <embedded-native.tsv> <Concat Cargo.lock> <output.json>
"""
import csv, json, pathlib, sys, tomllib


def components(rows):
    found = []
    # The committed list repeats a crate as its tree listed it; an inventory names it once.
    for row in {(r["inside"], r["module"], r["version"]): r for r in rows}.values():
        kind = "golang" if "(Go)" in row["inside"] else "cargo"
        found.append({"type": "library", "name": row["module"], "version": row["version"],
                      "purl": f"pkg:{kind}/{row['module']}@{row['version']}",
                      "bom-ref": f"pkg:{kind}/{row['module']}@{row['version']}",
                      "licenses": [{"license": {"name": row["licence"]}}],
                      "properties": [{"name": "aksara:inside", "value": row["inside"]}],
                      "externalReferences": [{"type": "vcs", "url": row["source"].removesuffix(" (*)")}]})
    return found


def stale(rows, lock):
    """Crates the committed list names that the Editor's lock no longer has."""
    locked = {(p["name"], p["version"]) for p in tomllib.loads(lock)["package"]}
    return sorted((r["module"], r["version"]) for r in rows if "(Rust)" in r["inside"] and (r["module"], r["version"]) not in locked)


def main(tsv, lock, output):
    with open(tsv, newline="", encoding="utf-8") as source:
        rows = list(csv.DictReader(source, delimiter="\t"))
    old = stale(rows, pathlib.Path(lock).read_text(encoding="utf-8"))
    if not rows or old:
        sys.exit("embedded-native.tsv does not match the Editor's lock file: " + ", ".join("@".join(x) for x in old[:10]))
    target = pathlib.Path(output)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps({"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1, "components": components(rows)}, indent=1) + "\n")
    print(f"{len(components(rows))} embedded native modules")


if __name__ == "__main__":
    main(*sys.argv[1:])
