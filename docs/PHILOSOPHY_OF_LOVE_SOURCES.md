# Philosophy of Love editorial record

The offline collection has **300 Malay quotations from 11 authors**. All 211 translations from the #251 merge were reworked against English and Scots originals recovered from `0844dcd1` and checked against the editions below. The new 89 selections include 72 passages from six plays in MIT’s Shakespeare archive and 17 from four novels. The other 300 records have the same content, order and positions as at `36fca52d`.

## Reading and attribution

Each Love record holds the original, Malay rendering, author, work, section, URL and rights statement. The Malay is a new translation for Aksara. The speakers of poems, letters, novels and plays are literary voices, so an attribution identifies the writer of the work. In particular, the fictional letters in *Persuasion* are by Jane Austen. Elizabeth Barrett Browning wrote *Sonnets from the Portuguese* in English. The illustrations, page designs, modern notes, site licensing material and editorial introductions are excluded.

The translation uses conversational Malaysian forms such as *aku*, *kau*, *dah* and *tak*, while retaining shifts in intimacy, irony and formality. Rhyme and original line breaks give way to phrasing that can be read aloud. The wording aims to preserve abrupt reversals, questions and the distinction between a lover’s wish and a promise. The selected passages concern desire, courtship, devotion, heartbreak, memory, jealousy, separation or loss.

The original 211 retain the same authors, works and source URLs. The excerpt or boundaries changed at Love positions 19, 27, 30, 61, 77, 94, 117, 140, 154, 155, 157, 170, 171, 172, 173, 178, 190 and 196, counting from one. For example, 27 ends before the unfinished next thought. At 154 Drayton asks Love for a truce. At 171 Shakespeare sees the beloved in lilies and roses, avoiding a second standalone comparison of absence with winter. The 89 new records are appended to preserve existing position-based selection keys.

## Verification

Run `node --test tests/aksara-experience-refinement.test.cjs` offline and `python3 android-native/ci/verify_love_sources.py` with network access for editorial verification. The latter reads each source edition once. It compares contiguous text after case folding and removal of punctuation and whitespace. For the plays it verifies the exact MIT anchor range, for the anthologies it separates the authors’ sections. The first and last lines of a passage may be partial. MIT numbers refer to HTML anchors in that edition. The SHA-256 values below identify the source bytes checked. A later edition may differ.

