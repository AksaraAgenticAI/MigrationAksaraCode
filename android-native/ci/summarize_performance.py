"""Head against base from one emulator, as recorded by forge/performance-ci.sh. A missing measurement stays missing."""
import json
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


def startup(folder, name):
    samples = []
    for path in sorted(folder.glob(f"startup-{name}-*benchmarkData.json")):
        for benchmark in json.loads(path.read_text())["benchmarks"]:
            samples += benchmark["metrics"].get("timeToInitialDisplayMs", {}).get("runs", [])
    return samples


def summary(folder):
    base, head = replies(folder, "base"), replies(folder, "head")
    rows = {name: (base[name], head[name]) for name in base}
    rows["coldStartMs"] = (startup(folder, "base"), startup(folder, "head"))
    result = {}
    for name, (before, after) in rows.items():
        middle = [statistics.median(values) if values else None for values in (before, after)]
        result[name] = {"base": before, "head": after, "baseMedian": middle[0], "headMedian": middle[1],
                        "changePercent": round((middle[1] / middle[0] - 1) * 100, 1) if None not in middle and middle[0] else None}
    result["coldStartWithoutProfileMs"] = startup(folder, "uncompiled")
    return result


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    report = {"method": "One x86_64 emulator with a software GPU. The debug build for replies, the benchmark build for cold "
                        "starts. For comparing head with base only; not the speed of a phone.", **summary(folder)}
    (folder / "summary.json").write_text(json.dumps(report, indent=2))
    print("AKSARA_PERFORMANCE_COMPARISON=" + json.dumps(report))
