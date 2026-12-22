#!/usr/bin/env python3
"""Validate the bundled Beyond the Code chapters and that no second product corpus returns.

Run in CI: python3 android-native/tools/sync_local_knowledge.py --check
Product knowledge itself lives in contracts/aksara-brain.json (scripts/sync-aksara-brain.cjs).
"""
import json
from pathlib import Path

APP = Path(__file__).resolve().parents[2] / "android-native/app/src"
ASSETS = APP / "main/assets"
RETIRED = ("main/assets/aksara_local_knowledge_v2.json", "main/assets/aksara_local_module_index.json",
           "cortex/assets/cortex-local-knowledge.json", "cortex/assets/cortex-journey.json")


def main():
    journey = json.loads((ASSETS / "journey.json").read_text(encoding="utf-8"))
    if len(journey) != 30 or len({row["question"] for row in journey}) != 30:
        raise SystemExit("Beyond the Code must have exactly 30 distinct chapters")
    if "Shaiful Ridhwan" not in journey[1]["answer"]:
        raise SystemExit("The Developer chapter must name the developer")
    if any("shaiful" in (row["question"] + row["answer"]).lower() for i, row in enumerate(journey) if i != 1):
        raise SystemExit("Only The Developer chapter names the developer")
    drift = [name for name in RETIRED if (APP / name).exists()]
    if drift:
        raise SystemExit("Duplicate product corpus: use contracts/aksara-brain.json instead of " + ", ".join(drift))
    print("Beyond the Code chapters valid; the Shared Brain is the only product corpus")


if __name__ == "__main__":
    main()
