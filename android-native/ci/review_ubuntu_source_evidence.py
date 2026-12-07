#!/usr/bin/env python3
"""Triage exact Ubuntu copyright/source evidence. Never asserts legal clearance."""
import argparse
import collections
import hashlib
import json
import pathlib
import re

SHA = re.compile(r"[0-9a-f]{64}")
PACKAGE = re.compile(r"[a-z0-9][a-z0-9+.-]*")
VERSION = re.compile(r"[0-9A-Za-z.+:~\-]+")
DEP5 = re.compile(r"^Format:\s*https?://(?:www\.)?debian\.org/doc/packaging-manuals/copyright-format/1\.0/?\s*$", re.I)
COPYLEFT = re.compile(r"\b(?:A?GPL|LGPL|MPL|CDDL|EPL|CPL|OSL|EUPL)(?:v?[- .]?\d[.\d]*)?\b|\b(?:GNU (?:Affero |Lesser |Library )?General Public License|Mozilla Public License|Common Development and Distribution License|Eclipse Public License)\b", re.I)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def notice(path, expected):
    if not SHA.fullmatch(expected) or path.is_symlink() or not path.is_file():
        raise ValueError("Invalid or missing copyright evidence: " + expected)
    raw = path.read_bytes()
    if digest(raw) != expected:
        raise ValueError("Copyright digest mismatch: " + expected)
    text = raw.decode("utf-8", errors="replace")
    lines = text.splitlines()
    labels = sorted(set(m.group(1).strip() for m in re.finditer(r"^License:[ \t]*([^\r\n]+)", text, re.M | re.I) if m.group(1).strip()))
    return {"sha256": expected, "dep5": bool(lines and DEP5.fullmatch(lines[0])),
            "declared_license_labels": labels, "copyleft_text_signal": bool(COPYLEFT.search(text))}


def paragraphs(lines):
    row = {}
    key = None
    for line in lines:
        line = line.rstrip("\r\n")
        if not line:
            if row:
                yield row
                row, key = {}, None
        elif line[0] in " \t" and key is not None:
            row[key] += "\n" + line.strip()
        elif ":" in line:
            key, value = line.split(":", 1)
            if key in row:
                raise ValueError("Duplicate Sources field: " + key)
            row[key] = value.strip()
        else:
            raise ValueError("Malformed Sources record")
    if row:
        yield row


def read_indexes(paths, wanted):
    matches = collections.defaultdict(list)
    receipts = []
    for path in paths:
        with path.open("rb") as f:
            receipts.append({"file": path.name, "sha256": hashlib.file_digest(f, "sha256").hexdigest()})
        with path.open(encoding="utf-8") as f:
            for row in paragraphs(f):
                key = (row.get("Package"), row.get("Version"))
                if key not in wanted:
                    continue
                directory = pathlib.PurePosixPath(row.get("Directory", ""))
                if directory.is_absolute() or ".." in directory.parts or not directory.parts or directory.parts[0] != "pool":
                    raise ValueError("Unsafe source directory: " + str(directory))
                files = []
                for line in row.get("Checksums-Sha256", "").splitlines():
                    if not line:
                        continue
                    sha, size, filename = line.split()
                    if not SHA.fullmatch(sha) or not size.isdigit() or int(size) <= 0 or pathlib.PurePosixPath(filename).name != filename or filename in {".", ".."}:
                        raise ValueError("Invalid source checksum record")
                    files.append({"path": str(directory / filename), "sha256": sha, "bytes": int(size)})
                if not any(x["path"].endswith(".dsc") for x in files) or len(files) < 2 or len({x["path"] for x in files}) != len(files):
                    raise ValueError("Incomplete or duplicate source file receipt: " + str(key))
                receipt = {"index": path.name, "files": sorted(files, key=lambda x: x["path"])}
                if receipt not in matches[key]:
                    matches[key].append(receipt)
    return matches, receipts


