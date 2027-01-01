"""Verify actual installed-module Forge evidence; no synthetic screenshot accepted as QA."""
import hashlib
import json
import re
import struct
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MODULES = ("music", "streaming", "editor", "browser", "firewall")
HOST_ROUTES = ("studio", "today", "crypto", "gutenberg", "philosophy", "writing", "literature")
PHASES = ("light", "ivory", "dark", "ivory-return", "light-return", "light-cold", "dark-cold", "automatic-ink-restart", "automatic-ink-restart-icon")
FLAT_LIGHT_PHASES = ("light", "light-return", "light-cold")
# Android Color.toArgb() writes signed Ints. Keep this independent from the
# APK's pass flag; the parser fixture also guards parity with AksaraPalette.
LIGHT_SURFACE_ARGB = frozenset(v - (1 << 32) for v in (0xFFF5F1EB, 0xFFFFFCF8, 0xFFE9E2D9, 0xFFD1C6B8))


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def capture(folder, name):
    png, xml = folder / (name + ".png"), folder / (name + ".xml")
    with png.open("rb") as file:
        header = file.read(24)
    if len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        raise ValueError("Missing or invalid actual PNG: " + name)
    width, height = struct.unpack(">II", header[16:24])
    if min(width, height) < 100:
        raise ValueError("Unexpected capture dimensions: " + name)
    nodes = ET.parse(xml).getroot()
    if not list(nodes.iter("node")):
        raise ValueError("Missing real UI hierarchy: " + name)
    return {"capture": name, "pngSha256": digest(png), "hierarchySha256": digest(xml),
            "width": width, "height": height}


def manifest(folder):
    result = {"schema": 1, "ordinaryForegroundProbes": [], "dashboardCaptures": [],
              "limitations": ["Real APK UI in disposable offline emulator, not physical device.",
                              "Probe tests selected ordinary labels only; screenshots require visual review of other icons, typography and media/semantic colors.",
                              "Activity recreation, navigation, theme refresh and force-stopped disposable APK restart across Light, Dark and Glass are tested; not a physical device.",
                              "All dashboard routes captured; actual network media rows are not inferred from offline capture."]}
    probes = [(m, p) for m in MODULES for p in PHASES] + [("sara", "ivory")]
    required_receipts = {f"andromeda-{module}-{phase}.appearance.json" for module, phase in probes}
    actual_receipts = {receipt.name for receipt in folder.glob("andromeda-*.appearance.json")}
    if required_receipts != actual_receipts:
        raise ValueError(f"Appearance receipt phase mismatch: missing {sorted(required_receipts - actual_receipts)}, unexpected {sorted(actual_receipts - required_receipts)}")
    for module, phase in probes:
        name = f"andromeda-{module}-{phase}"
        row = capture(folder, name)
        receipt = folder / (name + ".appearance.json")
        meta = json.loads(receipt.read_text())
        if (meta.get("module"), meta.get("phase"), meta.get("width"), meta.get("height")) != (
                module, phase, row["width"], row["height"]):
            raise ValueError("Mismatched probe identity: " + name)
        if not meta.get("label") or meta.get("passed") is not True or meta.get("expectedDarkInk") is not (phase not in ("dark", "dark-cold")) or meta.get("expectedBlueInk") is not False:
            raise ValueError("Ordinary foreground probe failed: " + name)
        left, top, right, bottom = (meta[k] for k in ("left", "top", "right", "bottom"))
        if not (0 <= left < right <= row["width"] and 0 <= top < bottom <= row["height"]):
            raise ValueError("Invalid label bounds: " + name)
        area = (right-left)*(bottom-top)
        counts = [meta[k] for k in ("darkGlyphPixels", "lightGlyphPixels", "warmBackgroundPixels", "blueGlyphPixels")]
        if any(type(v) is not int or not 0 <= v <= area for v in counts):
            raise ValueError("Invalid measured pixel counts: " + name)
        dark, light, warm, blue = counts
        enough = max(5, area//500)
        measured = meta.get("readablePixels")
        if phase in FLAT_LIGHT_PHASES:
            background = meta.get("backgroundArgb")
            readable_dark = meta.get("readableDarkGlyphPixels")
            valid = (type(background) is int and background in LIGHT_SURFACE_ARGB
                     and meta.get("approvedLightSurface") is True
                     and type(readable_dark) is int and enough <= readable_dark <= dark
                     and type(measured) is int and readable_dark <= measured)
        else:
            valid=light>=enough if phase in ("dark","dark-cold") else dark>=enough and warm>=enough and dark>=light
        if phase.startswith("automatic-ink-restart"):
            valid = valid and blue < enough  # obsolete blue swatch must not produce meaningful glyph cores
        minimum = 3 if phase.endswith("-icon") else 4.5
        if (type(measured) is not int or not 0 <= measured <= area or
                meta.get("minimumContrast") != minimum or not 0 <= meta.get("backgroundLuminance", -1) <= 1 or
                measured < enough):
            raise ValueError("Reported contrast probe does not meet defined rule: " + name)
        if meta["requiredPixels"] != enough or not valid:
            raise ValueError("Reported contrast probe does not meet defined rule: " + name)
        row.update({"probe": meta, "receiptSha256": digest(receipt)})
        result["ordinaryForegroundProbes"].append(row)
    # The intentionally attenuated Editor subtitle is not a full-white label.
    # Its separate measured contrast must still pass and refer to the same image.
    caption = folder / "andromeda-editor-dark-caption.contrast.json"
    meta = json.loads(caption.read_text())
    row = next(p for p in result["ordinaryForegroundProbes"] if p["capture"] == "andromeda-editor-dark")
    left, top, right, bottom = (meta[k] for k in ("left", "top", "right", "bottom"))
    if not (0 <= left < right <= row["width"] and 0 <= top < bottom <= row["height"]):
        raise ValueError("Invalid Editor dark caption bounds")
    area = (right-left)*(bottom-top)
    readable = meta["readablePixels"]
    if (meta.get("label") != "Powered By Concat" or meta.get("passed") is not True
            or meta.get("minimumContrast") != 4.5 or not 0 <= meta["backgroundLuminance"] < .1
            or type(readable) is not int or not max(5, area//500) <= readable <= area
            or meta["requiredPixels"] != max(5, area//500)):
        raise ValueError("Editor dark caption contrast failed")
    result["editorDarkCaption"] = {"probe": meta, "receiptSha256": digest(caption),
                                   "pngSha256": row["pngSha256"], "hierarchySha256": row["hierarchySha256"]}
    for label in [f"open-{m}" for m in MODULES] + [f"page-{m}" for m in HOST_ROUTES] + [
            f"page-{m}-{theme}" for m in HOST_ROUTES for theme in ("light","dark","default")]:
        result["dashboardCaptures"].append(capture(folder, label))
    return result


if __name__ == "__main__":
    folder, output = map(Path, sys.argv[1:])
    with output.open("x") as file:
        json.dump(manifest(folder), file, indent=2)
        file.write("\n")
