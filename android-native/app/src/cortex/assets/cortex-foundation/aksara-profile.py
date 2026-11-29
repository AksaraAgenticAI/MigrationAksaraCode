#!/usr/bin/env python3
"""Private Hermes profile backup/restore; no external access or secret output."""
import os
import pathlib
import shutil
import stat
import sys
import tarfile
import tempfile
import time

LIMIT = 256 * 1024 * 1024
COUNT = 4096
EXCLUDE = {"hermes-agent", "logs", "tools", "cache", ".cache"}
def allowed(parts):
    return bool(parts) and parts[0] not in EXCLUDE and not any(
        p in ("", ".", "..") or p.startswith(".aksara-") for p in parts)
def private_dir(path):
    if path.is_symlink():
        raise ValueError("unsafe directory")
    path.mkdir(mode=0o700, parents=True, exist_ok=True)
    if not path.is_dir():
        raise ValueError("invalid directory")
    path.chmod(0o700)

def backup(profile, store):
    private_dir(store)
    if not profile.is_dir() or profile.is_symlink():
        raise ValueError("invalid profile")
    fd, temp = tempfile.mkstemp(prefix=".backup-", dir=store)
    os.close(fd)
    size = count = 0
    try:
        with tarfile.open(temp, "w:gz") as out:
            for root, dirs, names in os.walk(profile, followlinks=False):
                root = pathlib.Path(root)
                dirs[:] = sorted(d for d in dirs if allowed((root / d).relative_to(profile).parts) and not (root / d).is_symlink())
                for item in sorted([root / d for d in dirs] + [root / n for n in names]):
                    rel = item.relative_to(profile)
                    if not allowed(rel.parts) or item.is_symlink():
                        continue
                    info = item.lstat()
                    if not (stat.S_ISREG(info.st_mode) or stat.S_ISDIR(info.st_mode)):
                        continue
                    count += 1
                    size += info.st_size if item.is_file() else 0
                    if count > COUNT or size > LIMIT:
                        raise ValueError("profile exceeds backup limit")
                    out.add(item, arcname=rel.as_posix(), recursive=False)
        target = store / ("hermes-%d-%s.tar.gz" % (time.time_ns(), pathlib.Path(temp).name.removeprefix(".backup-")))
        os.replace(temp, target)
        target.chmod(0o600)
        return target.name
    finally:
        pathlib.Path(temp).unlink(missing_ok=True)

def stage_archive(archive, staging):
    seen = set()
    total = 0
    with tarfile.open(archive, "r|gz") as source:
        for member in source:
            path = pathlib.PurePosixPath(member.name)
            if member.name in (".", "./") and member.isdir():
                continue
            parts = path.parts
            if path.is_absolute() or not allowed(parts) or not (member.isdir() or member.isfile()):
                raise ValueError("unsafe archive entry")
            if parts in seen or len(seen) >= COUNT or member.size < 0:
                raise ValueError("duplicate or excessive archive entries")
            seen.add(parts)
            total += member.size
            if total > LIMIT:
                raise ValueError("archive exceeds size limit")
            target = staging.joinpath(*parts)
            target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
            if member.isdir():
                target.mkdir(mode=0o700, exist_ok=True)
            else:
                with source.extractfile(member) as src, target.open("xb") as dest:
                    shutil.copyfileobj(src, dest, length=65536)
                target.chmod(0o600)
    if not seen:
        raise ValueError("empty archive")

def restore(profile, store, name):
    if pathlib.Path(name).name != name or not name.endswith(".tar.gz"):
        raise ValueError("use a private backup filename")
    if store.is_symlink() or not store.is_dir():
        raise ValueError("invalid backup store")
    archive = store / name
    if archive.is_symlink() or not archive.is_file() or archive.stat().st_mode & 0o077 or archive.stat().st_size > LIMIT:
        raise ValueError("invalid or non-private archive")
    private_dir(profile)
    staging = pathlib.Path(tempfile.mkdtemp(prefix=".aksara-stage-", dir=profile))
    rollback = pathlib.Path(tempfile.mkdtemp(prefix=".aksara-rollback-", dir=profile))
    moved = []
    committed = []
    try:
        stage_archive(archive, staging)
        entries = sorted(staging.iterdir())
        for entry in entries:
            current = profile / entry.name
            if current.is_symlink():
                raise ValueError("existing profile contains symlink at restore target")
        for entry in entries:
            current = profile / entry.name
            if current.exists():
                os.replace(current, rollback / entry.name)
                moved.append(entry.name)
            os.replace(entry, current)
            committed.append(entry.name)
    except BaseException:
        for name in reversed(committed):
            os.replace(profile / name, staging / name)
        for name in reversed(moved):
            os.replace(rollback / name, profile / name)
        raise
    finally:
        shutil.rmtree(staging, ignore_errors=True)
    if not moved:
        rollback.rmdir()
        return "none"
    return rollback.name

def main():
    os.umask(0o077)
    profile = pathlib.Path(os.environ["HERMES_HOME"])
    store = pathlib.Path(os.environ["HOME"]) / ".local/state/aksara-agents/backups"
    try:
        if sys.argv[1:] == ["backup"]:
            print("Private backup: " + backup(profile, store))
        elif len(sys.argv) == 3 and sys.argv[1] == "restore":
            print("Profile restored; prior entries retained in: " + restore(profile, store, sys.argv[2]))
        else:
            return 2
        return 0
    except (OSError, ValueError, tarfile.TarError):
        print("Profile operation failed; check private backup and storage.", file=sys.stderr)
        return 1
if __name__ == "__main__":
    sys.exit(main())