- **PASS** All 300 original spans matched. All 300 originals and all 300 translations are distinct after normalization. All 211 prior translations changed.
- **PASS** The 12 Gutenberg catalogs identify public-domain status. The six MIT texts are Shakespeare’s historical English plays, from Moby Shakespeare. [MIT](https://shakespeare.mit.edu/) explicitly places its HTML versions in the public domain. Only the underlying historical text is reproduced. The latest author death is Christina Rossetti in 1894. Rights metadata refers to US public domain for the originals. Distribution in other jurisdictions remains subject to local law.
- **PARTIAL** Multilingual E5 ranked all 44,850 pairs separately in each language. Editorial review of the closest pairs led to replacing a second blindness image with Bassanio’s ring vow and expanding the contrast between two *Fidessa* passages. In the final Malay ranking the closest pair concerns loving for love’s sake and renouncing a beloved despite continuing to love. They convey different choices. No further equivalents were identified. Semantic uniqueness and literary quality remain editorial judgments, with independent native-reader review pending.
- **UNVERIFIED** Physical rendering, font scaling, TalkBack and offline device behavior. New Love receipts use plain Malay followed by a smaller right-aligned author and title. Historic messages and other categories retain their existing source handling.

## Primary editions

| Author and edition | Rows | SHA-256 |
|---|---:|---|
| [William Shakespeare · As You Like It](https://shakespeare.mit.edu/asyoulikeit/full.html) | 7 | `848c6b7fccdb87aeb8d0fb1e461fcc2c6ff5958195f6d4364cdeb9df5acb8ec7` |
| [William Shakespeare · The Merchant of Venice](https://shakespeare.mit.edu/merchant/full.html) | 6 | `39cb40b75efbef5b23df3cb984dda2db2914c2d4f77ba72d1978ae463a2e0d00` |
| [William Shakespeare · A Midsummer Night’s Dream](https://shakespeare.mit.edu/midsummer/full.html) | 9 | `b6a1f8fd3099cfc1f8d4199907ebcc9ad7a673d8a154a08904eda95f18fb547e` |
| [William Shakespeare · Much Ado About Nothing](https://shakespeare.mit.edu/much_ado/full.html) | 8 | `edd3c781d777b1a6abca76e15b6c3f4b8a79fd7d9e63b920d16588d53051d1be` |
| [William Shakespeare · Romeo and Juliet](https://shakespeare.mit.edu/romeo_juliet/full.html) | 32 | `0cf9083fdc2ba5f1b1a88700c8429742a3734379038fa4d7698323224d1bc9dd` |
| [William Shakespeare · Twelfth Night](https://shakespeare.mit.edu/twelfth_night/full.html) | 10 | `0b738f028caa2541d96838a859c14152d690272970649cb82f428ce1dfcc7106` |
| [William Shakespeare · Shakespeare’s Sonnets](https://www.gutenberg.org/ebooks/1041) | 47 | `4a3a5466591e30ca93b2c19daeb24770bb08833b57b1616c972b97246e23580f` |
| [Jane Austen · Persuasion](https://www.gutenberg.org/ebooks/105) | 9 | `7365e47089a3d63c64b011342bd00e2375cc51ee642dcf9af5aaba75cfd771bc` |
| [Charlotte Brontë · Jane Eyre](https://www.gutenberg.org/ebooks/1260) | 5 | `13414dee2951c3ee731d76d2ffd822016b2479c892162760c5d0eb2aa5fa7631` |
| [Robert Burns · Poems and Songs of Robert Burns](https://www.gutenberg.org/ebooks/1279) | 4 | `b4f506d4460a78d61434d3fca7b4fba48a1c0795f9fefd23454ed14ee21aa65c` |
| [Jane Austen · Pride and Prejudice](https://www.gutenberg.org/ebooks/1342) | 3 | `3f6bb9d6f78e0293b56acd4714dd68cb7d6d1d293402031ce9d5a216bcaf9d75` |
| [Bartholomew Griffin, Michael Drayton · Idea and Fidessa](https://www.gutenberg.org/ebooks/15448) | 54 | `a9ff26707245cc6c47474ce769dd084c09a617bcaa670ba0a4d662b50c1e2849` |
| [Jane Austen · Emma](https://www.gutenberg.org/ebooks/158) | 1 | `532b122b4e6a76cc556d6fdcd729b5892f5c4ce4a1b7060b9f832adfad8680dc` |
| [Christina Rossetti · Goblin Market, The Prince’s Progress, and Other Poems](https://www.gutenberg.org/ebooks/16950) | 4 | `c7966d8c8997e51eccbcf1ec6c8709352cd73c2a70b2c3f44a893cb0fc871b26` |
| [Samuel Daniel · Delia](https://www.gutenberg.org/ebooks/18842) | 32 | `20de478d57c17b0a3113253c96d72e418af7710095afa1f383f1aceb8acfab49` |
| [Elizabeth Barrett Browning · Sonnets from the Portuguese](https://www.gutenberg.org/ebooks/2002) | 35 | `b193a12e83b20378cb0d25e97468ef0ed915b760732b8c1deeb3d6fe5d7ed65d` |
| [Dante Gabriel Rossetti · The House of Life](https://www.gutenberg.org/ebooks/3692) | 33 | `34b8d719c05ef54111a21694ddf8d1b9ce80a820cc0c8d323182c82d56a01b8a` |
| [Emily Brontë · Wuthering Heights](https://www.gutenberg.org/ebooks/768) | 1 | `e533fe750589f0421d5d744576315f5c2b9b0d69e981179ea0551bbf134c5e02` |
