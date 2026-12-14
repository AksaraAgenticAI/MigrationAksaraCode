import hashlib
import json
import shutil
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import workstation_cache_recovery as recovery


class WorkstationCacheRecoveryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.folder = Path(self.temp.name)
        for name in recovery.FILES:
            data = b"payload"
            if name in ("final-archive-smoke.txt", "offline-repair-smoke.txt"):
                data = b"WORKSTATION_LOCAL_OK\n"
            elif name in ("tar-compatibility-smoke.txt", "final-tar-compatibility-smoke.txt"):
                data = b"CORTEX_TAR_COMPAT_OK\n"
            elif name == "dpkg-audit.txt":
                data = b""
            (self.folder / name).write_bytes(data)
        (self.folder / "workstation-manifest.json").write_text(json.dumps({
            "schema": 1, "architecture": "arm64", "profile": "full-workstation",
            "payloadBytes": 7, "payloadSha256": hashlib.sha256(b"payload").hexdigest(),
        }))
        self.write_checksums()

    def write_checksums(self):
        (self.folder / "WORKSTATION-SHA256SUMS").write_text("".join(
            f"{recovery.digest(self.folder / name)}  {name}\n" for name in sorted(recovery.FILES)
        ))

    def test_valid_and_corrupt(self):
        self.assertTrue(recovery.verify_payload(self.folder))
        (self.folder / "bootstrap-arm64.tar.zst").write_bytes(b"tampered")
        self.assertFalse(recovery.verify_payload(self.folder))

    def test_reject_missing_or_duplicate_or_traversal(self):
        checks = self.folder / "WORKSTATION-SHA256SUMS"
        lines = checks.read_text().splitlines()
        for replacement in (lines[:-1], lines[:-1] + [lines[0]],
                            lines[:-1] + ["a" * 64 + "  ../outside"]):
            checks.write_text("\n".join(replacement) + "\n")
            self.assertFalse(recovery.verify_payload(self.folder))

    def test_smoke_and_manifest_are_required(self):
        (self.folder / "offline-repair-smoke.txt").write_text("failed\n")
        self.write_checksums()
        self.assertFalse(recovery.verify_payload(self.folder))

    def test_artifact_run_source_binding(self):
        sha = "a" * 40
        (self.folder / "WORKSTATION-RUN-SOURCE.txt").write_text(sha + "\n")
        self.assertTrue(recovery.verify_payload(self.folder, sha))
        self.assertFalse(recovery.verify_payload(self.folder, "b" * 40))

    def test_trusted_runs_only(self):
        repo = "owner/repo"
        run = {"head_branch": "main", "status": "completed", "conclusion": "success",
               "event": "push", "path": recovery.WORKFLOW, "head_repository": {"full_name": repo},
               "id": 42, "head_sha": "a" * 40}
        self.assertTrue(recovery.trusted_run(run, repo, "99"))
        self.assertFalse(recovery.trusted_run(run, repo, "42"))
        for patch_fields in ({"head_branch": "feature"}, {"event": "pull_request"},
                             {"conclusion": "failure"}, {"path": ".github/workflows/other.yml"},
                             {"head_repository": {"full_name": "fork/repo"}}, {"head_sha": "--help"}):
            self.assertFalse(recovery.trusted_run({**run, **patch_fields}, repo, "99"))

    def test_matching_artifact_is_verified_and_reused(self):
        repo = "owner/repo"
        sha = "a" * 40
        run = {"head_branch": "main", "status": "completed", "conclusion": "success",
               "event": "push", "path": recovery.WORKFLOW, "head_repository": {"full_name": repo},
               "id": 42, "head_sha": sha}
        (self.folder / "WORKSTATION-RUN-SOURCE.txt").write_text(sha + "\n")
        target = self.folder / "recovered"
        metadata = [{"workflow_runs": [run]}, {"artifacts": [
            {"name": recovery.ARTIFACT, "expired": False, "size_in_bytes": 200}
        ]}]

        def fake_download(args, **kwargs):
            destination = Path(args[args.index("--dir") + 1])
            for item in self.folder.iterdir():
                if item.is_file():
                    shutil.copyfile(item, destination / item.name)

        with patch.object(recovery, "recipe", return_value="same"), \
             patch.object(recovery, "matching_source", return_value=True), \
             patch.object(recovery, "command", side_effect=[json.dumps(m) for m in metadata]), \
             patch.object(recovery.subprocess, "run", side_effect=fake_download):
            self.assertEqual(recovery.recover_artifact(target, repo, "99"), 42)
        self.assertTrue(recovery.verify_payload(target, sha))

    def test_source_mismatch_cannot_download(self):
        repo = "owner/repo"
        run = {"head_branch": "main", "status": "completed", "conclusion": "success",
               "event": "push", "path": recovery.WORKFLOW, "head_repository": {"full_name": repo},
               "id": 42, "head_sha": "a" * 40}
        with patch.object(recovery, "recipe", return_value="same"), \
             patch.object(Path, "read_text", return_value="workflow"), \
             patch.object(recovery, "matching_source", return_value=False), \
             patch.object(recovery, "command", return_value=json.dumps({"workflow_runs": [run]})) as cmd:
            self.assertIsNone(recovery.recover_artifact(self.folder, repo, "99"))
            self.assertEqual(cmd.call_count, 1)


if __name__ == "__main__":
    unittest.main()
