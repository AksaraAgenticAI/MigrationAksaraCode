#!/usr/bin/env python3
"""Early compatibility check: the Cortex bootstrap against the pinned signed Ubuntu snapshot.

The Workstation build installs Ubuntu packages into the upstream Cortex bootstrap from one fixed, signed
snapshot.ubuntu.com archive. That only works if the snapshot contains every package version the bootstrap already
has installed: apt never downgrades, so a bootstrap built later than the snapshot (perl-base 5.40.1-7ubuntu0.7
installed, snapshot perl 5.40.1-7ubuntu0.5 requiring perl-base 0.5) leaves sibling packages uninstallable.

The Android-patched glibc is the deliberate exception. libc6 and libc-bin are held (by the bootstrap and again by
the Workstation build), and so is everything they require at an exact version (libc-gconv-modules-extra). apt never
replaces those, so they may legitimately be absent from a later snapshot; they only conflict when the snapshot
predates them, because snapshot packages would then be built against an older glibc than the one kept.

This check runs before any chroot, compiler or download work. It reads the installed packages from the bootstrap
archive itself, verifies the snapshot's InRelease signatures with the bootstrap's own Ubuntu archive keyring, checks
every index against the signed SHA256 list, and reports every conflict at once:

  NEWER-THAN-SNAPSHOT  the installed version is not in the snapshot and is newer than its candidate (the failure)
  NOT-IN-SNAPSHOT      the installed version is not in the snapshot and the snapshot has a newer one
  HELD-NEWER           a held package is newer than every version the snapshot carries (snapshot too old)

Held packages kept at a version the snapshot no longer carries are listed as HELD-KEPT, not failed.
With --overlay, the attested Cortex development overlay (libc6-dev and friends) is merged into the installed set
exactly as install-cortex-dev-overlay.py registers it, so its versions are audited too.

Packages the snapshot does not carry at all (local or upstream-only packages) are listed, not failed.
Exit 0: compatible. Exit 1: conflicts. Exit 2: the snapshot could not be verified (never treated as compatible).
"""
from __future__ import annotations

import argparse
import hashlib
import io
import lzma
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from pathlib import Path

SUITES = ("resolute", "resolute-updates", "resolute-backports", "resolute-security")
COMPONENTS = ("main", "restricted", "universe", "multiverse")
HELD = ("libc6", "libc-bin")


# Debian version ordering (deb-version(7)), so the check needs no dpkg on the host.
def _order(c: str) -> int:
    if c == "~":
        return -1
    if c.isdigit():
        return 0
    if c.isalpha():
        return ord(c)
    return ord(c) + 256


def _compare_part(a: str, b: str) -> int:
    i = j = 0
    while i < len(a) or j < len(b):
        diff = 0
        while (i < len(a) and not a[i].isdigit()) or (j < len(b) and not b[j].isdigit()):
            ac = _order(a[i]) if i < len(a) and not a[i].isdigit() else 0
            bc = _order(b[j]) if j < len(b) and not b[j].isdigit() else 0
            if ac != bc:
                return -1 if ac < bc else 1
            if i < len(a) and not a[i].isdigit():
                i += 1
            if j < len(b) and not b[j].isdigit():
                j += 1
        na = re.match(r"\d*", a[i:]).group()
        nb = re.match(r"\d*", b[j:]).group()
        i += len(na)
        j += len(nb)
        diff = (int(na) if na else 0) - (int(nb) if nb else 0)
        if diff:
            return -1 if diff < 0 else 1
    return 0


def compare_versions(a: str, b: str) -> int:
    def split(v: str):
        epoch, _, rest = v.rpartition(":") if ":" in v else ("0", "", v)
        upstream, _, revision = rest.rpartition("-") if "-" in rest else (rest, "", "0")
        return int(epoch or 0), upstream, revision
    ea, ua, ra = split(a)
    eb, ub, rb = split(b)
    if ea != eb:
        return -1 if ea < eb else 1
    return _compare_part(ua, ub) or _compare_part(ra, rb)


def _stanzas(status: str):
    for stanza in re.split(r"\n{2,}", status):
        fields = dict(re.findall(r"^([A-Za-z0-9-]+): ?(.*)$", stanza, re.M))
        if fields.get("Status", "").endswith(" installed") and "Package" in fields and "Version" in fields:
            yield fields


def installed_packages(status: str) -> dict[str, str]:
    """Installed packages of a dpkg status file: name -> version."""
    return {fields["Package"]: fields["Version"] for fields in _stanzas(status)}


