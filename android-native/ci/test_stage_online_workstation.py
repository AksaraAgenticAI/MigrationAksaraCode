import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))
import stage_online_workstation as stage

TAG = "aksara-" + "a" * 40 + "-12-1"


def digest(data):
    return hashlib.sha256(data).hexdigest()


class StageTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.payload, self.assets = Path(temp.name, "payload"), Path(temp.name, "assets")
        self.payload.mkdir()
        self.assets.mkdir()
        (self.assets / stage.ARCHIVE).write_bytes(b"upstream base image")
        (self.assets / "dexopt").mkdir()
        (self.assets / "dexopt/baseline.prof").write_bytes(b"upstream profile")
        for name, data in {stage.ARCHIVE: b"workstation", "gh-linux-arm64": b"gh", "pnpm-10.34.7.tgz": b"pnpm",
                           "python_pptx-1.0.2-py3-none-any.whl": b"wheel"}.items():
            (self.payload / name).write_bytes(data)
        self.write_manifest()
        patch = mock.patch.object(stage, "WHEEL_SHA256", digest(b"wheel"))
        patch.start()
        self.addCleanup(patch.stop)

    def write_manifest(self, **changes):
        manifest = {"payloadBytes": 11, "payloadSha256": digest(b"workstation"), "pnpmVersion": "10.34.7",
                    "pnpmSha256": digest(b"pnpm"), "ghVersion": "2.46.0", "ghSha256": digest(b"gh"), **changes}
        (self.payload / "workstation-manifest.json").write_text(json.dumps(manifest))

    def test_release_binds_the_exact_workstation_and_never_embeds_it(self):
        stage.stage_release(self.payload, self.assets, TAG)
        self.assertFalse((self.assets / stage.ARCHIVE).exists())
        self.assertFalse((self.assets / "dexopt").exists())
        url = json.loads((self.assets / "workstation-download.json").read_text())["url"]
        self.assertEqual(url, stage.RELEASES + TAG + "/" + stage.ARCHIVE)
        self.assertEqual((self.assets / "gh-linux-arm64").read_bytes(), b"gh")

    def test_release_rejects_mismatched_payload_repair_asset_and_tag(self):
        for changes in ({"payloadSha256": "0" * 64}, {"payloadBytes": 12}, {"ghSha256": "0" * 64}):
            self.write_manifest(**changes)
            with self.assertRaises(AssertionError):
                stage.stage_release(self.payload, self.assets, TAG)
        self.write_manifest()
        with self.assertRaises(AssertionError):
            stage.stage_release(self.payload, self.assets, "latest")

    def published(self, **changes):
        asset = {"name": stage.ARCHIVE, "state": "uploaded", "size": 11, "digest": "sha256:" + digest(b"workstation"), **changes}
        return {"draft": changes.get("draft", False), "tag_name": changes.get("tag_name", "cortex-qa-" + "b" * 40 + "-7-1"), "assets": [asset]}

    def test_private_build_uses_a_public_release_with_the_identical_workstation(self):
        newer = self.published(tag_name="aksara-" + "c" * 40 + "-9-1", digest="sha256:" + "0" * 64)
        with mock.patch.object(stage, "list_releases", return_value=[newer, self.published()]):
            stage.stage_published(self.payload, self.assets)
        url = json.loads((self.assets / "workstation-download.json").read_text())["url"]
        self.assertEqual(url, stage.RELEASES + "cortex-qa-" + "b" * 40 + "-7-1/" + stage.ARCHIVE)

    def test_private_build_stops_when_no_public_workstation_is_identical(self):
        for changes in ({"digest": "sha256:" + "0" * 64}, {"digest": None}, {"size": 12}, {"state": "starter"},
                        {"name": "other.zst"}, {"draft": True}, {"tag_name": "latest"}):
            with mock.patch.object(stage, "list_releases", return_value=[self.published(**changes)]):
                with self.assertRaisesRegex(SystemExit, "No public release carries this workstation"):
                    stage.stage_published(self.payload, self.assets)
        self.assertFalse((self.assets / "workstation-download.json").exists())

    def test_validation_descriptor_can_never_look_like_a_release(self):
        stage.stage_validation(self.assets)
        self.assertFalse((self.assets / stage.ARCHIVE).exists())
        self.assertFalse((self.assets / "dexopt").exists())
        url = json.loads((self.assets / "workstation-download.json").read_text())["url"]
        self.assertFalse(url.startswith("https://"))


if __name__ == "__main__":
    unittest.main()
