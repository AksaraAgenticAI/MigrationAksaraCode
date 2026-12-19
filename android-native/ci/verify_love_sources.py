"""Optional editorial check. Fetch each public edition once, outside the app."""
from collections import Counter
from hashlib import sha256
from html.parser import HTMLParser
import json
from pathlib import Path
from urllib.request import urlopen


class Lines(HTMLParser):
    def __init__(self):
        super().__init__()
        self.key = None
        self.lines = {}

    def handle_starttag(self, tag, attrs):
        if tag == "a":
            self.key = dict(attrs).get("name")

    def handle_data(self, data):
        if self.key:
            self.lines[self.key] = self.lines.get(self.key, "") + data

    def handle_endtag(self, tag):
        if tag == "a":
            self.key = None


def normalized(text):
    return "".join(c for c in text.casefold() if c.isalnum())


def read(url):
    with urlopen(url, timeout=40) as page:
        return page.read()


def main():
    asset = Path(__file__).parents[1] / "app/src/main/assets/philosophy-journey.json"
    rows = [q for q in json.loads(asset.read_text(encoding="utf-8"))
            if q["category"] == "Philosophy of Love"]
    for field in ("original", "translation"):
        if len(rows) != 300 or len({normalized(q[field]) for q in rows}) != 300:
            raise ValueError(field)
    counts = Counter(q["url"].partition("#")[0] for q in rows)
    for url, count in sorted(counts.items()):
        group = [q for q in rows if q["url"].partition("#")[0] == url]
        if url.startswith("https://www.gutenberg.org/ebooks/"):
            book = int(url.rsplit("/", 1)[1])
            catalog = read(url).decode("utf-8")
            if "public domain" not in catalog.lower():
                raise ValueError(f"Review rights for {url}")
            data = read(f"https://www.gutenberg.org/cache/epub/{book}/pg{book}.txt")
            raw = data.decode("utf-8-sig").replace("\r", "")
            sources = {q["author"]: normalized(raw) for q in group}
            if book == 15448:
                idea, fidessa = raw.rsplit("\nFIDESSA\n", 1)
                sources = {"Michael Drayton": normalized(idea),
                           "Bartholomew Griffin": normalized(fidessa.split("\nCHLORIS\n")[0])}
            if book == 18842:
                sources = {"Samuel Daniel": normalized(raw.rsplit("\nDIANA\n", 2)[0])}
            for q in group:
                if normalized(q["original"]) not in sources[q["author"]]:
                    raise ValueError((url, q["work"], q["section"]))
        elif url.startswith("https://shakespeare.mit.edu/"):
            data = read(url)
            parser = Lines()
            parser.feed(data.decode("latin-1"))
            for q in group:
                first = q["url"].split("#")[1]
                scene, line = first.rsplit(".", 1)
                end = q["section"].partition("–")[2] or line
                span = " ".join(parser.lines[f"{scene}.{i}"] for i in range(int(line), int(end)+1))
                if normalized(q["original"]) not in normalized(span):
                    raise ValueError((url, q["section"]))
        else:
            raise ValueError(url)
        print(count, url, sha256(data).hexdigest(), flush=True)


if __name__ == "__main__":
    main()
