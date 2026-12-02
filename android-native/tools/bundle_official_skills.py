#!/usr/bin/env python3
"""Build-time, not device-time, collection of pinned official Agent Skills.
No upstream script is executed. An ambiguous license is recorded for review,
not silently treated as permission. This is a conservative license screen,
not a substitute for review of third-party rights, NOTICE files or trademarks.
"""
import argparse
import hashlib
import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
LICENSE_RE = re.compile(r"^(license|licence|copying)(?:\.[a-z0-9]+)?$", re.I)
NOTICE_RE = re.compile(r"^(notices?|copyright|third[-_ ]party[-_ ]notices?)(?:\.[a-z0-9]+)?$", re.I)

def git(root, *args):
    return subprocess.check_output(["git", "-c", "core.hooksPath=/dev/null", "-C", str(root), *args])

def read_text(path):
    return path.read_text(encoding="utf-8")

def license_kind(text):
    s = " ".join(text.lower().split())
    if "apache license" in s and "version 2.0" in s and "terms and conditions for use, reproduction, and distribution" in s:
        if all(part in s for part in ("grant of copyright license", "grant of patent license", "you may reproduce and distribute copies", "disclaimer of warranty", "limitation of liability", "end of terms and conditions")):
            return "Apache-2.0"
    if "permission is hereby granted, free of charge" in s and "the above copyright notice and this permission notice" in s and "the software is provided" in s and "copyright" in s:
        return "MIT"
    return None

def license_files(folder):
    return sorted(p for p in folder.iterdir() if p.is_file() and not p.is_symlink() and LICENSE_RE.match(p.name))

def governing_license(root, folder):
    here = folder
    while True:
        candidates = license_files(here)
        if candidates:
            kinds = [license_kind(read_text(p)) for p in candidates]
            if len(set(kinds)) == 1 and kinds[0]:
                return kinds[0], candidates
            return None, candidates
        if here == root:
            return None, []
        here = here.parent

def frontmatter(text, key):
    if not text.startswith("---"):
        return ""
    parts = text.splitlines()
    for line in parts[1:]:
        if line.strip() == "---":
            break
        if line.startswith(key + ":"):
            return line.partition(":")[2].strip().strip("'\"")
    return ""

def declared_license_ok(text, kind):
    declared = frontmatter(text, "license")
    if not declared:
        return True
    return declared.lower() in ({kind.lower(), "mit license"} if kind == "MIT" else {kind.lower()}) or bool(re.fullmatch(
        r"(?:complete terms in |see )?licen[cs]e(?:\.txt|\.md)?\.?", declared, re.I))

def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

