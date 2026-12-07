#!/usr/bin/env python3
"""Fingerprint only the workstation build recipe, not APK packaging/publishing."""
import hashlib
import os
from pathlib import Path
import subprocess

WORKFLOW = ".github/workflows/aksara-cortex-preview.yml"
BASE = "660f4fd5b05ff6a48b054d76e726f1f0caa34775"
LEGACY_KEY = "cortex-workstation-arm64-v2-7d52e482114a3852801c0a143645ac1413b79db76719c170fced3a42ff7c72f6-47724561434-1"
INPUTS = [
    "android-native/scripts",
    "android-native/tools/cortex-gh-safeexec",
    "android-native/app/src/cortex/assets/cortex-foundation",
    "android-native/tools/official-skills-sources.json",
]

def recipe(source):
    job = source.split("\n  workstation:\n", 1)[1].split("\n  cortex:\n", 1)[0]
    runner = next(line.strip() for line in job.splitlines() if line.startswith("    runs-on:"))
    build = job.split("      - name: Prepare ARM64 host tooling on cache miss\n", 1)[1]
    build = build.split("      - name: Save verified workstation immediately\n", 1)[0]
    return hashlib.sha256((runner + "\n" + build).encode()).hexdigest()

def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()

def main():
    current = recipe(Path(WORKFLOW).read_text())
    print("recipe=" + current)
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
