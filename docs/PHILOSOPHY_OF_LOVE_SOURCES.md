# Philosophy of Love | Romantic edition

The 300 offline readings are new Malaysian Malay renderings of poems about attraction, tenderness, courtship, longing and growing older together. The first-person voice uses aku and kamu, in the literary register the owner chose on 24 December 2026. Wording is idiomatic and occasionally condensed. The named authors wrote the source passages. The Malay adaptations were prepared for Aksara.

## Editions

| Source | Selections | Pinned transcription |
| --- | ---: | --- |
| [The Home Book of Verse, volume 2](https://www.gutenberg.org/ebooks/2620), edited by Burton Egbert Stevenson | 263 | [2620.txt](https://raw.githubusercontent.com/GITenberg/The-Home-Book-of-Verse---Volume-2_2620/fe7b3026eecbe0b2a36a3bf8a1b503bdd56144bd/2620.txt) |
| [The Gardener](https://www.gutenberg.org/ebooks/6686), Rabindranath Tagore | 37 | [6686.txt](https://raw.githubusercontent.com/GITenberg/The-Gardener_6686/85dadc36866a898eb3f403ce8ab9ee067252c930/6686.txt) |

The catalogue contains 154 distinct author credits. Each entry keeps the source text, the work, an edition URL and one-based inclusive line numbers in the pinned file, including front matter. The Gardener also records the poem number. The rights field describes the source in the United States. The app displays the Malay passage and a plain author and work credit.

## Verification

Run `python3 android-native/ci/verify_love_sources.py` or pass `--sources DIRECTORY` with both pinned files for offline verification. It checks the edition digests after removing carriage returns, every excerpt, its location, author credit, poem number where applicable and uniqueness. Translation quality requires editorial review.

Run `node --test tests/aksara-experience-refinement.test.cjs` from the checkout for catalogue and display contracts. The 480 other rows and category positions are unchanged. Existing saved messages retain their original text. Selection keys for replaced entries include the new author.
