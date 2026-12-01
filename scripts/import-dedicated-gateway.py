#!/usr/bin/env python3
"""One-time, reviewable gateway source extraction. Never used during deployment."""
import argparse
import hashlib
import json
import pathlib
import re
import shutil
import subprocess

SOURCE = "88051344101c9d13e0dd9943aaaebb62d679e30d"
FUNCTIONS = "netlify/functions/"
ENTRY = [
    "aksara-native-chat.js", "aksara-native-stream.mjs",
    "bilik-antara-live-token.js", "aksara-large-upload.js",
    "studio-image.mjs", "studio-enhance.mjs",
]
TESTS = [
    "tests/aksara-native-gateway.test.cjs",
    "tests/aksara-native-external-skills.test.cjs",
    "tests/aksara-native-nvidia.test.cjs",
    "tests/aksara-adaptive-mesh.test.cjs",
    "tests/aksara-mesh-shared-brain.test.cjs",
    "tests/aksara-large-upload.test.cjs",
]
FORBIDDEN = {FUNCTIONS + "bilik-antara.js", FUNCTIONS + "bilik-antara-stream.mjs"}
IMPORTS = re.compile(r"""(?:\brequire\s*\(\s*|\bimport\s*\(\s*|\bfrom\s+|\bimport\s+)[\"'](\.[^\"'\n]+)[\"']""")
ENV = re.compile(r"\bprocess\.env\.([A-Z][A-Z0-9_]*)\b")

def main():
    p = argparse.ArgumentParser()
    p.add_argument("source", type=pathlib.Path, help="Local checkout of pinned gateway commit")
    p.add_argument("destination", type=pathlib.Path, help="New directory; must not exist")
    args = p.parse_args()
    root, dest = args.source.resolve(), args.destination.resolve()
    commit = subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"], text=True).strip()
    if commit != SOURCE:
        raise SystemExit("Wrong source commit: " + commit)
    if subprocess.check_output(["git", "-C", str(root), "status", "--porcelain"], text=True).strip():
        raise SystemExit("Source checkout must be clean")
    if dest.exists() or dest == root or root in dest.parents:
        raise SystemExit("Destination must be a new directory outside source checkout")
    tracked = set(subprocess.check_output(["git", "-C", str(root), "ls-files", "-z"], text=True).split("\0"))
    queue = [FUNCTIONS + x for x in ENTRY] + TESTS + ["package.json", "package-lock.json"]
    files, env, edges = {}, set(), {}
    while queue:
        rel = queue.pop()
        if rel in files:
            continue
        if rel in FORBIDDEN:
            raise SystemExit("Unexpected Web Brain dependency: " + rel)
        if rel not in tracked:
            raise SystemExit("Missing tracked source: " + rel)
        path = root / rel
        if not path.is_file() or path.is_symlink() or root not in path.resolve().parents:
            raise SystemExit("Unsafe source path: " + rel)
        data = path.read_bytes()
        files[rel] = hashlib.sha256(data).hexdigest()
        if path.suffix not in {".js", ".mjs", ".cjs"}:
            continue
        code = data.decode("utf-8")
        env.update(ENV.findall(code))
        edges[rel] = []
        for spec in IMPORTS.findall(code):
            base = (path.parent / spec).resolve()
            candidates = [base, pathlib.Path(str(base)+".js"), pathlib.Path(str(base)+".mjs"),
                          pathlib.Path(str(base)+".cjs"), pathlib.Path(str(base)+".json"), base/"index.js"]
            found = next((x.relative_to(root).as_posix() for x in candidates
                          if root in x.parents and x.is_file() and x.relative_to(root).as_posix() in tracked), None)
            if not found:
                raise SystemExit("Unresolved relative import: " + rel + " -> " + spec)
            edges[rel].append(found)
            queue.append(found)
    dest.mkdir(parents=True)
    for rel in sorted(files):
        out = dest / rel
        out.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / rel, out)
    # Keep source-relative paths intact for tests and private helper modules.
    # Only explicit adapter entrypoints are exposed to Netlify.
    public_functions = dest / "entrypoints"
    public_functions.mkdir()
    for name in ENTRY:
        target = public_functions / name
        spec = "../netlify/functions/" + name
        if name.endswith(".mjs"):
            wrapper = 'export {default} from "' + spec + '";\n'
            if name == "aksara-native-stream.mjs":
                wrapper = 'import stream from "' + spec + '";\nexport {config} from "' + spec + '";\nexport default request => stream(request);\n'
        else:
            wrapper = 'module.exports = require("' + spec + '");\n'
        target.write_text(wrapper, encoding="utf-8")
    package = json.loads((dest / "package.json").read_text(encoding="utf-8"))
    package["scripts"] = {"test": "node --test " + " ".join(TESTS)}
    (dest / "package.json").write_text(json.dumps(package, indent=2)+"\n", encoding="utf-8")
    (dest / "public").mkdir()
    (dest / "public/index.html").write_text("<!doctype html><title>Aksara Dedicated Gateway</title>", encoding="utf-8")
    (dest / "netlify.toml").write_text(
        '[build]\n  publish = "public"\n  command = "npm ci --omit=dev"\n'
        '[functions]\n  directory = "entrypoints"\n  node_bundler = "esbuild"\n'
        '  external_node_modules = ["@netlify/blobs"]\n', encoding="utf-8")
    (dest / "migration-manifest.json").write_text(json.dumps({
        "source_commit": SOURCE, "entrypoints": ENTRY, "tests": TESTS,
        "files_sha256": files, "static_relative_imports": edges,
        "environment_variable_names_only": sorted(env),
        "review_required": ["dynamic imports and file reads", "all Android endpoint callers",
                            "deploy only intended functions", "CORS and origin assumptions",
                            "Netlify Blobs, quotas and server-side environment settings",
                            "run tests and synthetic live acceptance before changing Android origin"]
    }, indent=2)+"\n", encoding="utf-8")
    print("Extracted", len(files), "tracked files into", dest)
    print("Candidate only: inspect manifest, dynamic dependencies and CI before deployment.")

if __name__ == "__main__":
    main()
