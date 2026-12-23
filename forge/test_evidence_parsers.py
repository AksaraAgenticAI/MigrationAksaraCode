"""Negative tests for Forge evidence parsers; no provider or emulator access."""
import importlib.util
import json
from pathlib import Path
import re
import unittest
import tempfile
import struct

def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

bytecode = load("bytecode-summary")
product = load("product-evidence")
ir = load("ir-summary")
visual = load("visual-evidence")
mutation = load("provider-mutation")
kotlin_classes = load("kotlin-class-root")

class EvidenceTests(unittest.TestCase):
    def test_mutated_product_file_compiles_with_its_collaborators_only(self):
        """The mutation step runs only when Forge changes, so a new reference would break it unnoticed."""
        root = Path(__file__).resolve().parent.parent
        provided = {"my.aksara.nativeapp.core.network." + Path(path).stem for path in mutation.COLLABORATORS}
        for path in [mutation.SOURCE, *mutation.COLLABORATORS]:
            source = (root / path).read_text(encoding="utf-8").split("\n", 1)[1]
            used = set(re.findall(r"my\.aksara\.nativeapp\.[a-z.]+\.[A-Z]\w+", source))
            self.assertEqual(used - provided, set(), path)

    def fixture(self):
        commit = "a" * 40
        m = {"owner": "A", "name": "foo", "descriptor": "()V"}
        rows = [
            {"schema": 2, "commit": commit, "classes": 1, "declaredMethods": 1},
            {"from": m, "target": m, "kind": "static", "targetOwnerScanned": True,
             "resolution": "exact-declaration"},
            {"end": True, "invocations": 1}
        ]
        return commit, rows

    def summarize(self, commit, rows):
        return bytecode.summarize(map(json.dumps, rows), commit)

    def test_builtin_kotlin_class_root_requires_real_nonempty_debug_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            build = Path(tmp)
            legacy = build / "tmp/kotlin-classes/debug"
            legacy.mkdir(parents=True)
            (legacy / "Old.class").write_bytes(b"stale")
            with self.assertRaisesRegex(SystemExit, "Compiled Kotlin debug classes missing"):
                kotlin_classes.resolve(build)
            release = build / "intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes"
            release.mkdir(parents=True)
            (release / "WrongVariant.class").write_bytes(b"release")
            debug = build / "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
            debug.mkdir(parents=True)
            (debug / "README.txt").write_text("not bytecode")
            (debug / "Empty.class").touch()
            with self.assertRaises(SystemExit):
                kotlin_classes.resolve(build)
            package = debug / "example"
            package.mkdir()
            (package / "Fixture.class").write_bytes(b"fixture")
            self.assertEqual(kotlin_classes.resolve(build), debug)

    def test_bytecode_resolution(self):
        commit, rows = self.fixture()
        self.assertEqual(self.summarize(commit, rows)["exactDeclarationFraction"], 1)
        rows[1]["targetOwnerScanned"] = False
        with self.assertRaises(ValueError):
            self.summarize(commit, rows)

    def test_truncated_stale_and_wrong_count(self):
        commit, rows = self.fixture()
        with self.assertRaises(ValueError):
            self.summarize(commit, rows[:-1])
        with self.assertRaises(ValueError):
            self.summarize("b" * 40, rows)
        rows[-1]["invocations"] = 2
        with self.assertRaises(ValueError):
            self.summarize(commit, rows)

    def test_product_evidence_rejects_missing_or_skipped(self):
        xml = "<testsuite>" + "".join(
            f'<testcase classname="{product.CLASS}" name="{name}"/>'
            for name in product.CASES
        ) + "</testsuite>"
        self.assertTrue(all(r["status"] == "passed" for r in product.collect(xml)))
        self.assertTrue(all(r["status"] == "missing" for r in product.collect("<testsuite/>")))
        first = next(iter(product.CASES))
        skipped = f'<testsuite><testcase classname="{product.CLASS}" name="{first}"><skipped/></testcase></testsuite>'
        self.assertEqual(product.collect(skipped)[0]["status"], "skipped")


    def test_ir_symbol_and_footer(self):
        header={"schema":1,"scope":"compiler IR resolved call symbols before JVM lowering"}
        row={"kind":"call","symbolBound":True,"source":"Fixture.kt","offset":5,
             "target":"fixture.target","targetName":"target","parameterClassifiers":["kotlin.Int"],
             "returnClassifier":"kotlin.String"}
        end={"end":True,"calls":1,"boundSymbols":1}
        self.assertEqual(ir.summarize(map(json.dumps,[header,row,end]),"a"*40)["classifiableSignatures"],1)
        with self.assertRaises(ValueError):
            ir.summarize(map(json.dumps,[header,row]),"a"*40)
        with self.assertRaises(ValueError):
            ir.summarize(map(json.dumps,[header,row,{**end,"calls":2}]),"a"*40)

    def test_dashboard_capture_contract_matches_instrumentation_and_comparator(self):
        root = Path(__file__).resolve().parent.parent
        emitter = (root / "android-native/app/src/androidTest/java/my/aksara/nativeapp/VisualParityTest.kt").read_text()
        match = re.search(r'for\(name in listOf\(([^\n]+)\)\)', emitter)
        self.assertIsNotNone(match)
        self.assertEqual(tuple(re.findall(r'"([^"]+)"', match.group(1))), visual.SCREENS)
        self.assertEqual(len(visual.VIEWPORTS) * len(visual.SCREENS), 44)
        self.assertEqual(visual.CAPTURES, 124)
        self.assertIn('["CAPTURES"]', (root / "forge/visual-ci.sh").read_text())
        shell = (root / "forge/visual-offline.sh").read_text()
        match = re.search(r'for screen in (.+); do', shell)
        self.assertIsNotNone(match)
        self.assertEqual(tuple(match.group(1).split()), visual.PRESERVATION)
        comparator = (root / "android-native/visual-tests/compare-native-preservation.py").read_text()
        match = re.search(r'for screen in \(([^\n]+)\):', comparator)
        self.assertIsNotNone(match)
        self.assertEqual(tuple(re.findall(r"'([^']+)'", match.group(1))), visual.PRESERVATION)
        self.assertIn("dashboard", visual.PRESERVATION)
        self.assertNotIn("portal", visual.SCREENS)

    def test_settings_and_inspector_captures_match_instrumentation_in_both_orientations(self):
        root = Path(__file__).resolve().parent.parent
        emitter = (root / "android-native/app/src/androidTest/java/my/aksara/nativeapp/VisualParityTest.kt").read_text()
        body = emitter[emitter.index("fun captureSettingsAndInspector"):]
        names = re.search(r'for\(name in listOf\(([^\n]+)\)\)', body)
        self.assertEqual(tuple(re.findall(r'"([^"]+)"', names.group(1))), visual.ROTATED)
        self.assertEqual(re.findall(r'"(\w+)" to ActivityInfo', body), ["portrait", "landscape"])
        self.assertIn('capture("$portrait-$name-$orientation")', body)
        # Synthetic header-only fixture: a rotated capture stays in the folder of its portrait width.
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp) / "360"
            folder.mkdir()
            base = folder / "360-inspector-landscape"
            base.with_suffix(".png").write_bytes(b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + struct.pack(">II", 800, 360))
            base.with_suffix(".capture.json").write_text(json.dumps({"width": 800, "height": 360, "density": 1.0, "systemEducationVisible": False}))
            base.with_suffix(".json").write_text(json.dumps([{"tag": "", "rect": {"x": 0, "y": 0, "width": 800, "height": 360}}]))
            self.assertEqual(visual.capture(Path(tmp), 800, 360, "inspector-landscape", folder=360)["width"], 800)
            with self.assertRaises(ValueError):
                visual.capture(Path(tmp), 360, 800, "inspector-landscape")

    def test_viewport_scales_match_the_harness_and_keep_pixels_even(self):
        shell = (Path(__file__).resolve().parent / "visual-offline.sh").read_text()
        specs = [tuple(map(int, s.split())) for s in re.search(r"for spec in ((?:'[^']+' ?)+); do", shell).group(1).strip("'").split("' '")]
        self.assertEqual(specs, [(w, h, visual.SCALES.get(w, 1)) for w, h in visual.VIEWPORTS])
        self.assertTrue(all(w * s % 2 == 0 for w, h, s in specs))
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp) / "393"
            folder.mkdir()
            base = folder / "393-chat"
            base.with_suffix(".json").write_text(json.dumps([{"tag": "", "rect": {"x": 0, "y": 0, "width": 786, "height": 1704}}]))
            for width, height, density, valid in ((786, 1704, 2.0, True), (393, 852, 1.0, False), (786, 1704, 1.0, False)):
                base.with_suffix(".png").write_bytes(b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + struct.pack(">II", width, height))
                base.with_suffix(".capture.json").write_text(json.dumps({"width": width, "height": height, "density": density, "systemEducationVisible": False}))
                if valid:
                    self.assertEqual(visual.capture(Path(tmp), 393, 852, "chat")["scale"], 2)
                else:
                    with self.assertRaises(ValueError):
                        visual.capture(Path(tmp), 393, 852, "chat")

    def test_old_portal_does_not_count_as_dashboard_capture(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            folder = root / "360"
            folder.mkdir()
            (folder / "360-portal.png").write_bytes(b"legacy capture")
            with self.assertRaises(FileNotFoundError):
                visual.capture(root, 360, 800, "dashboard")

    def test_visual_parser_rejects_obstruction_and_clipping(self):
        # Deliberate synthetic header-only parser fixture, never device evidence.
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            folder=root/"360"
            folder.mkdir()
            base=folder/"360-welcome"
            base.with_suffix(".png").write_bytes(b"\x89PNG\r\n\x1a\n"+struct.pack(">I",13)+b"IHDR"+struct.pack(">II",360,800))
            meta={"width":360,"height":800,"density":1.0,"systemEducationVisible":False}
            base.with_suffix(".capture.json").write_text(json.dumps(meta))
            nodes=[{"tag":t,"rect":{"x":8,"y":10,"width":344,"height":60}} for t in visual.CRITICAL]
            base.with_suffix(".json").write_text(json.dumps(nodes))
            self.assertEqual(visual.capture(root,360,800,"welcome")["semanticsNodes"],3)
            base.with_suffix(".capture.json").write_text(json.dumps({**meta,"systemEducationVisible":True}))
            with self.assertRaises(ValueError):
                visual.capture(root,360,800,"welcome")
            base.with_suffix(".capture.json").write_text(json.dumps(meta))
            nodes[0]["rect"]["x"]=0
            base.with_suffix(".json").write_text(json.dumps(nodes))
            with self.assertRaises(ValueError):
                visual.capture(root,360,800,"welcome")


    def test_type_graph_inventory_and_scope(self):
        commit = "a" * 40
        header = {"schema": 1, "scope": "compiled JVM erased types", "commit": commit, "classes": 2}
        a = {"owner": "A", "dependencies": [{"target": "B", "kind": "field-type", "targetScanned": True}]}
        b = {"owner": "B", "dependencies": [{"target": "java/lang/Object", "kind": "extends", "targetScanned": False}]}
        footer = {"end": True, "edges": 2, "internalEdges": 1}
        rows = [header, a, b, footer]
        self.assertEqual(bytecode.summarize_types(map(json.dumps, rows), commit, 2)["internalEdges"], 1)
        with self.assertRaises(ValueError):
            bytecode.summarize_types(map(json.dumps, rows), commit, 3)
        a["dependencies"][0]["target"] = "Unknown"
        with self.assertRaises(ValueError):
            bytecode.summarize_types(map(json.dumps, rows), commit, 2)

if __name__ == "__main__":
    unittest.main()
