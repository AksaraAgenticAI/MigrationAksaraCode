#!/usr/bin/env python3
"""Check that no second product corpus returns.

Run in CI: python3 android-native/tools/sync_local_knowledge.py --check
Product knowledge itself lives in contracts/aksara-brain.json (scripts/sync-aksara-brain.cjs).
"""
from pathlib import Path

APP = Path(__file__).resolve().parents[2] / "android-native/app/src"
RETIRED = ("main/assets/aksara_local_knowledge_v2.json", "main/assets/aksara_local_module_index.json",
           "cortex/assets/cortex-local-knowledge.json", "cortex/assets/cortex-journey.json",
           "main/assets/journey.json")


def main():
    drift = [name for name in RETIRED if (APP / name).exists()]
    if drift:
        raise SystemExit("Duplicate product corpus: use contracts/aksara-brain.json instead of " + ", ".join(drift))
    print("The Shared Brain is the only product corpus")


if __name__ == "__main__":
    main()
