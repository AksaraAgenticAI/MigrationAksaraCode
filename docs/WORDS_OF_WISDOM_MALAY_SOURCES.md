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

## 24 December 2026: one register, and Islamic Philosophy

The owner asked for a literary register that is formal without being stiff. All 780 `translation` fields were rewritten: "tidak", "kamu" and full verb forms in place of chat spelling, with "aku" kept for a first person who speaks. Author, work, section, URL, original text and position did not change. This replaces the statement above that the Love entries stay byte for byte as they were; their source text still does.

Islamic Philosophy adds 60 rows after the first 780, so earlier positions keep their meaning:

| Source | Edition | Rows |
|---|---|---:|
| Al-Ghazali, *Al-Munqidh min al-Dalal* | [Claud Field, 1909](https://www.gutenberg.org/ebooks/58977) | 21, one of them the saying of Ali bin Abi Talib he quotes |
| Ibn Rushd, *Fasl al-Maqal* and *Al-Kashf an Manahij al-Adilla* | [Mohammad Jamil-ur-Rehman, 1921](https://www.gutenberg.org/ebooks/65708) | 8 |
| Al-Ma'arri, *Luzumiyat* | [Ameen Rihani, 1920](https://www.gutenberg.org/ebooks/50457) | 9 |
| Rumi | [F. Hadland Davis, 1907](https://www.gutenberg.org/ebooks/45159) | 6 |
| Ibn Tufail, *Hayy ibn Yaqzan* | [Paul Brönnle, 1904](https://www.gutenberg.org/ebooks/34572) | 2 |
| Ibn Sina, *Compendium on the Soul* | [E. A. van Dyck, 1906](https://www.gutenberg.org/ebooks/58186) | 2 |
| Al-Ghazali (letters and *Ihya*), Bayazid Bastami, Fudhayl bin Iyadh, Hasan Al-Basri and Attar, as quoted by | [Claud Field, 1910](https://www.gutenberg.org/ebooks/24314) | 12 |

The Malay is made from these English translations, not from the Arabic or Persian. Each `original` is a passage as printed there, checked by `python3 scripts/verify-wisdom-sources.py --islamic DIRECTORY` against the transcriptions in the Hugging Face dataset `sedthh/gutenberg_english`, saved as `{id}.txt`. A reader of Arabic has not reviewed them.
