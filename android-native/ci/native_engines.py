#!/usr/bin/env python3
"""Build the Editor engine and Sherpa once, then reuse the result until what they are built from changes.

  native_engines.py find NAME            is a trusted build of the current inputs kept? (found=true|false)
  native_engines.py pack NAME DIR...     seal freshly built folders for upload (writes artifact=, folder=)
  native_engines.py fetch NAME... --to D download, verify and unpack into D

The results are workflow artifacts, as the Ubuntu workstation is: the shared 10 GB cache evicts entries within minutes on
a busy day. An artifact name carries a hash of every input, so a changed pin, patch or script never meets an old library.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

NATIVE = Path(__file__).resolve().parents[1]
MANIFEST = "ENGINE.json"
LIMIT = 1_000_000_000
NDK = "29.0.13113456"
ENGINES = ("concat-arm64-v8a", "concat-x86_64", "sherpa")
EVENTS = ("push", "workflow_dispatch")


def digest(path):
    with open(path, "rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def inputs(name, native=NATIVE):
    """Every file and pin that decides the bytes of this engine."""
    if name not in ENGINES:
        raise SystemExit("Unknown engine: " + name)
    if name == "sherpa":
        script = native / "ci/build_sherpa_onnx_android.sh"
        version = re.search(r'^ORT_VERSION="([^"]+)"$', script.read_text(), re.M)[1]
        # The script checks this while building; a reused build must not hide that the application moved on.
        if f"onnxruntime-android:{version}" not in (native / "app/build.gradle.kts").read_text():
            raise SystemExit(f"Sherpa is pinned to ONNX Runtime {version}, which the application does not package")
        return {"ndk": NDK}, [script, *files(native / "engine/speech-local/src/main/cpp")]
    pin = json.loads((native / "integrations/upstreams.json").read_text())["concat"]
    return {"pin": pin, "abi": name.removeprefix("concat-")}, \
        [native / "integrations/prepare.py", *files(native / "integrations/concat")]


def files(folder):
    found = sorted(path for path in folder.rglob("*") if path.is_file() and "__pycache__" not in path.parts)
    if not found:
        raise SystemExit(f"No engine sources in {folder}")
    return found


def key(name, native=NATIVE):
    pins, sources = inputs(name, native)
    state = {"pins": pins, "files": {path.relative_to(native).as_posix(): digest(path) for path in sources}}
    return hashlib.sha256(json.dumps(state, sort_keys=True).encode()).hexdigest()[:32]


def artifact(name, native=NATIVE):
    return f"native-{name}-{key(name, native)}"


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", path], text=True, timeout=60))


def trusted(item, run, on_main, current):
    """A build of this repository, never of a fork. What main signs and ships may only come from main itself."""
    source = item.get("workflow_run") or {}
    if item.get("expired") is not False or not 0 < item.get("size_in_bytes", 0) <= LIMIT:
        return False
    if str(source.get("id")) == current:
        return True
    if not source.get("repository_id") or source["repository_id"] != source.get("head_repository_id"):
        return False
    return not on_main or (source.get("head_branch") == "main" and run().get("event") in EVENTS)


def lookup(name):
    repo = os.environ["GITHUB_REPOSITORY"]
    on_main = os.environ.get("GITHUB_REF") == "refs/heads/main"
    listed = api(f"repos/{repo}/actions/artifacts?per_page=100&name={artifact(name)}").get("artifacts", [])
    for item in sorted(listed, key=lambda entry: entry["id"], reverse=True):
        if item.get("name") == artifact(name) and trusted(
                item, lambda: api(f"repos/{repo}/actions/runs/{item['workflow_run']['id']}"), on_main, os.environ.get("GITHUB_RUN_ID")):
            return item
    return None


def pack(name, folders, target, native=NATIVE):
    target.mkdir(parents=True)
    for folder in folders:
        shutil.copytree(folder, target / folder.name)
    content = {path.relative_to(target).as_posix(): digest(path) for path in files(target)}
    (target / MANIFEST).write_text(json.dumps({"engine": name, "key": key(name, native), "files": content}, indent=1) + "\n")


def unpack(name, archive, target, native=NATIVE):
    """Accept exactly the sealed files. Two parts of one engine may share a file only when it is identical."""
    with zipfile.ZipFile(archive) as source:
        names = [entry.filename for entry in source.infolist() if not entry.is_dir()]
        if sum(entry.file_size for entry in source.infolist()) > LIMIT:
            raise SystemExit(f"{name}: unexpectedly large")
        manifest = json.loads(source.read(MANIFEST))
        if manifest.get("engine") != name or manifest.get("key") != key(name, native):
            raise SystemExit(f"{name}: built from other sources")
        if sorted(names) != sorted([*manifest["files"], MANIFEST]):
            raise SystemExit(f"{name}: files differ from its manifest")
        for path, expected in manifest["files"].items():
            relative = PurePosixPath(path)
            if relative.is_absolute() or ".." in relative.parts:
                raise SystemExit(f"{name}: unsafe path {path}")
            data = source.read(path)
            if hashlib.sha256(data).hexdigest() != expected:
                raise SystemExit(f"{name}: {path} does not match its checksum")
            output = target / path
            if output.exists() and digest(output) != expected:
                raise SystemExit(f"{name}: {path} differs between parts of the engine")
            output.parent.mkdir(parents=True, exist_ok=True)
            output.write_bytes(data)


def fetch(name, target):
    item = lookup(name)
    if not item:
        raise SystemExit(f"No trusted build of {artifact(name)}; the native-engines job provides it")
    with tempfile.TemporaryDirectory() as temporary:
        archive = Path(temporary) / "engine.zip"
        with archive.open("wb") as handle:
            subprocess.run(["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/actions/artifacts/{item['id']}/zip"],
                           stdout=handle, check=True, timeout=300)
        unpack(name, archive, target)
    print(f"{name}: reused from run {item['workflow_run']['id']}")


def output(**values):
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a", encoding="utf-8") as handle:
        for field, value in values.items():
            print(f"{field}={value}")
            print(f"{field}={value}", file=handle)


def main():
    parser = argparse.ArgumentParser()
    modes = parser.add_subparsers(dest="mode", required=True)
    modes.add_parser("find").add_argument("engine", choices=ENGINES)
    packing = modes.add_parser("pack")
    packing.add_argument("engine", choices=ENGINES)
    packing.add_argument("folder", type=Path, nargs="+")
    fetching = modes.add_parser("fetch")
    fetching.add_argument("engine", choices=ENGINES, nargs="+")
    fetching.add_argument("--to", type=Path, required=True)
    args = parser.parse_args()
    if args.mode == "find":
        output(found=str(lookup(args.engine) is not None).lower())
    elif args.mode == "pack":
        target = Path(tempfile.mkdtemp(prefix="native-engine-")) / "engine"
        pack(args.engine, args.folder, target)
        output(artifact=artifact(args.engine), folder=target)
    else:
        for engine in args.engine:
            fetch(engine, args.to)


if __name__ == "__main__":
    sys.exit(main())