def merge_overlay(status: str, overlay: Path) -> str:
    """The dpkg status after the development overlay is registered (overlay stanzas replace same-named ones)."""
    with tarfile.open(overlay, "r:*") as archive:
        member = archive.extractfile("var/lib/cortex/devpkgs/status")
        if member is None:
            raise SystemExit(f"{overlay} lacks var/lib/cortex/devpkgs/status")
        additions = [stanza for stanza in re.split(r"\n{2,}", member.read().decode().strip()) if stanza.strip()]
    names = {re.search(r"^Package: (.+)$", stanza, re.M).group(1).strip() for stanza in additions}
    kept = [stanza for stanza in re.split(r"\n{2,}", status.strip())
            if stanza.strip() and (m := re.search(r"^Package: (.+)$", stanza, re.M)) and m.group(1).strip() not in names]
    return "\n\n".join(kept + additions) + "\n"


def held_packages(status: str, held=HELD) -> set[str]:
    """Packages apt keeps at their installed version: the build's holds, the bootstrap's own holds, and everything a
    held package requires at an exact version (transitively)."""
    entries = {fields["Package"]: fields for fields in _stanzas(status)}
    pending = [name for name in entries if name in held or entries[name]["Status"].startswith("hold ")]
    kept: set[str] = set()
    while pending:
        name = pending.pop()
        if name in kept or name not in entries:
            continue
        kept.add(name)
        fields = entries[name]
        for relation in re.split(r"[,|]", fields.get("Depends", "") + "," + fields.get("Pre-Depends", "")):
            match = re.fullmatch(r"\s*([a-z0-9][a-z0-9+.-]*)(?::[a-z0-9-]+)?\s*\(\s*=\s*([^)\s]+)\s*\)\s*", relation)
            if match and entries.get(match.group(1), {}).get("Version") == match.group(2):
                pending.append(match.group(1))
    return kept


def index_versions(packages_text: str) -> dict[str, set[str]]:
    versions: dict[str, set[str]] = {}
    package = None
    for line in packages_text.splitlines():
        if line.startswith("Package: "):
            package = line[9:].strip()
        elif line.startswith("Version: ") and package:
            versions.setdefault(package, set()).add(line[9:].strip())
    return versions


def audit(installed: dict[str, str], available: dict[str, set[str]], held=frozenset(HELD)) -> tuple[list[str], list[str]]:
    """(conflicts, notes) for the installed set against the snapshot's available versions."""
    conflicts: list[str] = []
    notes: list[str] = []
    for name, version in sorted(installed.items()):
        offered = available.get(name)
        if not offered:
            notes.append(f"NOT-CARRIED {name} {version}: the snapshot has no such package (local or upstream-only)")
            continue
        candidate = max(offered, key=_Key)
        if name in held:
            if version in offered:
                continue
            if compare_versions(version, candidate) > 0:
                conflicts.append(f"HELD-NEWER {name}: held at {version}, newer than every snapshot version "
                                 f"({', '.join(sorted(offered, key=_Key))}); the snapshot predates the kept glibc")
            else:
                notes.append(f"HELD-KEPT {name}: held at {version}; the snapshot offers {', '.join(sorted(offered, key=_Key))}"
                             " and apt keeps the held version")
            continue
        if version not in offered:
            if compare_versions(version, candidate) > 0:
                conflicts.append(f"NEWER-THAN-SNAPSHOT {name}: bootstrap has {version}, snapshot candidate is {candidate}")
            else:
                conflicts.append(f"NOT-IN-SNAPSHOT {name}: bootstrap has {version}, snapshot offers {', '.join(sorted(offered, key=_Key))}")
    return conflicts, notes


class _Key:
    def __init__(self, version: str):
        self.version = version

    def __lt__(self, other: "_Key") -> bool:
        return compare_versions(self.version, other.version) < 0

    def __eq__(self, other: object) -> bool:
        return isinstance(other, _Key) and compare_versions(self.version, other.version) == 0


def read_bootstrap(path: Path, workdir: Path) -> tuple[str, Path]:
    """The dpkg status and the Ubuntu archive keyring from inside the bootstrap archive."""
    wanted = {"var/lib/dpkg/status": None, "usr/share/keyrings/ubuntu-archive-keyring.gpg": None}
    proc = subprocess.Popen(["zstd", "-dc", str(path)], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=proc.stdout, mode="r|") as archive:
            for member in archive:
                name = member.name.removeprefix("./")
                if name in wanted and member.isfile():
                    wanted[name] = archive.extractfile(member).read()
                if all(wanted.values()):
                    break
    finally:
        proc.stdout.close()
        proc.kill()
        proc.wait()
    missing = [name for name, data in wanted.items() if data is None]
    if missing:
        raise SystemExit(f"bootstrap archive lacks {', '.join(missing)}")
    keyring = workdir / "ubuntu-archive-keyring.gpg"
    keyring.write_bytes(wanted["usr/share/keyrings/ubuntu-archive-keyring.gpg"])
    return wanted["var/lib/dpkg/status"].decode(), keyring


