#!/usr/bin/env python3
"""Fill only reviewed, exact-coordinate missing Maven license metadata in CycloneDX."""
import json
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
EVIDENCE = HERE / "license-evidence"
APACHE = HERE.parent / "app/src/main/assets/licenses/Apache-2.0.txt"
# These coordinates failed strict CycloneDX attribution after the native integrations.
# Do not match a package name alone, substitute a different version, or override a
# declared upstream license. Sources are the exact releases/revision reviewed.
REVIEWED = {
    ("com.github.lisawray.groupie", "groupie-viewbinding", "2.10.1"): (
        "MIT", EVIDENCE / "groupie-2.10.1-MIT.txt",
        "https://github.com/lisawray/groupie/blob/2.10.1/LICENSE.md", ""),
    ("com.github.TeamNewPipe", "nanojson", "e9d656ddb49a412a5a0a5d5ef20ca7ef09549996"): (
        "Apache-2.0", APACHE,
        "https://github.com/TeamNewPipe/nanojson/blob/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996/src/main/java/com/grack/nanojson/JsonParser.java",
        "Copyright 2011 The nanojson Authors"),
    ("cz.adaptech.tesseract4android", "tesseract4android", "4.9.0"): (
        "Apache-2.0", EVIDENCE / "tesseract4android-4.9.0-Apache-2.0.txt",
        "https://github.com/adaptech-cz/Tesseract4Android/blob/4.9.0/LICENSE",
        "Copyright 2019 Adaptech s.r.o., Robert Pösel"),
}


def repair(bom):
    count = 0
    for component in bom.get("components", []):
        key = tuple(component.get(field) for field in ("group", "name", "version"))
        if component.get("licenses") or key not in REVIEWED:
            continue
        identifier, path, url, notice = REVIEWED[key]
        text = path.read_text(encoding="utf-8")
        if not text.strip():
            raise ValueError(f"Empty reviewed license text: {path}")
        if notice:
            text = notice + "\n\n" + text
        component["licenses"] = [{"license": {"id": identifier, "url": url,
            "text": {"contentType": "text/plain", "content": text}}}]
        component.setdefault("properties", []).append({
            "name": "aksara:license-evidence", "value": url})
        count += 1
    return count


def main():
    path = pathlib.Path(sys.argv[1])
    bom = json.loads(path.read_text(encoding="utf-8"))
    count = repair(bom)
    if count:
        path.write_text(json.dumps(bom, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Added {count} exact-coordinate upstream license records; unknown gaps remain strict.")


if __name__ == "__main__":
    main()
