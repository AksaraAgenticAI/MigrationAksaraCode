import json
import tempfile
import unittest
from pathlib import Path

from summarize_performance import summary


class SummaryTest(unittest.TestCase):
    def test_compares_medians_and_keeps_missing_measurements_missing(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            for side, cost in (("base", 4e6), ("head", 3e6)):
                for sample in (1, 2):
                    (folder / f"reply-{side}-1-{sample}.json").write_text(json.dumps({
                        "markdown": {"mainCpuNsPerUpdate": cost}, "prose": {"mainCpuNsPerUpdate": cost / 2}, "scrollMainCpuNs": cost}))
            (folder / "startup-head-x-benchmarkData.json").write_text(json.dumps(
                {"benchmarks": [{"metrics": {"timeToInitialDisplayMs": {"runs": [900, 1000, 1100]}}}]}))
            (folder / "startup-uncompiled-x-benchmarkData.json").write_text(json.dumps(
                {"benchmarks": [{"metrics": {"timeToInitialDisplayMs": {"runs": [1500]}}}]}))
            result = summary(folder)
        self.assertEqual(-25.0, result["markdownUpdateMs"]["changePercent"])
        self.assertEqual(2.0, result["proseUpdateMs"]["baseMedian"])
        self.assertEqual([], result["coldStartMs"]["base"])
        self.assertEqual([900, 1000, 1100], result["coldStartMs"]["head"])
        self.assertIsNone(result["coldStartMs"]["changePercent"])
        self.assertEqual([1500], result["coldStartWithoutProfileMs"])


if __name__ == "__main__":
    unittest.main()
