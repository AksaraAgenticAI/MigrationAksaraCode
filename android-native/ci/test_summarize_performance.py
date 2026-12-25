import json
import tempfile
import unittest
from pathlib import Path

from summarize_performance import summary


def start(name, *runs):
    return {"name": name, "metrics": {"timeToInitialDisplayMs": {"runs": list(runs)}}}


class SummaryTest(unittest.TestCase):
    def test_compares_medians_and_keeps_missing_measurements_missing(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            for side, cost in (("base", 4e6), ("head", 3e6)):
                for sample in (1, 2):
                    (folder / f"reply-{side}-1-{sample}.json").write_text(json.dumps({
                        "markdown": {"mainCpuNsPerUpdate": cost}, "prose": {"mainCpuNsPerUpdate": cost / 2}, "scrollMainCpuNs": cost}))
            frames = {"name": "motion", "metrics": {}, "sampledMetrics": {"frameDurationCpuMs": {"runs": [[4, 6], [5, 50]]}}}
            (folder / "base-x-benchmarkData.json").write_text(json.dumps({"benchmarks": [start("cold", 1000)]}))
            (folder / "head-x-benchmarkData.json").write_text(json.dumps(
                {"benchmarks": [start("cold", 900, 1000, 1100), start("coldCompiled", 500), frames]}))
            result = summary(folder)
        self.assertEqual(-25.0, result["markdownUpdateMs"]["changePercent"])
        self.assertEqual(2.0, result["proseUpdateMs"]["base"]["p50"])
        self.assertEqual({"samples": 3, "p50": 1000, "p95": 1100}, result["cold"]["head"])
        self.assertEqual(0.0, result["cold"]["changePercent"])
        self.assertIsNone(result["coldCompiled"]["base"])
        self.assertIsNone(result["coldCompiled"]["changePercent"])
        self.assertEqual({"samples": 4, "p50": 5.5, "p95": 50}, result["motion"]["head"])


if __name__ == "__main__":
    unittest.main()
