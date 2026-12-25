#!/usr/bin/env python3
"""Give every file of a published release an owner and a licence, or fail.

Reads the inventory of inventory_release_payload.py, the APK's resource names (aapt2 dump
resources), the CycloneDX SBOM with the Gradle cache it was resolved from, the copyright
documents of the Ubuntu packages and license-rules.json. Writes the tables in docs/licenses.
It records what the files and their upstreams say; it is not legal advice.
"""
import argparse, collections, csv, email, io, json, pathlib, re, zipfile

from inventory_release_payload import open_tar

APPLICATIONS = {"mochy": "mochy", "newpipe": "stream", "warden": "warden", "browser": "browser", "concat": "editor"}
RULES = pathlib.Path(__file__).with_name("license-rules.json")


def library_index(components, cache):
    """What each Maven artifact contributes to an APK: resource names and file paths."""
    names, files = collections.defaultdict(set), collections.defaultdict(set)
    for c in components:
        ref = f"{c.get('group', '')}:{c['name']}:{c.get('version', '')}"
        folder = cache / c.get("group", "") / c["name"] / c.get("version", "")
        for path in folder.glob("*/*") if folder.is_dir() else ():
            if path.suffix not in {".aar", ".jar"} or path.stem.endswith("-sources"):
                continue
            with zipfile.ZipFile(path) as z:
                for e in z.namelist():
                    if e.endswith("/"):
                        continue
                    part = e.split("/")
                    if path.suffix == ".jar":
                        if not e.endswith(".class"):
                            files[e].add(ref)
                    elif part[0] == "res" and not part[1].startswith("values"):
                        names[part[1].split("-")[0] + "/" + part[-1].split(".")[0]].add(ref)
                    elif e.startswith("jni/arm64"):
                        files["lib/arm64-v8a/" + part[-1]].add(ref)
                    elif part[0] == "assets":
                        files[e].add(ref)
                    elif e == "classes.jar":
                        for k in zipfile.ZipFile(io.BytesIO(z.read(e))).namelist():
                            if not k.endswith((".class", "/")):
                                files[k].add(ref)
    return names, files


def application_index(checkouts):
    """Resources of the applications built from open source, which keep some names without a prefix."""
    names = collections.defaultdict(set)
    for folder, component in APPLICATIONS.items():
        for path in (checkouts / folder).rglob("res/*/*"):
            if "build" not in path.relative_to(checkouts).parts:
                names[path.parent.name.split("-")[0] + "/" + path.name.split(".")[0]].add(component)
    return names


def resource_names(dump):
    names, current = collections.defaultdict(set), None
    for line in dump.read_text(errors="replace").splitlines():
        if m := re.match(r"\s+resource 0x\w+ (\S+)", line):
            current = m[1]
        elif m := re.search(r"\(file\) (\S+)", line):
            # A part of an animated drawable is named after its owner: $owner__1.
            names[m[1]].add(re.sub(r"/\$(.+?)__\d+$", r"/\1", current))
    return names


def licence(component, overrides):
    ref = f"{component.get('group', '')}:{component['name']}"
    for pattern, value in overrides.items():
        if re.fullmatch(pattern, ref):
            return value
    found = {x.get("expression") or x["license"].get("id") or x["license"].get("name", "") for x in component.get("licenses", [])}
    return " AND ".join(sorted(found))


def owner(path, rules):
    return next((r["component"] for r in rules if re.search(r["path"], path)), None)


TEXTS = (("AGPL-3.0", "affero general public license"), ("LGPL-3.0", "lesser general public license version 3"),
         ("GPL-3.0", "general public license version 3"), ("MPL-2.0", "mozilla public license"), ("Apache-2.0", "apache license"),
         ("ISC", "permission to use, copy, modify"), ("MIT", "permission is hereby granted, free of charge"),
         ("BSD-3-Clause", "names of its contributors"), ("BSD-2-Clause", "redistributions in binary form"))


def recognise(text):
    """The licence a text is, for packages that ship one without naming it."""
    flat = " ".join(text.lower().split())
    return next((name for name, phrase in TEXTS if phrase in flat), "")


def python_licence(meta):
    stated = meta.get("License-Expression") or ""
    short = (meta.get("License") or "").strip().splitlines()
    if not stated and len(short) == 1 and len(short[0]) < 80 and short[0] not in {"UNKNOWN", "Dual License"}:
        stated = short[0]
    classes = [c.split("::")[-1].strip() for c in meta.get_all("Classifier", []) if c.startswith("License ::")]
    return stated or " OR ".join(sorted(set(classes) - {"OSI Approved"})) or recognise(meta.get("License") or "")