def review(evidence, indexes=()):
    source = json.loads((evidence / "ubuntu-corresponding-source-review.json").read_text())
    commit = source["source_commit"]
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Invalid evidence source commit")
    groups = source["source_packages"]
    keys = [(g["source_package"], g["source_version"]) for g in groups]
    if not keys or len(keys) != len(set(keys)) or any(not PACKAGE.fullmatch(n) or not VERSION.fullmatch(v) for n, v in keys):
        raise ValueError("Invalid or duplicate source groups")
    matches, receipts = read_indexes(indexes, set(keys))
    docs = {}
    for path in sorted((evidence / "rootfs-copyright").glob("*.txt")):
        sha = path.stem
        docs[sha] = notice(path, sha)
    referenced = set()
    rows = []
    binaries = set()
    for group in groups:
        key = (group["source_package"], group["source_version"])
        hashes = group["copyright_sha256"]
        for binary in group["binaries"]:
            bkey = (binary["package"], binary["architecture"])
            if bkey in binaries:
                raise ValueError("Duplicate installed binary package: " + str(bkey))
            binaries.add(bkey)
        for sha in hashes:
            if not SHA.fullmatch(sha):
                raise ValueError("Invalid copyright digest")
            if sha not in docs:
                raise ValueError("Missing referenced copyright evidence: " + sha)
            referenced.add(sha)
        observations = [docs[sha] for sha in hashes]
        signals = any(o["copyleft_text_signal"] for o in observations)
        legacy = not observations or any(not o["dep5"] or not o["declared_license_labels"] for o in observations)
        modified = bool(group.get("requires_separate_modified_binary_review"))
        priority = "MODIFIED_BINARY" if modified else "COPYLEFT_SIGNAL" if signals else "MANUAL_NOTICE" if legacy else "NOTICE_REVIEW"
        observed = matches.get(key, [])
        distinct_file_sets = {json.dumps(entry["files"], sort_keys=True) for entry in observed}
        rows.append({"source_package": key[0], "source_version": key[1], "binaries": group["binaries"],
                     "copyright_sha256": hashes, "review_priority": priority,
                     "copyleft_text_signal": signals, "non_dep5_or_missing_labels": legacy,
                     "source_index_status": "CONFLICTING_INDEX_ENTRIES" if len(distinct_file_sets) > 1 else "EXACT_ENTRY_OBSERVED" if observed else "NOT_FOUND_IN_SUPPLIED_INDEXES" if indexes else "NOT_CHECKED",
                     "source_index_entries": observed, "source_bytes_verified": False,
                     "modified_binary_correspondence_verified": False if modified else None,
                     "license_clearance": "NOT_ASSERTED"})
    return {"schema": "aksara.ubuntu-source-evidence-review.v1", "source_commit": commit,
            "summary": {"source_groups": len(rows), "binary_packages": len(binaries), "copyright_documents": len(docs),
                        "groups_without_copyright": sum(not r["copyright_sha256"] for r in rows),
                        "unreferenced_copyright_documents": len(set(docs) - referenced),
                        "priorities": dict(collections.Counter(r["review_priority"] for r in rows)),
                        "source_index_status": dict(collections.Counter(r["source_index_status"] for r in rows))},
            "unreferenced_copyright_sha256": sorted(set(docs) - referenced),
            "index_receipts": receipts, "documents": [docs[k] for k in sorted(docs)], "source_groups": rows,
            "license_clearance": "NOT_ASSERTED",
            "limitations": "Text signals and declared labels are triage, not legal interpretation. Index entries are metadata, not downloaded source verification or proof of modified binary correspondence."}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--evidence", type=pathlib.Path, required=True)
    parser.add_argument("--sources-index", type=pathlib.Path, action="append", default=[])
    parser.add_argument("--output", type=pathlib.Path, required=True)
    args = parser.parse_args()
    result = review(args.evidence, args.sources_index)
    args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(result["summary"], sort_keys=True))


if __name__ == "__main__":
    main()
