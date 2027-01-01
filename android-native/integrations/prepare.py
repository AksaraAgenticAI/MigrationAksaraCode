#!/usr/bin/env python3
"""Checks out each integrated upstream at its pinned commit and applies the Aksara changes.

A Git commit ID addresses the whole tree, so a successful checkout is also the integrity check.
Everything that differs from upstream is in this folder: `removed.txt` drops files, `patches/`
edits them, `overlay/` replaces them, `files` in upstreams.json adds data by URL and SHA-256, and the mechanical rewrites below adapt names. `checkouts/` is generated.
"""
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import time
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
CHECKOUTS = HERE / "checkouts"


def git(*args, cwd=None):
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout.strip()


def fetch(root, repository, commit):
    """The commit ID decides what is accepted, so asking again after a failed connection is safe."""
    for attempt in range(4):
        try:
            return git("fetch", "-q", "--depth", "1", repository, commit, cwd=root)
        except subprocess.CalledProcessError:
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)


def recipe(name, spec):
    digest = hashlib.sha256(json.dumps(spec, sort_keys=True).encode())
    digest.update(pathlib.Path(__file__).read_bytes())
    for file in sorted(p for p in (HERE / name).rglob("*") if p.is_file()):
        digest.update(str(file.relative_to(HERE)).encode())
        digest.update(file.read_bytes())
    return digest.hexdigest()


def add_files(root, spec):
    """Data from another project, at an address that names its commit. Only the pinned bytes are accepted."""
    for path, source in spec.get("files", {}).items():
        for attempt in range(4):
            try:
                with urllib.request.urlopen(source["url"], timeout=60) as response:
                    data = response.read()
                break
            except OSError as failure:
                if attempt == 3:
                    raise SystemExit(f"{source['url']}: {failure}")
                time.sleep(2 ** attempt)
        if hashlib.sha256(data).hexdigest() != source["sha256"]:
            raise SystemExit(f"{source['url']}: not the pinned file")
        (root / path).parent.mkdir(parents=True, exist_ok=True)
        (root / path).write_bytes(data)


def adapt_gradle(root, spec):
    """Upstream build files keep their own version catalog and module paths, under unique names."""
    for module in spec["modules"]:
        file = root / module.replace(":", "/") / "build.gradle.kts"
        text = file.read_text()
        if "catalog" in spec:
            text = re.sub(r"(?<![\w.])libs\.", spec["catalog"] + ".", text)
        if "gradleRoot" in spec:
            text = re.sub(r'project\((path = )?":', lambda m: f'project({m[1] or ""}"{spec["gradleRoot"]}:', text)
        file.write_text(text)


# The resource kinds that upstream code only reaches as @kind/name or R.kind.name.
PREFIXED = {
    "string", "plurals", "array", "color", "dimen", "bool", "integer", "fraction", "drawable",
    "mipmap", "font", "raw", "xml", "anim", "animator", "interpolator", "menu", "transition",
}
VALUE_TAGS = {"string-array": "array", "integer-array": "array"}
VALUE = re.compile(r'<(string-array|integer-array|item|[a-z]+)\b([^>]*?)\bname="([\w.]+)"([^>]*)')


def value_kind(match):
    tag = match[1]
    if tag == "item":
        kind = re.search(r'\btype="(\w+)"', match[2] + match[4])
        return kind and kind[1]
    return VALUE_TAGS.get(tag, tag)


def prefix_resources(root, spec):
    """One APK has one resource table: a name defined twice would silently pick one definition.

    So every upstream's own names get its prefix, in definitions and in references alike.
    """
    prefix = spec.get("resourcePrefix")
    if not prefix:
        return
    sources = [root / module.replace(":", "/") / "src" for module in spec["modules"]]
    names = {kind: set() for kind in PREFIXED}
    files = []
    for source in sources:
        for file in source.glob("*/res*/*/*"):
            kind = file.parent.name.split("-")[0]
            if kind == "values" and file.suffix == ".xml":
                for match in VALUE.finditer(file.read_text()):
                    if value_kind(match) in PREFIXED:
                        names[value_kind(match)].add(match[3].replace(".", "_"))
            elif kind in PREFIXED:
                names[kind].add(file.name.split(".")[0])
                files.append(file)
    generated = set(spec.get("generatedResources", []))
    keep = set(spec.get("keepResources", []))

    def renamed(kind, name):
        plain = name.replace(".", "_")
        known = plain in names.get(kind, ()) or kind in generated
        return prefix + name if known and f"{kind}/{name}" not in keep and not name.startswith(prefix) else name

    def definition(match):
        kind = value_kind(match)
        name = renamed(kind, match[3]) if kind in PREFIXED else match[3]
        return f'<{match[1]}{match[2]}name="{name}"{match[4]}'

    kinds = "|".join(sorted(PREFIXED))
    reference = re.compile(rf"@(\+?)({kinds})/([\w.]+)")
    code = re.compile(rf"(?<!android\.)\b(\w*R\s*\.\s*)({kinds})(\s*\.\s*)(\w+)")
    for source in sources:
        # Compose Multiplatform resources live in their own package and need no prefix.
        for file in [p for p in source.rglob("*") if p.is_file() and p.suffix in (".xml", ".kt", ".java") and "composeResources" not in p.parts]:
            text = original = file.read_text()
            if file.suffix == ".xml":
                text = reference.sub(lambda m: f"@{m[1]}{m[2]}/{renamed(m[2], m[3])}", text)
                if file.parent.name.startswith("values"):
                    text = VALUE.sub(definition, text)
            else:
                text = code.sub(lambda m: f"{m[1]}{m[2]}{m[3]}{renamed(m[2], m[4])}", text)
            if text != original:
                file.write_text(text)
    for file in files:
        kind, name = file.parent.name.split("-")[0], file.name.split(".")[0]
        file.rename(file.with_name(renamed(kind, name) + file.name[len(name):]))


