#!/usr/bin/env python3
"""Render a human-reviewable license index from a CycloneDX JSON SBOM."""
import json
import pathlib
import sys

source = pathlib.Path(sys.argv[1])
target = pathlib.Path(sys.argv[2])
bom = json.loads(source.read_text(encoding="utf-8"))
components = sorted(bom.get("components", []), key=lambda c: (c.get("name", "").lower(), c.get("version", "")))
lines = [
    "# Aksara Android Third-Party License Index",
    "",
    "Generated from the resolved CycloneDX SBOM. This is an inventory for review, not legal clearance and not a substitute for required upstream license texts/notices.",
    "",
    "| Component | Version | Declared license metadata | Package URL |",
    "|---|---|---|---|",
]
missing = []
for component in components:
    licenses = component.get("licenses") or []
    labels = []
    for entry in licenses:
        lic = entry.get("license", {})
        expr = entry.get("expression")
        labels.append(expr or lic.get("id") or lic.get("name") or lic.get("url") or "unspecified")
    if not labels:
        missing.append(component.get("name", "unknown"))
        labels = ["**MISSING: manual review required**"]
    name = component.get("name", "unknown").replace("|", "\\|")
    version = component.get("version", "unspecified").replace("|", "\\|")
    purl = component.get("purl", "").replace("|", "\\|")
    lines.append(f"| {name} | {version} | {', '.join(labels)} | {purl} |")
lines += ["", f"Components inventoried: **{len(components)}**", f"Components without license metadata: **{len(missing)}**"]
if missing:
    lines += ["", "## Missing license metadata", ""] + [f"- {name}" for name in missing]
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(f"Indexed {len(components)} components; {len(missing)} require manual license review")
