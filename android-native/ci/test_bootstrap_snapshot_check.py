#!/usr/bin/env python3
"""Offline tests for the early bootstrap/snapshot compatibility gate (scripts/check-bootstrap-snapshot.py)."""
import hashlib
import importlib.util
import io
import lzma
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "check-bootstrap-snapshot.py"
spec = importlib.util.spec_from_file_location("check_bootstrap_snapshot", SCRIPT)
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)


def stanza(name, version, status="install ok installed", depends=""):
    text = f"Package: {name}\nStatus: {status}\nArchitecture: arm64\nVersion: {version}\n"
    return text + (f"Depends: {depends}\n" if depends else "")


STATUS = "\n".join([
    stanza("libc6", "2.43-2ubuntu2.7", "hold ok installed", "libgcc-s1, libc-gconv-modules-extra (= 2.43-2ubuntu2.7)"),
    stanza("libc-bin", "2.43-2ubuntu2.7", "hold ok installed", "libc6 (>> 2.43), libc6 (<< 2.44)"),
    stanza("libc-gconv-modules-extra", "2.43-2ubuntu2.7"),
    stanza("perl-base", "5.40.1-7ubuntu0.7"),
    stanza("tar", "1.35+dfsg-4ubuntu0.5"),
    stanza("cortex-local", "1.0"),
    stanza("removed", "1.0", "deinstall ok config-files"),
])


class VersionOrder(unittest.TestCase):
    PAIRS = [
        ("5.40.1-7ubuntu0.7", "5.40.1-7ubuntu0.5", 1),
        ("1.35+dfsg-4ubuntu0.5", "1.35+dfsg-4ubuntu0.4", 1),
        ("2.43-2ubuntu2.7", "2.43-2ubuntu2.8", -1),
        ("2.43-2ubuntu2", "2.43-2ubuntu2.7", -1),
        ("1:4.17.4-2ubuntu3", "4.18", 1),
        ("1.0~rc1", "1.0", -1),
        ("1.0", "1.0+b1", -1),
        ("16-20260322-1ubuntu1.1", "16-20260322-1ubuntu1", 1),
        ("1.9.17p2-1ubuntu3.3", "1.9.17p2-1ubuntu3.2", 1),
        ("3.2.2ubuntu0.1", "3.2.2ubuntu0.1", 0),
    ]

    def test_debian_ordering(self):
        for a, b, expected in self.PAIRS:
            with self.subTest(a=a, b=b):
                self.assertEqual(check.compare_versions(a, b), expected)
                self.assertEqual(check.compare_versions(b, a), -expected)

    @unittest.skipUnless(shutil.which("dpkg"), "dpkg unavailable")
    def test_matches_dpkg(self):
        for a, b, _ in self.PAIRS:
            for op, sign in (("lt", -1), ("eq", 0), ("gt", 1)):
                ours = check.compare_versions(a, b) == sign
                theirs = subprocess.run(["dpkg", "--compare-versions", a, op, b]).returncode == 0
                self.assertEqual(ours, theirs, (a, op, b))


