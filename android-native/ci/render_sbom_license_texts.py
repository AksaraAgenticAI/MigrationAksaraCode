#!/usr/bin/env python3
"""Bundle all CycloneDX-embedded Android dependency license texts with source references."""
from __future__ import annotations

import base64
import hashlib
import json
import pathlib
import re
import sys
from collections import defaultdict

source = pathlib.Path(sys.argv[1])
target = pathlib.Path(sys.argv[2])
bom = json.loads(source.read_text(encoding="utf-8"))
components = sorted(bom.get("components", []), key=lambda item: (item.get("name", "").lower(), item.get("version", "")))
termux_library_overrides = {"terminal-emulator", "terminal-view"}
termux_license_source = "https://github.com/termux/termux-app/blob/v0.118.0/LICENSE.md"
apache_license_path = pathlib.Path(__file__).parents[1] / "app/src/main/assets/licenses/Apache-2.0.txt"
apache_license_text = apache_license_path.read_text(encoding="utf-8")
aksara_license_path = pathlib.Path(__file__).parents[1] / "app/src/main/assets/licenses/AKSARA-MIT.txt"
aksara_license_text = aksara_license_path.read_text(encoding="utf-8")
licenses = apache_license_path.parent
# Integrated applications are modules of this build but keep their upstream licence.
integrated = {
    "warden": ("GPL-3.0", "GPL-3.0.txt", "https://github.com/sammyZi/warden"),
    "newpipe": ("GPL-3.0-or-later", "GPL-3.0.txt", "https://github.com/TeamNewPipe/NewPipe"),
    "concat": ("AGPL-3.0-or-later", "AGPL-3.0.txt", "https://github.com/jub0t/concat"),
    "episteme": ("AGPL-3.0-only", "AGPL-3.0.txt", "https://github.com/Aryan-Raj3112/episteme"),
    "mochy": ("GPL-3.0", "GPL-3.0.txt", "https://github.com/realidkroo/mochy-music"),
}
# Published without licence metadata; read from the upstream source of the same version.
undeclared = {
    ("com.github.lisawray.groupie", "groupie-viewbinding", "2.10.1"): (
        "MIT", pathlib.Path(__file__).parent / "sbom-metadata/licenses/groupie-MIT.txt",
        "https://github.com/lisawray/groupie/blob/2.10.1/LICENSE.md"),
    ("com.github.TeamNewPipe", "nanojson", "e9d656ddb49a412a5a0a5d5ef20ca7ef09549996"): (
        "Apache-2.0", apache_license_path,
        "https://github.com/TeamNewPipe/nanojson/blob/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996/src/main/java/com/grack/nanojson/JsonParser.java"),
    ("cz.adaptech.tesseract4android", "tesseract4android", "4.9.0"): (
        "Apache-2.0", apache_license_path,
        "https://github.com/adaptech-cz/Tesseract4Android/blob/4.9.0/LICENSE"),
}
bundles = {}
references = []
missing = []

def add_known(license_name, path, origin, user):
    text = path.read_text(encoding="utf-8")
    key = (license_name, hashlib.sha256(text.encode("utf-8")).hexdigest())
    bundle = bundles.setdefault(key, {"name": license_name, "text": text, "used_by": set()})
    bundle["used_by"].add(user)
    bundle.setdefault("sources", set()).add(origin)

for component in components:
    name = component.get("name", "unknown")
    version = component.get("version", "unspecified")
    purl = component.get("purl", "")
    if purl.startswith("pkg:maven/AksaraNative"):
        owner = next((part for part in re.split(r"[./@:?]", purl.removeprefix("pkg:maven/")) if part in integrated), None)
        if owner:
            license_name, file, origin = integrated[owner]
            add_known(license_name, licenses / file, origin, (name, version, purl))
            continue
        key = ("MIT (Aksara-owned)", hashlib.sha256(aksara_license_text.encode("utf-8")).hexdigest())
        bundle = bundles.setdefault(key, {"name": "MIT (Aksara-owned)", "text": aksara_license_text, "used_by": set(), "sources": set()})
        bundle["used_by"].add((name, version, purl))
        continue
    license_entries = component.get("licenses") or []
    known = undeclared.get((component.get("group"), name, version))
    if not license_entries and known:
        add_known(*known, (name, version, purl))
        continue
    if not license_entries:
        missing.append(f"{name}@{version}:no-license-metadata")
        continue
    for entry in license_entries:
        license_data = entry.get("license") or {}
        expression = entry.get("expression")
        license_name = license_data.get("id") or license_data.get("name") or expression or "unspecified"
        text_data = license_data.get("text") or {}
        raw = text_data.get("content")
        if raw:
            if text_data.get("encoding") == "base64":
                text = base64.b64decode(raw, validate=True).decode("utf-8", errors="strict")
            else:
                text = raw
            digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
            key = (license_name, digest)
            bundle = bundles.setdefault(key, {"name": license_name, "text": text, "used_by": set()})
            bundle["used_by"].add((name, version, purl))
            # For reviewed missing metadata preserve the exact upstream evidence alongside the text.
            url = license_data.get("url")
            if url and any(prop.get("name") == "aksara:license-evidence" and prop.get("value") == url
                           for prop in component.get("properties", [])):
                bundle.setdefault("sources", set()).add(url)
        elif license_data.get("url"):
            references.append((name, version, license_name, license_data["url"], purl))
        elif component.get("group") == "com.termux.termux-app" and name in termux_library_overrides:
            key = ("Apache-2.0", hashlib.sha256(apache_license_text.encode("utf-8")).hexdigest())
            bundle = bundles.setdefault(key, {"name": "Apache-2.0", "text": apache_license_text, "used_by": set(), "sources": set()})
            bundle["used_by"].add((name, version, purl))
            bundle["sources"].add(termux_license_source)
        else:
            missing.append(f"{name}@{version}:{license_name}")

if missing:
    raise SystemExit("License text/source missing for components: " + ", ".join(sorted(set(missing))))

lines = [
    "AKSARA ANDROID THIRD-PARTY LICENSE TEXTS",
    "Generated from the resolved Android CycloneDX SBOM. Preserve the license text and the associated upstream package attribution.",
    "This file is an attribution bundle, not legal advice or legal clearance.",
    "",
    f"Resolved components: {len(components)}",
    f"Distinct embedded license texts: {len(bundles)}",
    f"Upstream terms references without embedded text: {len(references)}",
    "",
]
for (license_name, _digest), bundle in sorted(bundles.items(), key=lambda item: item[0][0].lower()):
    lines += [
        "=" * 78,
        f"LICENSE: {license_name}",
        "USED BY:",
    ]
    for name, version, purl in sorted(bundle["used_by"]):
        lines.append(f"- {name} {version} | {purl}")
    for url in sorted(bundle.get("sources", set())):
        lines.append(f"UPSTREAM ATTRIBUTION SOURCE: {url}")
    lines += ["", "FULL LICENSE TEXT:", bundle["text"].rstrip(), ""]
for name, version, license_name, url, purl in sorted(references):
    lines += [
        "=" * 78,
        f"UPSTREAM TERMS REFERENCE: {license_name}",
        f"PACKAGE: {name} {version}",
        f"PACKAGE URL: {purl}",
        f"OFFICIAL SOURCE: {url}",
        "The CycloneDX metadata does not embed the full terms text. Review the current upstream terms before distribution.",
        "",
    ]

target.parent.mkdir(parents=True, exist_ok=True)
target.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(
    f"Bundled {len(bundles)} embedded license texts for {len(components)} components; "
    f"{len(references)} components retain official upstream terms references; "
    f"{len(missing)} unresolved."
)
