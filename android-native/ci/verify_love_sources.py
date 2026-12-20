"""Verify the offline romantic collection against two pinned primary-text transcriptions."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
from urllib.request import urlopen

EDITIONS = {
    2620: ("GITenberg/The-Home-Book-of-Verse---Volume-2_2620/fe7b3026eecbe0b2a36a3bf8a1b503bdd56144bd/2620.txt",
           "61cffbf10bc005869571a724c329af81ab503b95c09b762c6434ca953b473f29"),
    6686: ("GITenberg/The-Gardener_6686/85dadc36866a898eb3f403ce8ab9ee067252c930/6686.txt",
           "ec2c6d35bab747bf465b0c573be3aa8b5769f09433994c21975758f1002fa832"),
}


def edition(book, folder):
    path, digest = EDITIONS[book]
    if folder:
        data = (folder / f"{book}.txt").read_bytes()
    else:
        with urlopen("https://raw.githubusercontent.com/" + path, timeout=45) as response:
            data = response.read()
    data = data.replace(b"\r", b"")
    if sha256(data).hexdigest() != digest:
        raise ValueError(f"Unexpected text for edition {book}")
    return data.decode("utf-8").split("\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sources", type=Path, help="Directory with 2620.txt and 6686.txt")
    folder = parser.parse_args().sources
    texts = {book: edition(book, folder) for book in EDITIONS}
    asset = Path(__file__).resolve().parents[1] / "app/src/main/assets/philosophy-journey.json"
    rows = json.loads(asset.read_text(encoding="utf-8"))
    seen = set()
    for row in rows:
        if row["category"] != "Philosophy of Love":
            continue
        match = re.fullmatch(r"(Vol\. 2|Poem (\d+)) · L(\d+)(?:–(\d+))?", row["section"])
        if not match:
            raise ValueError(row["section"])
        book = 6686 if match[2] else 2620
        lines = texts[book]
        start, end = int(match[3]) - 1, int(match[4] or match[3])
        if not 0 <= start < end <= len(lines):
            raise ValueError(row["section"])
        original = "\n".join(line.strip() for line in lines[start:end])
        if book == 6686:
            number = next(line.strip() for line in reversed(lines[:start]) if line.strip().isdigit())
            if number != match[2] or row["work"] != "The Gardener":
                raise ValueError(row["section"])
            author = "Rabindranath Tagore"
        else:
            author = next(line.split(" [")[0] for line in lines[end:]
                          if " [" in line or line in ("Unknown", "Anonymous"))
        if (row["url"] != f"https://www.gutenberg.org/ebooks/{book}" or
                original != row["original"] or author != row["author"] or original in seen):
            raise ValueError((row["section"], row["work"], author))
        seen.add(original)
    if len(seen) != 300:
        raise ValueError(f"Expected 300 distinct passages, found {len(seen)}")
    print("Verified 300 distinct excerpts, source locations and author credits.")


if __name__ == "__main__":
    main()
