# Philosophy of Love editorial audit

Baseline: Android QA PR #251, `f6c9f1284b146207eb9decb3913776d16d07f282`.
The existing section had 50 rows, including philosophical definitions, platonic love, and general sentiments. All 50 were replaced by **211 distinct excerpts from 10 authors**, selected in context for romantic affection, longing, grief, fidelity, sacrifice, loss, parting or rejection. No generated lines, modern translations, standalone friendship quotations, or generic motivational maxims were added. Six other categories (300 rows) are unchanged.

The excerpts use the original English or Scots, with source punctuation and line breaks retained (indentation and transcriber footnote markers are not part of the quotations). The existing JSON `translation` property is a historical display-field name; it holds the original quotation for this category, not an AI-created Malay rendering. `author`, `work`, `section`, and `url` identify the exact work/number or passage. Roman-numeral sonnet numbers and line counts refer to the linked edition; titles and editorial headings are not counted as verse. Order is interleaved by author. Android storage, rendering and search are unchanged and work offline; source links are for further verification.

| Public-domain primary text | Authors used | Excerpts | Plain-text SHA-256 |
|---|---|---:|---|
| [Persuasion](https://www.gutenberg.org/ebooks/105) | Jane Austen | 1 | `7365e47089a3d63c64b011342bd00e2375cc51ee642dcf9af5aaba75cfd771bc` |
| [Wuthering Heights](https://www.gutenberg.org/ebooks/768) | Emily Brontë | 1 | `e533fe750589f0421d5d744576315f5c2b9b0d69e981179ea0551bbf134c5e02` |
| [Shakespeare’s Sonnets](https://www.gutenberg.org/ebooks/1041) | William Shakespeare | 47 | `4a3a5466591e30ca93b2c19daeb24770bb08833b57b1616c972b97246e23580f` |
| [Poems and Songs of Robert Burns](https://www.gutenberg.org/ebooks/1279) | Robert Burns | 4 | `b4f506d4460a78d61434d3fca7b4fba48a1c0795f9fefd23454ed14ee21aa65c` |
| [Sonnets from the Portuguese](https://www.gutenberg.org/ebooks/2002) | Elizabeth Barrett Browning (original work, not a translation) | 35 | `b193a12e83b20378cb0d25e97468ef0ed915b760732b8c1deeb3d6fe5d7ed65d` |
| [The House of Life](https://www.gutenberg.org/ebooks/3692) | Dante Gabriel Rossetti | 33 | `34b8d719c05ef54111a21694ddf8d1b9ce80a820cc0c8d323182c82d56a01b8a` |
| [Elizabethan Sonnet Cycles, ed. Martha Foote Crow (1897)](https://www.gutenberg.org/ebooks/15448) | Michael Drayton, *Idea* (25); Bartholomew Griffin, *Fidessa* (29) | 54 | `a9ff26707245cc6c47474ce769dd084c09a617bcaa670ba0a4d662b50c1e2849` |
| [Goblin Market, The Prince’s Progress, and Other Poems](https://www.gutenberg.org/ebooks/16950) | Christina Rossetti | 4 | `c7966d8c8997e51eccbcf1ec6c8709352cd73c2a70b2c3f44a893cb0fc871b26` |
| [Elizabethan Sonnet-Cycles, ed. Martha Foote Crow (1896)](https://www.gutenberg.org/ebooks/18842) | Samuel Daniel, *Delia* (not Henry Constable’s *Diana*) | 32 | `20de478d57c17b0a3113253c96d72e418af7710095afa1f383f1aceb8acfab49` |

The linked catalogs identify the source editions as public domain in the United States. Only excerpts of historical works and editions are included, not Project Gutenberg’s branding, editorial introductions, or licensing text. The latest anthology edition referenced here is the 1913 Oxford World’s Classics edition; the latest author death among the selected works was Christina Rossetti in 1894. No additional API key, service, or rights-dependent modern edition is needed. Plain-text files were fetched from `https://www.gutenberg.org/cache/epub/{id}/pg{id}.txt` for quotation checking; availability and hashes were checked on 19 December 2026.

Regression validation covers the existing six-field data schema, source/author consistency, text uniqueness after Unicode/whitespace/punctuation normalization, category count, and a byte-stable digest of the other categories after canonical JSON serialization. Physical UI review remains pending, since this is a data-only change.
