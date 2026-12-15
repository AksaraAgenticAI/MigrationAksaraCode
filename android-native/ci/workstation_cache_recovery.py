#!/usr/bin/env python3
"""Recover a verified workstation from cache or an identical trusted main build."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

from workstation_cache_recipe import INPUTS, WORKFLOW, recipe

ARTIFACT = "Cortex-Full-Workstation-ARM64"
# Preserve the existing payload contract; reject arbitrary paths in checksum lists.
FILES = {
    "bootstrap-arm64.tar.zst", "workstation-manifest.json", "ubuntu-packages.tsv",
    "offline-smoke.txt", "final-archive-smoke.txt", "offline-repair-smoke.txt",
    "dpkg-audit.txt", "hermes-toolsets.txt", "python_pptx-1.0.2-py3-none-any.whl",
    "pnpm-10.34.7.tgz", "gh-linux-arm64", "tar-cortex-source.tar.gz", "tar-compatibility-smoke.txt", "final-tar-compatibility-smoke.txt",
}
INPUT_PATHS = [*INPUTS, "android-native/ci/workstation_cache_recipe.py"]
SHA = re.compile(r"[0-9a-f]{40}")


def digest(path):
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def regular(path):
    return path.is_file() and not path.is_symlink()


def verify_payload(folder, expected_source=None):
    """Do not accept checksum success alone: require every expected file and smoke."""
    try:
        if not folder.is_dir() or folder.is_symlink():
            return False
        # Artifact ZIP entries are from a trusted workflow, but never accept symlinks.
        if any(p.is_symlink() for p in folder.rglob("*")):
            return False
        checksums = folder / "WORKSTATION-SHA256SUMS"
        if not regular(checksums) or checksums.stat().st_size > 8192:
            return False
        expected = {}
        for line in checksums.read_text(encoding="ascii").splitlines():
            match = re.fullmatch(r"([0-9a-f]{64}) [ *]([A-Za-z0-9_.-]+)", line)
            if not match or match[2] not in FILES or match[2] in expected:
                return False
            expected[match[2]] = match[1]
        if set(expected) != FILES:
            return False
        for name, sha in expected.items():
            item = folder / name
            if not regular(item) or digest(item) != sha:
                return False
        for name in ("final-archive-smoke.txt", "offline-repair-smoke.txt"):
            if "WORKSTATION_LOCAL_OK" not in (folder / name).read_text().splitlines():
                return False
        if any("CORTEX_TAR_COMPAT_OK" not in (folder / name).read_text().splitlines()
               for name in ("tar-compatibility-smoke.txt", "final-tar-compatibility-smoke.txt")):
            return False
        if (folder / "dpkg-audit.txt").stat().st_size:
            return False
        manifest = json.loads((folder / "workstation-manifest.json").read_text())
        if not isinstance(manifest, dict):
            return False
        if (manifest.get("schema") != 1 or manifest.get("architecture") != "arm64"
                or manifest.get("profile") != "full-workstation"
                or manifest.get("payloadSha256") != expected["bootstrap-arm64.tar.zst"]
                or manifest.get("payloadBytes") != (folder / "bootstrap-arm64.tar.zst").stat().st_size):
            return False
        for field, name in (("ghSha256", "gh-linux-arm64"), ("pnpmSha256", "pnpm-10.34.7.tgz"),
                            ("pythonPptxSha256", "python_pptx-1.0.2-py3-none-any.whl"),
                            ("aptIndexReceiptSha256", "apt-index-sha256.txt")):
            if field in manifest:
                item = folder / name
                if not regular(item) or manifest[field] != (expected[name] if name in expected else digest(item)):
                    return False
        if expected_source is not None:
            source = folder / "WORKSTATION-RUN-SOURCE.txt"
            if not regular(source) or source.read_text().strip() != expected_source:
                return False
        return True
    except (OSError, ValueError, TypeError, UnicodeError):
        return False


def command(*args, timeout=60):
    return subprocess.check_output(args, text=True, timeout=timeout)


def matching_source(sha, current_recipe):
    if not isinstance(sha, str) or not SHA.fullmatch(sha):
        return False
    try:
        if subprocess.run(["git", "cat-file", "-e", sha + "^{commit}"],
                          capture_output=True, timeout=15).returncode:
            command("git", "fetch", "--no-tags", "--depth=1", "origin", sha, timeout=60)
        same = subprocess.run(["git", "diff", "--quiet", sha, "HEAD", "--", *INPUT_PATHS],
                              timeout=30).returncode == 0
        return same and recipe(command("git", "show", sha + ":" + WORKFLOW)) == current_recipe
    except (OSError, subprocess.SubprocessError, IndexError, StopIteration):
        return False


def trusted_run(run, repo, current_id):
    return (run.get("head_branch") == "main" and run.get("status") == "completed"
            and run.get("conclusion") == "success" and run.get("event") in {"push", "workflow_dispatch"}
            and run.get("path") == WORKFLOW
            and (run.get("head_repository") or {}).get("full_name", "").lower() == repo.lower()
            and type(run.get("id")) is int and run["id"] > 0
            and str(run["id"]) != current_id
            and isinstance(run.get("head_sha"), str) and SHA.fullmatch(run["head_sha"]) is not None)


def recover_artifact(folder, repo, current_id):
    """Use completed main runs of this workflow only; never PR/fork artifacts."""
    current_recipe = recipe(Path(WORKFLOW).read_text())
    endpoint = f"repos/{repo}/actions/workflows/aksara-cortex-preview.yml/runs"
    try:
        runs = json.loads(command("gh", "api", "--method", "GET", endpoint,
                                  "-f", "branch=main", "-f", "status=success",
                                  "-f", "per_page=20")).get("workflow_runs", [])
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(f"Artifact lookup unavailable: {type(error).__name__}")
        return None
    # Limit work on cache misses. Only download when metadata AND source match.
    attempts = 0
    for run in runs[:20]:
        if not isinstance(run, dict) or not trusted_run(run, repo, current_id):
            continue
        sha = run["head_sha"]
        if not matching_source(sha, current_recipe):
            continue
        run_id = run["id"]
        try:
            artifacts = json.loads(command("gh", "api",
                f"repos/{repo}/actions/runs/{run_id}/artifacts?per_page=100")).get("artifacts", [])
            if not any(a.get("name") == ARTIFACT and a.get("expired") is False
                       and 0 < a.get("size_in_bytes", 0) <= 5_000_000_000 for a in artifacts):
                continue
            attempts += 1
            print(f"Recovering source-matched Workstation artifact from run {run_id}", flush=True)
            with tempfile.TemporaryDirectory(prefix="workstation-recovery-", dir=folder.parent) as temp:
                candidate = Path(temp) / "payload"
                candidate.mkdir()
                subprocess.run(["gh", "run", "download", str(run_id), "--repo", repo,
                                "--name", ARTIFACT, "--dir", str(candidate)],
                               check=True, timeout=420)
                if verify_payload(candidate, expected_source=sha):
                    if folder.exists():
                        shutil.rmtree(folder)
                    candidate.rename(folder)
                    return run_id
                print(f"Artifact from {run_id} rejected by payload verification")
        except (OSError, ValueError, TypeError, subprocess.SubprocessError) as error:
            print(f"Artifact from {run_id} unavailable: {type(error).__name__}")
        if attempts >= 2:
            break
    return None


def main():
    folder = Path(os.environ["RUNNER_TEMP"]) / "workstation"
    matched = os.environ.get("CACHE_MATCHED_KEY", "")
    legacy = os.environ.get("CACHE_LEGACY_KEY", "")
    restore_ok = os.environ.get("CACHE_RESTORE_OUTCOME") == "success"
    source = "rebuild"
    artifact_run = None
    # A fresh hosted runner has no existing workstation directory before restore.
    # Some cache-action versions omit the matched-key output on prefix restores.
    if restore_ok and verify_payload(folder):
        source = "legacy-cache" if matched and matched == legacy else "cache"
    else:
        if folder.is_symlink():
            folder.unlink()
        elif folder.exists():
            shutil.rmtree(folder)
        try:
            artifact_run = recover_artifact(folder, os.environ["GITHUB_REPOSITORY"],
                                            os.environ["GITHUB_RUN_ID"])
        except (OSError, ValueError, TypeError, subprocess.SubprocessError, IndexError, StopIteration) as error:
            print(f"Artifact fallback unavailable: {type(error).__name__}")
        if artifact_run is not None:
            source = "artifact"
    valid = source != "rebuild"
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print(f"valid={str(valid).lower()}", file=out)
        print(f"source={source}", file=out)
        print(f"artifact_run={artifact_run or ''}", file=out)
    print(f"Workstation reuse source: {source}; valid={str(valid).lower()}", flush=True)


if __name__ == "__main__":
    main()
