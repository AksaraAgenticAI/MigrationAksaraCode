import json
from pathlib import Path
import shutil
import tempfile
import unittest
import zipfile

import native_engines as engines


class NativeEngines(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.native = self.root / "native"
        for path in ("ci/build_sherpa_onnx_android.sh", "integrations/upstreams.json", "integrations/prepare.py", "app/build.gradle.kts"):
            (self.native / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(engines.NATIVE / path, self.native / path)
        for path in ("integrations/concat", "engine/speech-local/src/main/cpp"):
            shutil.copytree(engines.NATIVE / path, self.native / path)

    def test_only_the_engines_own_sources_change_its_key(self):
        before = {name: engines.key(name, self.native) for name in engines.ENGINES}
        self.assertEqual(3, len(set(before.values())))
        pins = self.native / "integrations/upstreams.json"
        state = json.loads(pins.read_text())
        state["warden"]["commit"] = "0" * 40
        pins.write_text(json.dumps(state))
        self.assertEqual(before, {name: engines.key(name, self.native) for name in engines.ENGINES})
        state["concat"]["commit"] = "0" * 40
        pins.write_text(json.dumps(state))
        self.assertNotEqual(before["concat-arm64-v8a"], engines.key("concat-arm64-v8a", self.native))
        self.assertEqual(before["sherpa"], engines.key("sherpa", self.native))
        script = self.native / "ci/build_sherpa_onnx_android.sh"
        script.write_text(script.read_text() + "\n")
        self.assertNotEqual(before["sherpa"], engines.key("sherpa", self.native))

    def test_a_reused_sherpa_cannot_hide_another_onnx_runtime_in_the_application(self):
        gradle = self.native / "app/build.gradle.kts"
        gradle.write_text(gradle.read_text().replace("onnxruntime-android:", "onnxruntime-android:9"))
        with self.assertRaisesRegex(SystemExit, "does not package"):
            engines.key("sherpa", self.native)

    def test_main_accepts_only_what_main_built_and_nobody_accepts_a_fork(self):
        def item(**source):
            return {"expired": False, "size_in_bytes": 5,
                    "workflow_run": {"id": 1, "repository_id": 7, "head_repository_id": 7, "head_branch": "main", **source}}
        push, pull = (lambda: {"event": "push"}), (lambda: {"event": "pull_request"})
        self.assertTrue(engines.trusted(item(), push, True, "9"))
        self.assertFalse(engines.trusted(item(), pull, True, "9"))
        self.assertFalse(engines.trusted(item(head_branch="feature"), push, True, "9"))
        self.assertTrue(engines.trusted(item(head_branch="feature"), pull, False, "9"))
        for on_main in (True, False):
            self.assertFalse(engines.trusted(item(head_repository_id=8), push, on_main, "9"))
            self.assertFalse(engines.trusted(item(repository_id=None, head_repository_id=None), push, on_main, "9"))
            self.assertFalse(engines.trusted({**item(), "expired": True}, push, on_main, "9"))
            self.assertTrue(engines.trusted(item(head_repository_id=8), pull, on_main, "1"), "the run itself built it")

    def sealed(self, name, binding=b"same"):
        built = self.root / name
        library = built / "jniLibs" / name / "libengine.so"
        library.parent.mkdir(parents=True)
        library.write_bytes(name.encode())
        (built / "kotlin").mkdir()
        (built / "kotlin/engine.kt").write_bytes(binding)
        folder = self.root / (name + "-sealed")
        engines.pack(name, [built / "jniLibs", built / "kotlin"], folder, self.native)
        return folder

    def archive(self, folder):
        path = Path(str(folder) + ".zip")
        with zipfile.ZipFile(path, "w") as target:
            for file in engines.files(folder):
                target.write(file, file.relative_to(folder).as_posix())
        return path

    def test_both_architectures_unpack_into_one_engine(self):
        out = self.root / "out"
        for name in ("concat-arm64-v8a", "concat-x86_64"):
            engines.unpack(name, self.archive(self.sealed(name)), out, self.native)
            self.assertEqual(name.encode(), (out / "jniLibs" / name / "libengine.so").read_bytes())
        self.assertEqual(b"same", (out / "kotlin/engine.kt").read_bytes())

    def test_a_changed_added_missing_or_foreign_file_is_refused(self):
        name = "concat-arm64-v8a"
        folder = self.sealed(name)
        library = folder / "jniLibs" / name / "libengine.so"
        library.write_bytes(b"other")
        with self.assertRaisesRegex(SystemExit, "checksum"):
            engines.unpack(name, self.archive(folder), self.root / "a", self.native)
        library.unlink()
        with self.assertRaisesRegex(SystemExit, "manifest"):
            engines.unpack(name, self.archive(folder), self.root / "b", self.native)
        library.write_bytes(name.encode())
        (folder / "extra").write_bytes(b"")
        with self.assertRaisesRegex(SystemExit, "manifest"):
            engines.unpack(name, self.archive(folder), self.root / "c", self.native)
        (folder / "extra").unlink()
        with self.assertRaisesRegex(SystemExit, "other sources"):
            engines.unpack("concat-x86_64", self.archive(folder), self.root / "d", self.native)
        engines.unpack(name, self.archive(folder), self.root / "e", self.native)
        with self.assertRaisesRegex(SystemExit, "differs between parts"):
            engines.unpack("concat-x86_64", self.archive(self.sealed("concat-x86_64", b"new")), self.root / "e", self.native)


if __name__ == "__main__":
    unittest.main()
