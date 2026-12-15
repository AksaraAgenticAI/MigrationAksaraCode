"""Extract commit-bound evidence from the actual Forge product JVM tests, not model responses."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

CLASS = "my.aksara.nativeapp.feature.chat.ForgeProductConformanceTest"
CASES = {
    "canonicalMemoryCapacityRetrievalAndDeletionFixtures": "canonical-memory-lifecycle",
    "livingMemoryE5AndOwnerControlFixtures": "living-memory-e5-owner-control",
    "providerHardEvidenceOverridesStaleOnlineLabel": "provider-health",
    "latestRefreshGateMatchesSequentialOwnershipModel": "refresh-ownership",
    "archiveMergeRetainsStableIdsOrderAndLatestVersions": "session-archive",
    "resumedArchiveInsertsNewTurnsBeforeNextSession": "session-continuity",
    "resumedArchiveAtEndRetainsUpdatesAndFirstNewVersion": "session-continuity",
    "concurrentRefreshOwnershipRejectsAllStaleIds": "concurrent-refresh",
    "intelligenceRoutingAndRecallOfflineCases": "offline-intelligence",
    "retainedHistoryRetrievalAndPrivacyCases": "retained-history-recall",
    "relevantContextSurvivesVerboseRecentExchange": "context-budget",
    "sensitiveInputNeverWidensPublicRoutingOrReflection": "routing-learning-privacy",
    "evidenceGraphRejectsUnreportedSourceAndEmptyOverlap": "evidence-provenance",
    "durableRecoveryNeverRequeuesStartedWorkOrTrustsMissingArtifacts": "durable-recovery",
    "localGenerativeHistoryRemainsPrivate": "local-generative-privacy",
}

def collect(raw):
    root = ET.fromstring(raw)
    rows = {}
    for case in root.iter("testcase"):
        if case.get("classname") != CLASS:
            continue
        name = case.get("name")
        if name not in CASES or name in rows:
            raise ValueError("unexpected or duplicate product test")
        if case.find("failure") is not None or case.find("error") is not None:
            status = "failed"
        elif case.find("skipped") is not None:
            status = "skipped"
        else:
            status = "passed"
        rows[name] = status
    return [
        {"id": name, "domain": domain, "status": rows.get(name, "missing")}
        for name, domain in CASES.items()
    ]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("xml", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    repo = Path(__file__).resolve().parent.parent
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()
    raw = args.xml.read_bytes()
    rows = collect(raw)
    report = {"schema": 1, "commit": commit, "suite": CLASS,
              "sourceSha256": hashlib.sha256(raw).hexdigest(),
              "cases": rows, "passed": all(r["status"] == "passed" for r in rows),
              "limitations": ["Actual JVM product contracts only, not LLM/provider inference.",
                              "Bounded sequential and concurrent ownership checks, not proof of every schedule.",
                              "Commit is the executing checkout; XML freshness requires a clean CI run."]}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    if not report["passed"]:
        raise SystemExit("Missing, skipped or failed Forge product conformance test")

if __name__ == "__main__":
    main()
