"""Summarize recorded GitHub job logs; no API calls or cache mutations."""
import argparse
import datetime as dt
import json
import re
from pathlib import Path

STAMP = re.compile(r"^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z)\s+(.*)$")
REUSE = re.compile(r"^Workstation reuse source: (cache|legacy-cache|artifact|none|rebuild|fresh); valid=(true|false)$")
GRADLE = re.compile(r"^BUILD (SUCCESSFUL|FAILED) in (?:(\d+)h )?(?:(\d+)m )?(?:(\d+)s)$")


def summarize(lines):
    first = last = None
    reuse = []
    gradle = []
    for line in lines:
        match = STAMP.match(line.rstrip("\r\n"))
        if not match:
            continue
        instant = dt.datetime.fromisoformat(match[1].replace("Z", "+00:00"))
        first = instant if first is None else min(first, instant)
        last = instant if last is None else max(last, instant)
        body = match[2].strip()
        hit = REUSE.fullmatch(body)
        if hit:
            reuse.append({"source": hit[1], "verified": hit[2] == "true"})
        build = GRADLE.fullmatch(body)
        if build:
            hours, minutes, seconds = (int(v or 0) for v in build.groups()[1:])
            gradle.append({"outcome": build[1].lower(),
                           "duration_seconds": 3600 * hours + 60 * minutes + seconds})
    return {"log_span_seconds": round((last - first).total_seconds(), 3) if first is not None else None,
            "workstation_reuse_receipts": reuse,
            "gradle_builds": gradle}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--commit", required=True)
    parser.add_argument("--run", required=True, type=int)
    for name in ("workstation", "cortex", "release"):
        parser.add_argument("--" + name, required=True, type=Path)
    args = parser.parse_args()
    if not re.fullmatch(r"[a-f0-9]{40}", args.commit) or args.run <= 0:
        parser.error("Expected immutable commit SHA and positive GitHub run ID")
    report = {"commit": args.commit, "run_id": args.run,
              "method": "Timestamped log span, not billed or queued time; missing measurements remain null.",
              "jobs": {}}
    for name in ("workstation", "cortex", "release"):
        with getattr(args, name).open(encoding="utf-8", errors="replace") as handle:
            report["jobs"][name] = summarize(handle)
    print(json.dumps(report, indent=2))
