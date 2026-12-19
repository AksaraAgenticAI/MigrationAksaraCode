#!/usr/bin/env python3
"""Verify the 180 new Malaysian Malay catalog entries against local primary texts."""

import argparse
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path

SOURCES = {
    "11": ("Lewis Carroll", "01b38ea4c710a84bc18d0bd41271a5a1a92b94e97b2812f4dece97d4a694725e"),
    "12": ("Lewis Carroll", "e40a38f5da841f9fb6acc557355c447b7c2ccb56a208caf5fcf2b05081f14d42"),
    "2017": ("Buddha (tradisi Dhammapada)", "f2d09ebf28af0bf87ae7be7635d485b142e6526cb2cc164ba01c74586ff547bb"),
    "2680": ("Marcus Aurelius", "6977474f82a39dd88a4af31a59504821658174d33c177732c54357e4d680b96c"),
    "3800": ("Baruch Spinoza", "c549e5146cc820899acbed30f9c4e28e7bb8cd26046a98a977800ae62f856214"),
    "8438": ("Aristotle", "a68264a6537bb58b899ed68e25d1c7d8ea1bcb3e9544b4d1b464f74d99c3d059"),
    "22367": ("Franz Kafka", "359d3f5983c812393f4bd7ee49a350ffffc7d476015e58d6b84b6c848dd2b0e9"),
    "52881": ("Friedrich Nietzsche", "a8bd1dff6679eebef87ab4ff870888bfee4a31651ad5cb655e80bc306e9ae5db"),
}
ADDED_PER_CATEGORY = dict.fromkeys(
    ("Classical Philosophy", "Stoicism", "Existentialism", "Absurdism", "Eastern Philosophy", "Modern Philosophy"), 30
)
ASSET = Path(__file__).resolve().parents[1] / "android-native/app/src/main/assets/philosophy-journey.json"


def compact(raw):
    """Canonicalize only the ebook layout, not the quotation's wording."""
    return " ".join(raw.replace("_", "").split())


def verify(directory):
    texts = {}
    for source, (author, digest) in SOURCES.items():
        data = (directory / (source + ".txt")).read_bytes()
        if sha256(data).hexdigest() != digest:
            raise ValueError(f"Source {source} ({author}) is not the pinned edition")
        text = data.decode("utf-8-sig").split("*** START OF THE PROJECT GUTENBERG EBOOK", 1)[1]
        texts[source] = compact(text.split("*** END OF THE PROJECT GUTENBERG EBOOK", 1)[0])

    additions = json.loads(ASSET.read_text(encoding="utf-8"))[600:780]
    if Counter(row["category"] for row in additions) != ADDED_PER_CATEGORY:
        raise ValueError("The initial new batch is not 30 entries in each of six categories")
    distinct = set()
    for row in additions:
        source = row["url"].removeprefix("https://www.gutenberg.org/ebooks/")
        original = compact(row["original"])
        if source not in SOURCES or row["author"] != SOURCES[source][0] or not original or original not in texts[source]:
            raise ValueError(f"Unverified passage: {row['work']} {row['section']}")
        if original in distinct:
            raise ValueError(f"Duplicate passage: {row['work']} {row['section']}")
        distinct.add(original)
    print(f"{len(distinct)} distinct source passages verified across {len(texts)} pinned editions.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source_dir", type=Path)
    verify(parser.parse_args().source_dir)
