#!/usr/bin/env python3
"""Generate deterministic, local provider monogram resources (no network access)."""
import argparse
import hashlib
import json
import os
import struct
import zlib

# These are intentionally neutral monograms, not third-party brand logos.
# Each color and glyph is reviewed source data; all pixels are generated locally.
PROVIDERS = {
    "gemini": ("G", (66, 133, 244)),
    "groq": ("G", (20, 20, 20)),
    "workers_ai": ("W", (243, 128, 32)),
    "openrouter": ("O", (112, 72, 232)),
    "sealion": ("S", (0, 128, 112)),
    "crowllm": ("C", (48, 88, 128)),
    "apisfreellm": ("A", (70, 116, 176)),
    "kilo": ("K", (42, 42, 48)),
    "ai_horde": ("H", (92, 112, 140)),
}
GLYPHS = {
    "A": ("01110","10001","10001","11111","10001","10001","10001"),
    "C": ("01111","10000","10000","10000","10000","10000","01111"),
    "G": ("01111","10000","10000","10111","10001","10001","01111"),
    "H": ("10001","10001","10001","11111","10001","10001","10001"),
    "K": ("10001","10010","10100","11000","10100","10010","10001"),
    "O": ("01110","10001","10001","10001","10001","10001","01110"),
    "S": ("01111","10000","10000","01110","00001","00001","11110"),
    "W": ("10001","10001","10001","10101","10101","10101","01010"),
}
SIZE = 64
SCALE = 6
WHITE = (255, 255, 255, 255)

def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)

def make_png(letter, color):
    pixels = [[(0, 0, 0, 0) for _ in range(SIZE)] for _ in range(SIZE)]
    # Rounded-square silhouette, generated deterministically without external assets.
    for y in range(SIZE):
        for x in range(SIZE):
            dx = max(8 - x, 0, x - (SIZE - 9))
            dy = max(8 - y, 0, y - (SIZE - 9))
            if dx * dx + dy * dy <= 64:
                pixels[y][x] = (*color, 255)
    glyph = GLYPHS[letter]
    width, height = 5 * SCALE, 7 * SCALE
    ox, oy = (SIZE - width) // 2, (SIZE - height) // 2
    for gy, row in enumerate(glyph):
        for gx, bit in enumerate(row):
            if bit == "1":
                for yy in range(oy + gy * SCALE, oy + (gy + 1) * SCALE):
                    for xx in range(ox + gx * SCALE, ox + (gx + 1) * SCALE):
                        pixels[yy][xx] = WHITE
    raw = b"".join(b"\x00" + b"".join(bytes(px) for px in row) for row in pixels)
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", header)
            + png_chunk(b"IDAT", zlib.compress(raw, 9)) + png_chunk(b"IEND", b""))

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    drawable = os.path.join(args.output, "drawable-nodpi")
    values = os.path.join(args.output, "values")
    os.makedirs(drawable, exist_ok=True)
    os.makedirs(values, exist_ok=True)
    availability = []
    manifest = {"format": 1, "source": "generated-local", "generator": "tools/bundle_provider_favicons.py", "providers": {}}
    for provider, (letter, color) in PROVIDERS.items():
        data = make_png(letter, color)
        filename = "provider_" + provider + ".png"
        with open(os.path.join(drawable, filename), "wb") as file:
            file.write(data)
        availability.append(f'    <bool name="provider_favicon_{provider}">true</bool>')
        manifest["providers"][provider] = {
            "asset": "drawable-nodpi/" + filename,
            "glyph": letter,
            "background_rgb": list(color),
            "sha256": hashlib.sha256(data).hexdigest(),
            "origin": "generated locally; no external brand artwork",
        }
    xml = "<resources>\n" + "\n".join(availability) + "\n</resources>\n"
    with open(os.path.join(values, "provider_favicon_availability.xml"), "w", encoding="utf-8") as file:
        file.write(xml)
    with open(os.path.join(args.output, "PROVIDER-ICON-PROVENANCE.json"), "w", encoding="utf-8") as file:
        json.dump(manifest, file, indent=2, sort_keys=True)
        file.write("\n")
    print(f"Generated {len(PROVIDERS)} deterministic local provider monograms")

if __name__ == "__main__":
    main()
