# Explore native ports

Modified Kotlin adaptations in feature/explore/ExploreEngines.kt. The original application runtimes, trademarks, assets and datasets are excluded.

## Video — Augani/openreel-video (MIT)

Adapted exclusive right-edge preview timing and single-track source-range splitting/ripple positions. Android Media3 (already bundled via Mochy) renders selected cuts, or choose the original fast MP4 stream-copy mode starting at the previous sync sample. Native timeline supports selection, split, replace range, reorder, undo, saved grants and metadata-only Chat edit proposals requiring explicit review/application. Original, muted or replacement AAC audio. Preview plays the selected source cut; multitrack effects remain in Editor. No AI frame access or browser runtime.

- [packages/core/src/editing/clip-fragments.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/packages/core/src/editing/clip-fragments.ts)
- [packages/core/src/editing/ripple-trim-playhead.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/packages/core/src/editing/ripple-trim-playhead.ts)
- [apps/web/src/services/dynamic-trim.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/apps/web/src/services/dynamic-trim.ts)

## Office — genspark-ai/genoffice (Apache-2.0)

Adapted field quoting and formula protection to Kotlin TSV export; added native GenOffice row parsing, A1 address and stable row sorting at the current audited pin. Editable Document, Spreadsheet, Presentation modes; lossless literal cell values with explicit limits, ordered slide text, private saved mode, reviewed correlated Chat edit proposals, staged new-file export. DOCX/PPTX complex layout is not retained, formulas are literal (never executed), only first worksheet supported. No enterprise code or upstream desktop runtime.

- [csv-import.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/gateway/csv-import.ts)
- [cell-address.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/domain/cell-address.ts)
- [sort-range.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/domain/sort-range.ts)

- [apps/sheets/src/renderer/clipboard-tsv.ts](https://github.com/genspark-ai/genoffice/blob/67c5ccd1832138a23dad232b05c2b0bb43b492e1/apps/sheets/src/renderer/clipboard-tsv.ts)
- [packages/xlsx-gateway/src/domain/csv-formula-guard.ts](https://github.com/genspark-ai/genoffice/blob/67c5ccd1832138a23dad232b05c2b0bb43b492e1/packages/xlsx-gateway/src/domain/csv-formula-guard.ts)

## Learning — THU-MAIC/OpenMAIC (MIT)

Adapted answer comparison for offline quizzes. Local prompts use missing words or tab-separated pairs. Course drafts pass through Chat for review. Aksara supplies speech. Whiteboard strokes are temporary.

- [lib/quiz/grading.ts](https://github.com/THU-MAIC/OpenMAIC/blob/089454b647f55afc5590dab1b8c116018012674d/lib/quiz/grading.ts)

## World — bilawalsidhu/gods-eye-view (MIT)

Adapted USGS feed selection and GeoJSON normalization. On-demand USGS earthquake data, flat plot and rotatable orthographic globe. Explicit coordinate weather requests use Today and Open-Meteo.

- [src/layers/earthquakes/source.js](https://github.com/bilawalsidhu/gods-eye-view/blob/c91ea58f1396f6d5e482c8ee491555e894955948/src/layers/earthquakes/source.js)
- [src/layers/earthquakes/records.js](https://github.com/bilawalsidhu/gods-eye-view/blob/c91ea58f1396f6d5e482c8ee491555e894955948/src/layers/earthquakes/records.js)

## Data flow

Office sends notes to Learning. Learning sends a results table back to Office. World sends a filtered table and Video sends clip details to Office. Supported builds can open the clip in Editor. Each handoff is user initiated. Save drafts before switching. Office and Learning each keep one explicit saved copy. World and Video retain the last snapshot and receipt respectively. These private files are excluded from backup. Chat reads saved material through the existing Explore approval flow.

Device checks before release should cover SAF selection and export, cancellation, playback of the exported MP4, Editor handoff, offline reopening, USGS errors and approval denial. Verify font scales and both languages.