def rename_packages(root, spec):
    """Moves an upstream to another package: its own copy of a library, or Aksara's replacement of one."""
    for old, new in spec.get("renamePackages", {}).items():
        name = re.compile(rf"\b{re.escape(old)}\b")
        for module in spec["modules"]:
            for file in (root / module.replace(":", "/") / "src").rglob("*"):
                if file.suffix not in (".kt", ".java") or not file.is_file():
                    continue
                text = file.read_text()
                changed = name.sub(new, text)
                if changed != text:
                    file.write_text(changed)


def rebrand(root, spec):
    """An upstream that reserves its name gets another one in the text people read.

    Text about the upstream project itself (license, donations, privacy policy) keeps the name.
    """
    rule = spec.get("rebrand")
    if not rule:
        return
    keep = set(rule.get("keepNames", []))
    word = re.compile(rf"(?<![\w./]){re.escape(rule['from'])}(?![\w./]*\w*Extractor)")
    entry = re.compile(r'(<(?:string|item)\b[^>]*>)(.*?)(</(?:string|item)>)', re.S)

    def replace(match):
        name = re.search(r'name="([^"]+)"', match[1])
        if name and name[1] in keep:
            return match[0]
        return match[1] + word.sub(rule["to"], match[2]) + match[3]

    for module in spec["modules"]:
        for file in (root / module.replace(":", "/") / "src").rglob("values*/*.xml"):
            text = file.read_text()
            changed = entry.sub(replace, text)
            if changed != text:
                file.write_text(changed)


def prepare(name, spec):
    root = CHECKOUTS / name
    marker = CHECKOUTS / f"{name}.recipe"
    wanted = recipe(name, spec)
    if marker.is_file() and marker.read_text() == wanted and root.is_dir():
        return
    marker.unlink(missing_ok=True)
    if not (root / ".git").is_dir():
        root.mkdir(parents=True, exist_ok=True)
        git("init", "-q", cwd=root)
    commit = spec["commit"]
    try:
        git("cat-file", "-e", f"{commit}^{{tree}}", cwd=root)
    except subprocess.CalledProcessError:
        fetch(root, spec["repository"], commit)
    git("checkout", "-q", "--force", "--detach", commit, cwd=root)
    # Keep build output so that an unchanged native library is not built again.
    git("clean", "-qfd", "-e", "engine-cache", "-e", "build", cwd=root)
    if git("rev-parse", "HEAD", cwd=root) != commit:
        raise SystemExit(f"{name}: checkout does not match the pinned commit")
    removed = HERE / name / "removed.txt"
    if removed.is_file():
        for file in removed.read_text().splitlines():
            (root / file).unlink()
    for patch in sorted((HERE / name / "patches").glob("*.patch")):
        git("apply", "--whitespace=nowarn", str(patch), cwd=root)
    overlay = HERE / name / "overlay"
    if overlay.is_dir():
        shutil.copytree(overlay, root, dirs_exist_ok=True)
    add_files(root, spec)
    rename_packages(root, spec)
    rebrand(root, spec)
    prefix_resources(root, spec)
    adapt_gradle(root, spec)
    marker.write_text(wanted)
    print(f"Prepared {name} at {commit[:12]}")
    return True


NOTIFICATION = re.compile(r"\b(\w*(?:NOTIFICATION|PROGRESS|DONE)_ID|Notification(?:Id|ID)|NoticeId)\s*(?::\s*Int\s*)?=\s*(0x[0-9A-Fa-f]+|\d+)\b")


def check_notifications():
    """All apps notify as one package, where a second app's equal ID replaces the first app's notification."""
    used = {}
    for source in CHECKOUTS.glob("*/**/src/main/**/*"):
        if source.suffix not in (".kt", ".java"):
            continue
        app = source.relative_to(CHECKOUTS).parts[0]
        for name, number in NOTIFICATION.findall(source.read_text(errors="replace")):
            used.setdefault(int(number, 0), {}).setdefault(app, f"{source.name} {name}")
    clashes = {number: apps for number, apps in used.items() if len(apps) > 1}
    if clashes:
        raise SystemExit(f"Notification IDs used by more than one integrated app: {clashes}")
    return used


if __name__ == "__main__":
    upstreams = json.loads((HERE / "upstreams.json").read_text())
    args = [a for a in sys.argv[1:] if a != "--check"]
    if "--check" in sys.argv[1:]:
        # Read-only: verify prepared markers match current recipes. No network,
        # no writes, no checkout mutation.
        stale = [name for name in args or upstreams
                 if not (CHECKOUTS / f"{name}.recipe").is_file()
                 or (CHECKOUTS / f"{name}.recipe").read_text() != recipe(name, upstreams[name])
                 or not (CHECKOUTS / name).is_dir()]
        if stale:
            raise SystemExit(f"checkouts not prepared or stale: {', '.join(stale)}; run: python3 {pathlib.Path(__file__).name}")
        print("All integrated checkouts match their recipes.")
        sys.exit(0)
    CHECKOUTS.mkdir(exist_ok=True)
    changed = False
    for name in args or upstreams:
        try:
            changed = prepare(name, upstreams[name]) or changed
        except subprocess.CalledProcessError as failure:
            raise SystemExit(f"{name}: {' '.join(failure.cmd)}\n{failure.stderr}")
    if changed:
        check_notifications()
