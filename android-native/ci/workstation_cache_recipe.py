#!/usr/bin/env python3
"""Fingerprint only the workstation build recipe, not APK packaging/publishing."""
import hashlib
import os
from pathlib import Path
import subprocess

WORKFLOW = ".github/workflows/aksara-cortex-preview.yml"
# The verified main build whose cache entry predates the explicit input list below.
BASE = "fd3809fab6eee3952accf6e51a4778e76fc80235"
LEGACY_KEY = "cortex-workstation-arm64-v2-23db139d97032e08cecdd9a10375cd6f6362bcb8cca5006728e0c652f279311f-701a2a24a6908afdf8c2b0f9e1bc277df9b12a6fc5b1883f4cb7e0dd8c4bb401-51076300128-1"
# Exactly what the workstation is built from; an unrelated file must not cause a rebuild.
INPUTS = [
    *("android-native/scripts/" + name for name in (
        "build-cortex-workstation.sh", "check-bootstrap-snapshot.py", "install-cortex-dev-overlay.py",
        "patch-cortex-tar-source.py", "prepare-cortex-preview.sh", "test-cortex-tar.py",
        "verify-cortex-command-evidence.sh", "verify-cortex-package-db.sh")),
    "android-native/tools/cortex-gh-safeexec",
    # Only the scripts the image contains. The application installs the others itself, so they change nothing in it.
    *("android-native/app/src/cortex/assets/cortex-foundation/" + name for name in (
        "aksara-browser", "aksara-capabilities", "aksara-native", "aksara-pkg", "aksara-setup-storage",
        "aksara-workstation", "gh", "go")),
]

def recipe(source):
    job = source.split("\n  workstation:\n", 1)[1].split("\n  cortex:\n", 1)[0]
    runner = next(line.strip() for line in job.splitlines() if line.startswith("    runs-on:"))
    build = job.split("      - name: Prepare ARM64 host tooling on cache miss\n", 1)[1]
    build = build.split("      - name: Save verified workstation immediately\n", 1)[0]
    return hashlib.sha256((runner + "\n" + build).encode()).hexdigest()

def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()

def inputs_fingerprint():
    """Paths, modes and contents of every committed input."""
    return hashlib.sha256(git("ls-tree", "-r", "HEAD", "--", *INPUTS).encode()).hexdigest()

def main():
    current = recipe(Path(WORKFLOW).read_text())
    print("recipe=" + current)
    print("inputs=" + inputs_fingerprint())
    legacy = ""
    # Migrate only the verified main cache, and only for identical payload inputs
    # and recipe. A failed fetch or changed source is a safe cache miss.
    try:
        if subprocess.run(["git", "cat-file", "-e", BASE+"^{commit}"], capture_output=True).returncode:
            subprocess.run(["git", "fetch", "--no-tags", "--depth=1", "origin", BASE], check=True, stdout=subprocess.DEVNULL)
        same_inputs = subprocess.run(["git", "diff", "--quiet", BASE, "HEAD", "--", *INPUTS]).returncode == 0
        if same_inputs and recipe(git("show", BASE+":"+WORKFLOW)) == current:
            legacy = LEGACY_KEY
    except (OSError, subprocess.CalledProcessError, IndexError, StopIteration):
        pass
    print("legacy_key=" + legacy)

if __name__ == "__main__":
    main()
