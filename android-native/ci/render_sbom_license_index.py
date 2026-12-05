#!/usr/bin/env python3
"""Render a reviewable license/notice index from a CycloneDX JSON SBOM."""
import json
import pathlib
import sys

source = pathlib.Path(sys.argv[1])
target = pathlib.Path(sys.argv[2])
bom = json.loads(source.read_text(encoding="utf-8"))
components = sorted(bom.get("components", []), key=lambda c: (c.get("name", "").lower(), c.get("version", "")))
project_owned = []
missing_metadata = []
missing_text = []
lines = [
    "# Aksara Android Third-Party License Index",
    "",
    "Generated from the resolved CycloneDX SBOM. CycloneDX-embedded license text is retained in the JSON artifact. This index is an inventory, not legal clearance or a substitute for reviewing upstream attribution, source-offer and redistribution obligations.",
    "",
    "| Component | Version | Declared license | License text in SBOM | Upstream source | Package URL |",
    "|---|---|---|---|---|---|",
]
for component in components:
    name = component.get("name", "unknown")
    version = component.get("version", "unspecified")
    purl = component.get("purl", "")
    source_urls = []
    if purl.startswith("pkg:maven/AksaraNative"):
        labels = ["MIT (Aksara-owned module; see repository LICENSE)"]
        text_status = "Root license applies"
        project_owned.append(name)
    else:
        termux_apache_override = (
            component.get("group") == "com.termux.termux-app"
            and name in {"terminal-emulator", "terminal-view"}
            and version == "0.118.0"
        )
        licenses = component.get("licenses") or []
        labels = []
        text_present = False
        for entry in licenses:
            lic = entry.get("license") or {}
            expr = entry.get("expression")
            labels.append(expr or lic.get("id") or lic.get("name") or lic.get("url") or "unspecified")
            if lic.get("url"):
                source_urls.append(lic["url"])
            if lic.get("text", {}).get("content"):
                text_present = True
        if termux_apache_override:
            labels = ["Apache-2.0 (Termux terminal-library exception)"]
            source_urls = ["https://github.com/termux/termux-app/blob/v0.118.0/LICENSE.md"]
            text_status = "Bundled separately in THIRD-PARTY-LICENSES.txt"
        else:
            if not labels:
                missing_metadata.append(f"{name}@{version}")
                labels = ["MISSING: manual review required"]
            if labels and not text_present:
                source_hint = f"; upstream: {', '.join(sorted(set(source_urls)))}" if source_urls else ""
                missing_text.append(f"{name}@{version} ({', '.join(labels)}){source_hint}")
            text_status = "Embedded" if text_present else "Not embedded; obtain/review upstream notice"
    safe_sources = "<br>".join(f"[upstream]({url.replace('|', '%7C')})" for url in sorted(set(source_urls)))
    safe_name = name.replace("|", "\\|")
    safe_version = version.replace("|", "\\|")
    safe_purl = purl.replace("|", "\\|")
    lines.append(f"| {safe_name} | {safe_version} | {', '.join(labels)} | {text_status} | {safe_sources} | {safe_purl} |")
external_count = len(components) - len(project_owned)
if source.name == "rust-bom.json":
    lines += [
        "",
        "Full upstream license texts for Rust crates are generated separately with cargo-about and packaged in the Android app at assets/licenses/THIRD-PARTY-RUST-LICENSES.html.",
    ]
lines += [
    "",
    f"Components inventoried: **{len(components)}**",
    f"Aksara-owned Gradle modules: **{len(project_owned)}** (MIT under repository LICENSE)",
    f"External components: **{external_count}**",
    f"External components without declared license metadata: **{len(missing_metadata)}**",
    f"External components without embedded license text: **{len(missing_text)}**",
]
if missing_metadata:
    lines += ["", "## Missing external license metadata", ""] + [f"- {item}" for item in missing_metadata]
if missing_text:
    lines += ["", "## Upstream notice text still requiring manual review", ""] + [f"- {item}" for item in missing_text]
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(f"Indexed {len(components)} components ({external_count} external); {len(missing_metadata)} missing license metadata; {len(missing_text)} missing embedded license text")
