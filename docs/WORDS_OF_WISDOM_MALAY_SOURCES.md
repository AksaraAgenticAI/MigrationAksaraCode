# Words of Wisdom: Malaysian Malay revision and source audit

Baseline: `e21c6e60740920ddb442fad8c1abda94229cfa76`. This is an editorial/data-only update. The 300 existing non-Love rows are individually revised into natural Malaysian Malay while retaining their earlier author, work, section and source URL. This revision does not claim an independent re-audit of every legacy citation. New translations were made from the historical primary passages, not from paraphrased quotation lists.

| Category | Existing revised | New | Final | New primary source |
|---|---:|---:|---:|---|
| Classical Philosophy | 45 | 30 | 75 | [Aristotle, Nicomachean Ethics](https://www.gutenberg.org/ebooks/8438), D. P. Chase edition, Books VIII–IX |
| Stoicism | 55 | 30 | 85 | [Marcus Aurelius, Meditations](https://www.gutenberg.org/ebooks/2680), Meric Casaubon edition, Books VII–VIII |
| Existentialism | 55 | 30 | 85 | [Friedrich Nietzsche, The Joyful Wisdom](https://www.gutenberg.org/ebooks/52881), Thomas Common's prose translation; precursory rather than a later formal school |
| Absurdism | 40 | 30 | 70 | [Kafka, Die Verwandlung](https://www.gutenberg.org/ebooks/22367) in the original German (7 excerpts); literary nonsense as a precursor, [Lewis Carroll, Alice's Adventures in Wonderland](https://www.gutenberg.org/ebooks/11) (15), and [Through the Looking-Glass](https://www.gutenberg.org/ebooks/12) (8) |
| Eastern Philosophy | 55 | 30 | 85 | [Dhammapada](https://www.gutenberg.org/ebooks/2017), historical F. Max Müller translation |
| Modern Philosophy | 50 | 30 | 80 | [Baruch Spinoza, Ethics](https://www.gutenberg.org/ebooks/3800), historical R. H. M. Elwes translation, Parts IV–V |
| Philosophy of Love | 0 | 0 | 300 | Existing collection left byte-for-byte unchanged |

The 180 new excerpts retain an exact source-language passage in `original` (as printed in the historical edition when an English translation is the source), with a pinpoint section and the source's United States public-domain status. Source-language text is normalized only for paragraph whitespace and transcription emphasis marks. Dialogue credits identify the speaker, not a doctrine asserted by the author. No modern copyrighted English Kafka translation was used. The app ships this data offline, using the same renderer. Appending new records after the first 600 preserves the indices used by existing quotation receipts.

## Reproduce primary-text matching

Download the eight historical plain texts to any scratch directory as `{id}.txt`. The source checker reads those copies; it never downloads or executes them.

```sh
mkdir -p scratch
for id in 11 12 2017 2680 3800 8438 22367 52881; do
  curl -fsSL "https://www.gutenberg.org/cache/epub/$id/pg$id.txt" -o "scratch/$id.txt"
done
python3 scripts/verify-wisdom-sources.py scratch
node --test tests/aksara-experience-refinement.test.cjs
```

The checker rejects a changed source copy, missing excerpt, wrong source/author pairing or duplicate excerpt. The standard app test verifies all category counts and Unicode-normalized uniqueness, legacy indexing and metadata, and the raw serialized bytes of all Love entries. Phone rendering was not tested in this editorial pass.
