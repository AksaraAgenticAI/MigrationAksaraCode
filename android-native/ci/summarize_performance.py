"""Head against base from one emulator, as recorded by forge/performance-ci.sh. A missing measurement stays missing."""
import json
import math
import statistics
import sys
from pathlib import Path


def replies(folder, side):
    """Main-thread CPU time in milliseconds for each sample of the reply fixture."""
    rows = [json.loads(path.read_text()) for path in sorted(folder.glob(f"reply-{side}-*.json"))]
    return {
        "markdownUpdateMs": [row["markdown"]["mainCpuNsPerUpdate"] / 1e6 for row in rows],
        "proseUpdateMs": [row["prose"]["mainCpuNsPerUpdate"] / 1e6 for row in rows],
        "scrollMs": [row["scrollMainCpuNs"] / 1e6 for row in rows],
    }


def benchmarks(folder, side):
    """Every sample of every benchmark: milliseconds to the first frame, or CPU milliseconds of a frame."""
    samples = {}
    for path in sorted(folder.glob(f"{side}-*benchmarkData.json")):
        for benchmark in json.loads(path.read_text())["benchmarks"]:
            starts = benchmark["metrics"].get("timeToInitialDisplayMs", {}).get("runs")
            frames = benchmark.get("sampledMetrics", {}).get("frameDurationCpuMs", {}).get("runs")
            samples[benchmark["name"]] = starts or [value for run in frames or [] for value in run]
    return samples


def spread(values):
    if not values:
        return None
    ordered = sorted(values)
    return {"samples": len(ordered), "p50": round(statistics.median(ordered), 2),
            "p95": round(ordered[math.ceil(len(ordered) * .95) - 1], 2)}


def summary(folder):
    result = {}
    base, head = ({**replies(folder, side), **benchmarks(folder, side)} for side in ("base", "head"))
    for name in sorted({*base, *head}):
        before, after = spread(base.get(name)), spread(head.get(name))
        result[name] = {"base": before, "head": after, "changePercent":
                        round((after["p50"] / before["p50"] - 1) * 100, 1) if before and after and before["p50"] else None}
    return result


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    report = {"method": "One x86_64 emulator with a software GPU. The debug build for replies, the benchmark build for cold "
                        "starts and frames. For comparing head with base only; not the speed of a phone.", **summary(folder)}
    (folder / "summary.json").write_text(json.dumps(report, indent=2))
    print("AKSARA_PERFORMANCE_COMPARISON=" + json.dumps(report))