def bundled_packages(archive, overrides):
    """Python and Node packages in the archive that no Ubuntu package owns."""
    found, texts = {}, {}
    with open_tar(archive) as tar:
        for m in tar:
            path = m.name.removeprefix("./").lstrip("/")
            if not m.isfile() or m.size > 2_000_000 or not path.startswith(("opt/", "usr/local/")):
                continue
            folder = re.match(r"(.*\.dist-info)/", path)
            if folder and path.endswith("/METADATA"):
                meta = email.message_from_bytes(tar.extractfile(m).read())
                found[folder[1]] = ["Python", meta["Name"], meta["Version"], python_licence(meta)]
            elif folder and re.search(r"/(licen[sc]e|copying)[^/]*$", path, re.I):
                texts.setdefault(folder[1], tar.extractfile(m).read().decode("utf-8", "replace"))
            elif path.endswith("/package.json") and "node_modules/" in path:
                try:
                    j = json.loads(tar.extractfile(m).read())
                except ValueError:
                    continue
                if j.get("name") and j.get("version"):
                    value = j.get("license") or j.get("licenses") or ""
                    value = value if isinstance(value, str) else " OR ".join(x["type"] if isinstance(x, dict) else x for x in (value if isinstance(value, list) else [value]))
                    found[path] = ["Node.js", j["name"], j["version"], value]
    for place, row in found.items():
        row[3] = overrides.get(row[1]) or row[3] or recognise(texts.get(place, "")) or "NOASSERTION"
    return sorted({tuple(r) for r in found.values()})


def debian_labels(text):
    return sorted({m.strip() for m in re.findall(r"^License:[ \t]*([^\r\n]+)", text, re.M) if m.strip()})


def write(path, head, rows):
    with path.open("w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n")
        w.writerow(head)
        w.writerows(rows)


def main():
    ap = argparse.ArgumentParser()
    for name in ("inventory", "resources", "sbom", "cache", "checkouts", "copyright", "archive", "output"):
        ap.add_argument("--" + name, type=pathlib.Path, required=True)
    a = ap.parse_args()
    rules = json.loads(RULES.read_text(encoding="utf-8"))
    known = rules["components"]
    inventory = json.loads(a.inventory.read_text(encoding="utf-8"))
    sbom = json.loads(a.sbom.read_text(encoding="utf-8"))["components"]
    names, files = library_index(sbom, a.cache)
    resources, applications = resource_names(a.resources), application_index(a.checkouts)
    count, size, unknown = collections.Counter(), collections.Counter(), []
    for row in inventory["files"]:
        path, apk = row["path"], "rootfs" not in row["origin"]
        place = "APK" if apk else "Ubuntu"
        if apk:
            name = sorted(resources.get(path, ()))
            key = owner("res:" + name[0] if name else path, rules["apk"])
            if key is None and (any(names.get(n) for n in name) or files.get(path)):
                key = "libraries"
            if key is None:
                key = next((min(applications[n]) for n in name if n in applications), None)
        else:
            key = "ubuntu-packages" if row.get("dpkg_owners") else owner(path, rules["workstation"])
        if key is None:
            unknown.append(path + (" = " + name[0] if apk and name else ""))
            continue
        count[place, key] += 1
        size[place, key] += row["bytes"]
    if unknown:
        raise SystemExit(f"{len(unknown)} files have no owner in {RULES.name}:\n" + "\n".join(unknown[:60]))
    if unused := sorted(set(known) - {k for _, k in count}):
        raise SystemExit("No file belongs to: " + ", ".join(unused))
    a.output.mkdir(parents=True, exist_ok=True)
    write(a.output / "components.tsv", ["place", "component", "version", "licence", "files", "bytes", "source", "note"],
          [[p, known[k]["name"], known[k].get("version", ""), known[k]["licence"], count[p, k], size[p, k], known[k]["source"], known[k].get("note", "")]
           for p, k in sorted(count, key=lambda x: (x[0], known[x[1]]["name"].lower()))])
    libraries = [[f"{c['group']}:{c['name']}", c["version"], licence(c, rules["library_overrides"])] for c in sbom if not c.get("group", "").startswith("AksaraNative")]
    if missing := [r[0] for r in libraries if not r[2]]:
        raise SystemExit("Libraries without a licence: " + ", ".join(missing))
    write(a.output / "android-libraries.tsv", ["library", "version", "licence"], sorted(libraries))
    sources = {}
    for p in inventory["rootfs_packages"]:
        m = re.fullmatch(r"(\S+?)(?:\s+\((\S+)\))?", p["Source"] or p["Package"])
        s = sources.setdefault((m[1], m[2] or p["Version"]), (set(), set()))
        s[0].add(p["Package"])
        labels = debian_labels((a.copyright / (p["copyright_evidence"]["sha256"] + ".txt")).read_text(errors="replace"))
        s[1].update(labels or ["see /usr/share/doc/" + p["Package"] + "/copyright"])
    write(a.output / "ubuntu-packages.tsv", ["source_package", "version", "packages", "licences", "source"],
          [[n, v, " ".join(sorted(b)), "; ".join(sorted(l)), f"https://launchpad.net/ubuntu/+source/{n}/{v}"] for (n, v), (b, l) in sorted(sources.items())])
    packages = bundled_packages(a.archive, rules["package_overrides"])
    write(a.output / "workstation-packages.tsv", ["kind", "package", "version", "licence"], packages)
    print(json.dumps({"files": len(inventory["files"]), "without_owner": 0, "components": len(known),
                      "android_libraries": len(libraries), "ubuntu_source_packages": len(sources), "bundled_packages": len(packages)}))


if __name__ == "__main__":
    main()
