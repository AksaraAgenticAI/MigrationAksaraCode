"""Negative tests for Forge evidence parsers; no provider or emulator access."""
import importlib.util
import json
from pathlib import Path
import unittest

def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

bytecode = load("bytecode-summary")
product = load("product-evidence")

class EvidenceTests(unittest.TestCase):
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

if __name__ == "__main__":
    unittest.main()