class Audit(unittest.TestCase):
    def test_installed_ignores_removed_packages(self):
        installed = check.installed_packages(STATUS)
        self.assertNotIn("removed", installed)
        self.assertEqual(installed["perl-base"], "5.40.1-7ubuntu0.7")

    def test_hold_closure_follows_exact_dependencies(self):
        self.assertEqual(check.held_packages(STATUS), {"libc6", "libc-bin", "libc-gconv-modules-extra"})

    def test_snapshot_older_than_bootstrap_is_the_reported_failure(self):
        installed = check.installed_packages(STATUS)
        available = {"libc6": {"2.43-2ubuntu2.7"}, "libc-bin": {"2.43-2ubuntu2.7"},
                     "libc-gconv-modules-extra": {"2.43-2ubuntu2.7"},
                     "perl-base": {"5.40.1-7ubuntu0.5"}, "tar": {"1.35+dfsg-4ubuntu0.4"}}
        conflicts, notes = check.audit(installed, available, check.held_packages(STATUS))
        self.assertEqual(conflicts, [
            "NEWER-THAN-SNAPSHOT perl-base: bootstrap has 5.40.1-7ubuntu0.7, snapshot candidate is 5.40.1-7ubuntu0.5",
            "NEWER-THAN-SNAPSHOT tar: bootstrap has 1.35+dfsg-4ubuntu0.5, snapshot candidate is 1.35+dfsg-4ubuntu0.4",
        ])
        self.assertTrue(any(n.startswith("NOT-CARRIED cortex-local") for n in notes))

    def test_superseded_unheld_version_is_a_conflict(self):
        conflicts, _ = check.audit({"tar": "1.35+dfsg-4ubuntu0.4"}, {"tar": {"1.35+dfsg-4ubuntu0.5"}}, set())
        self.assertEqual(len(conflicts), 1)
        self.assertTrue(conflicts[0].startswith("NOT-IN-SNAPSHOT tar"))

    def test_held_glibc_kept_but_never_newer_than_the_snapshot(self):
        held = check.held_packages(STATUS)
        installed = check.installed_packages(STATUS)
        later = {name: {"2.43-2ubuntu2", "2.43-2ubuntu2.8"} for name in held}
        later.update({"perl-base": {"5.40.1-7ubuntu0.7"}, "tar": {"1.35+dfsg-4ubuntu0.5"}})
        conflicts, notes = check.audit(installed, later, held)
        self.assertEqual(conflicts, [])
        self.assertEqual(sum(n.startswith("HELD-KEPT ") for n in notes), 3)
        earlier = dict(later, libc6={"2.43-2ubuntu2"})
        conflicts, _ = check.audit(installed, earlier, held)
        self.assertEqual([c.split(":")[0] for c in conflicts], ["HELD-NEWER libc6"])

    def test_overlay_replaces_and_adds_stanzas(self):
        with tempfile.TemporaryDirectory() as temporary:
            overlay = Path(temporary) / "devpkgs-arm64.tar"
            data = stanza("libc6-dev", "2.43-2ubuntu2.8", depends="libc6 (>= 2.43)").encode()
            with tarfile.open(overlay, "w") as archive:
                info = tarfile.TarInfo("var/lib/cortex/devpkgs/status")
                info.size = len(data)
                archive.addfile(info, io.BytesIO(data))
            merged = check.installed_packages(check.merge_overlay(STATUS, overlay))
        self.assertEqual(merged["libc6-dev"], "2.43-2ubuntu2.8")
        self.assertEqual(merged["perl-base"], "5.40.1-7ubuntu0.7")