def fetch(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "aksara-snapshot-check"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except Exception:  # transient transport failure: retry the same snapshot, never another source
            if attempt == 2:
                raise
    raise AssertionError


def verified_release(base: str, suite: str, keyring: Path, workdir: Path) -> dict[str, str]:
    """Signed InRelease of one suite: relative index path -> SHA256."""
    signed = workdir / f"{suite}.InRelease"
    signed.write_bytes(fetch(f"{base}/dists/{suite}/InRelease"))
    if not shutil.which("gpgv"):
        print("gpgv is required to verify the snapshot signatures", file=sys.stderr)
        raise SystemExit(2)
    result = subprocess.run(["gpgv", "--keyring", str(keyring), "--output", "-", str(signed)], capture_output=True)
    if result.returncode != 0:
        print(f"Snapshot signature verification failed for {suite}: {result.stderr.decode(errors='replace').strip()}", file=sys.stderr)
        raise SystemExit(2)
    text = result.stdout.decode()
    sums: dict[str, str] = {}
    section = text.split("\nSHA256:\n", 1)[1] if "\nSHA256:\n" in text else ""
    for line in section.splitlines():
        if not line.startswith(" "):
            break
        digest, _size, name = line.split()
        sums[name] = digest
    return sums


def snapshot_versions(snapshot: str, keyring: Path, workdir: Path, mirror: str) -> dict[str, set[str]]:
    base = f"{mirror.rstrip('/')}/{snapshot}"
    available: dict[str, set[str]] = {}
    for suite in SUITES:
        sums = verified_release(base, suite, keyring, workdir)
        for component in COMPONENTS:
            name = f"{component}/binary-arm64/Packages.xz"
            if name not in sums:
                continue
            data = fetch(f"{base}/dists/{suite}/{name}")
            if hashlib.sha256(data).hexdigest() != sums[name]:
                print(f"Index {suite}/{name} does not match its signed SHA256", file=sys.stderr)
                raise SystemExit(2)
            for package, versions in index_versions(lzma.decompress(data).decode(errors="replace")).items():
                available.setdefault(package, set()).update(versions)
    return available


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("bootstrap", type=Path, help="bootstrap-arm64.tar.zst")
    parser.add_argument("snapshot", help="snapshot timestamp, e.g. 20261219T190000Z")
    parser.add_argument("--overlay", type=Path, help="devpkgs-arm64.tar registered before apt runs")
    parser.add_argument("--mirror", default="https://snapshot.ubuntu.com/ubuntu")
    parser.add_argument("--report", type=Path, help="write the full report here")
    args = parser.parse_args()
    if not re.fullmatch(r"\d{8}T\d{6}Z", args.snapshot):
        print(f"Invalid snapshot timestamp: {args.snapshot}", file=sys.stderr)
        return 2
    with tempfile.TemporaryDirectory() as temporary:
        workdir = Path(temporary)
        status, keyring = read_bootstrap(args.bootstrap, workdir)
        if args.overlay:
            status = merge_overlay(status, args.overlay)
        installed = installed_packages(status)
        held = held_packages(status)
        available = snapshot_versions(args.snapshot, keyring, workdir, args.mirror)
    conflicts, notes = audit(installed, available, held)
    lines = [f"Bootstrap packages: {len(installed)} ({len(held)} held: {', '.join(sorted(held))}); snapshot {args.snapshot}: {len(available)} arm64 packages (signed)"]
    lines += conflicts + notes
    lines.append(f"Result: {'COMPATIBLE' if not conflicts else f'{len(conflicts)} CONFLICT(S)'}")
    report = "\n".join(lines) + "\n"
    if args.report:
        args.report.write_text(report)
    sys.stdout.write(report)
    if conflicts:
        print(f"The Cortex bootstrap is not compatible with Ubuntu snapshot {args.snapshot}: choose a signed snapshot "
              "taken at or after the bootstrap's package state (see the conflicts above).", file=sys.stderr)
    return 1 if conflicts else 0


if __name__ == "__main__":
    sys.exit(main())