def build_source(source, checkout, target, catalog, report):
    root = checkout.resolve()
    repo = source["repository"]
    commit = source["commit"]
    org = source["organization"]
    for skill in sorted(root.rglob("SKILL.md")):
        relative = skill.relative_to(root).as_posix()
        if ".git" in skill.relative_to(root).parts or skill.is_symlink() or not skill.is_file():
            continue
        row = {"organization": org, "repository": repo, "commit": commit, "sourcePath": relative}
        try:
            text = read_text(skill)
            kind, evidence = governing_license(root, skill.parent)
            row["licenseEvidence"] = [p.relative_to(root).as_posix() for p in evidence]
            row["declaredLicense"] = frontmatter(text, "license")
            if not kind or not declared_license_ok(text, kind):
                row["status"] = "license-review-required"
                report.append(row)
                continue
            # Do not flatten same-named skills across publishers or repositories.
            key = hashlib.sha256((repo + ":" + relative).encode()).hexdigest()[:24]
            dest = target / "items" / key
            dest.mkdir(parents=True, exist_ok=False)
            shutil.copyfile(skill, dest / "SKILL.md")
            for i, p in enumerate(evidence):
                shutil.copyfile(p, dest / ("LICENSE-" + str(i) + ".txt"))
            # Preserve governing notices, including notices inherited from ancestors.
            notices = []
            for folder in [skill.parent, *skill.parent.parents]:
                if not folder.is_relative_to(root):
                    break
                notices.extend(p for p in folder.iterdir() if p.is_file() and not p.is_symlink() and NOTICE_RE.match(p.name))
            for i, p in enumerate(sorted(set(notices))):
                shutil.copyfile(p, dest / ("NOTICE-" + str(i) + ".txt"))
            # Preserve text resources only where the local license evidence is clear.
            # Binary resources, unexpected files, symlinks and different licenses remain in the audit.
            # Bundled scripts are inert assets; neither packaging nor the Android reader executes them.
            extra, bundled = [], []
            for p in sorted(skill.parent.rglob("*")):
                if not p.is_file() or p == skill:
                    continue
                rel = p.relative_to(skill.parent)
                upstream = p.relative_to(root).as_posix()
                if p.is_symlink():
                    extra.append(upstream)
                    continue
                if LICENSE_RE.match(p.name) or NOTICE_RE.match(p.name):
                    # Only preserve license/notice files within the skill's resource directories.
                    if len(rel.parts) == 1:
                        shutil.copyfile(p, dest / rel)
                    continue
                if rel.parts[0] not in ("references", "scripts", "assets"):
                    extra.append(upstream)
                    continue
                # A separate nested skill gets its own independently audited entry.
                if any((parent / "SKILL.md").is_file() for parent in p.parents
                       if parent != skill.parent and parent.is_relative_to(skill.parent)):
                    continue
                try:
                    resource = read_text(p)
                    resource_kind, resource_evidence = governing_license(root, p.parent)
                    identifiers = re.findall(r"SPDX-License-Identifier:\s*([^\r\n*]+)", resource, re.I)
                    if (resource_kind != kind or resource_evidence != evidence
                            or "\x00" in resource or any(i.strip().lower() != kind.lower() for i in identifiers)
                            or p.name.startswith(".") or p.suffix.lower() in (".pem", ".key", ".p12", ".pfx")):
                        extra.append(upstream)
                        continue
                    dst = dest / rel
                    dst.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(p, dst)
                    bundled.append(upstream)
                except (UnicodeError, OSError):
                    extra.append(upstream)
            row.update({"status": "instruction-packaged", "license": kind,
                        "additionalFilesPackaged": bundled, "additionalFilesPendingReview": extra})
            catalog.append({"id": key, "organization": org, "repository": repo, "commit": commit,
                            "name": frontmatter(text, "name") or skill.parent.name,
                            "sourcePath": relative, "license": kind,
                            "path": "items/" + key + "/SKILL.md",
                            "bytes": skill.stat().st_size,
                            "sha256": hashlib.sha256(skill.read_bytes()).hexdigest(),
                            "additionalFilesPendingReview": len(extra)})
            report.append(row)
        except (UnicodeError, OSError, ValueError) as exc:
            raise RuntimeError(f"Cannot audit {repo}:{relative}: {exc}") from exc

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--output", required=True, type=Path)
    args = ap.parse_args()
    sources = json.loads((HERE / "official-skills-sources.json").read_text())
    out = args.output.resolve()
    out.parent.mkdir(parents=True, exist_ok=True)
    catalog, report = [], []
    with tempfile.TemporaryDirectory(prefix="official-skills-", dir=out.parent) as staging:
        work = Path(staging)
        target = work / "bundle"
        target.mkdir()
        for idx, source in enumerate(sources):
            repo, commit = source["repository"], source["commit"]
            if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo) or not re.fullmatch(r"[a-f0-9]{40}", commit):
                raise ValueError("Invalid pinned source")
            checkout = work / str(idx)
            checkout.mkdir()
            git(checkout, "init", "-q")
            git(checkout, "fetch", "-q", "--depth=1", "--no-tags", "https://github.com/" + repo + ".git", commit)
            if git(checkout, "rev-parse", "FETCH_HEAD").decode().strip() != commit:
                raise RuntimeError("Pinned commit mismatch: " + repo)
            git(checkout, "-c", "advice.detachedHead=false", "checkout", "-q", "--detach", commit)
            build_source(source, checkout, target, catalog, report)
            shutil.rmtree(checkout)
        if not catalog:
            raise RuntimeError("No redistributable skills identified")
        write_json(target / "registry.json", catalog)
        write_json(target / "audit.json", report)
        if out.exists():
            shutil.rmtree(out)
        shutil.move(str(target), str(out))
    print(f"Candidates={len(report)} packaged instructions={len(catalog)} pending={len(report)-len(catalog)}")
    print(f"Built-in instruction bytes={sum(x['bytes'] for x in catalog)}")

if __name__ == "__main__":
    main()