@unittest.skipUnless(all(shutil.which(tool) for tool in ("gpg", "gpgv", "zstd")), "gpg, gpgv and zstd required")
class SignedSnapshot(unittest.TestCase):
    """End to end against a signed file:// snapshot: signatures and index hashes are mandatory."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        self.home = self.dir / "gnupg"
        self.home.mkdir(mode=0o700)
        self.gpg("--quick-gen-key", "--passphrase", "", "--pinentry-mode", "loopback",
                 "Snapshot Test <snapshot@test.invalid>", "ed25519", "sign", "never")
        self.keyring = self.dir / "keyring.gpg"
        self.keyring.write_bytes(self.gpg("--export"))

    def gpg(self, *args):
        return subprocess.run(["gpg", "--batch", "--homedir", str(self.home), *args],
                              check=True, capture_output=True).stdout

    def bootstrap(self, status):
        root = self.dir / "root"
        (root / "var/lib/dpkg").mkdir(parents=True, exist_ok=True)
        (root / "usr/share/keyrings").mkdir(parents=True, exist_ok=True)
        (root / "var/lib/dpkg/status").write_text(status)
        shutil.copy(self.keyring, root / "usr/share/keyrings/ubuntu-archive-keyring.gpg")
        plain = self.dir / "bootstrap.tar"
        with tarfile.open(plain, "w") as archive:
            for name in ("var/lib/dpkg/status", "usr/share/keyrings/ubuntu-archive-keyring.gpg"):
                archive.add(root / name, arcname=name)
        subprocess.run(["zstd", "-q", "-f", str(plain), "-o", str(self.dir / "bootstrap.tar.zst")], check=True)
        return self.dir / "bootstrap.tar.zst"

    def snapshot(self, packages, tamper=False, unsigned=False):
        stamp = "20261219T190000Z"
        for suite in check.SUITES:
            dists = self.dir / "mirror" / stamp / "dists" / suite
            index = dists / "main/binary-arm64/Packages.xz"
            index.parent.mkdir(parents=True, exist_ok=True)
            text = "".join(f"Package: {n}\nVersion: {v}\nArchitecture: arm64\n\n"
                           for n, v in packages.items()) if suite == "resolute-security" else ""
            data = lzma.compress(text.encode())
            index.write_bytes(data)
            release = f"Suite: {suite}\nSHA256:\n {hashlib.sha256(data).hexdigest()} {len(data)} main/binary-arm64/Packages.xz\n"
            (dists / "Release").write_text(release)
            if unsigned:
                (dists / "InRelease").write_text(release)
            else:
                self.gpg("--yes", "--clearsign", "--output", str(dists / "InRelease"), str(dists / "Release"))
            if tamper:
                index.write_bytes(lzma.compress(b"Package: perl-base\nVersion: 9\n\n"))
        return stamp

    def run_check(self, stamp, bootstrap):
        env = dict(os.environ, GNUPGHOME=str(self.home))
        return subprocess.run([sys.executable, str(SCRIPT), str(bootstrap), stamp,
                               "--mirror", (self.dir / "mirror").as_uri(), "--report", str(self.dir / "report.txt")],
                              capture_output=True, text=True, env=env)

    def test_compatible_snapshot_passes(self):
        bootstrap = self.bootstrap(stanza("perl-base", "5.40.1-7ubuntu0.7"))
        result = self.run_check(self.snapshot({"perl-base": "5.40.1-7ubuntu0.7"}), bootstrap)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("Result: COMPATIBLE", (self.dir / "report.txt").read_text())

    def test_older_snapshot_fails_before_preparation_with_every_conflict(self):
        bootstrap = self.bootstrap(stanza("perl-base", "5.40.1-7ubuntu0.7") + "\n" + stanza("tar", "1.35+dfsg-4ubuntu0.5"))
        result = self.run_check(self.snapshot({"perl-base": "5.40.1-7ubuntu0.5", "tar": "1.35+dfsg-4ubuntu0.4"}), bootstrap)
        self.assertEqual(result.returncode, 1)
        self.assertIn("NEWER-THAN-SNAPSHOT perl-base", result.stdout)
        self.assertIn("NEWER-THAN-SNAPSHOT tar", result.stdout)

    def test_unsigned_release_is_a_verification_failure(self):
        bootstrap = self.bootstrap(stanza("perl-base", "5.40.1-7ubuntu0.7"))
        result = self.run_check(self.snapshot({"perl-base": "5.40.1-7ubuntu0.7"}, unsigned=True), bootstrap)
        self.assertEqual(result.returncode, 2)

    def test_index_not_matching_signed_hash_is_a_verification_failure(self):
        bootstrap = self.bootstrap(stanza("perl-base", "5.40.1-7ubuntu0.7"))
        result = self.run_check(self.snapshot({"perl-base": "5.40.1-7ubuntu0.7"}, tamper=True), bootstrap)
        self.assertEqual(result.returncode, 2)
        self.assertIn("does not match its signed SHA256", result.stderr)


if __name__ == "__main__":
    unittest.main()
