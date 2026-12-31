# Explore native ports

Modified Kotlin adaptations in feature/explore/ExploreEngines.kt. The original application runtimes, trademarks, assets and datasets are excluded.

## Video — Augani/openreel-video (MIT)

Adapted exclusive right-edge preview timing and single-track source-range splitting/ripple positions. Android Media3 (already bundled via Mochy) renders selected cuts, or choose the original fast MP4 stream-copy mode starting at the previous sync sample. Native timeline supports selection, split, replace range, reorder, undo, saved grants and metadata-only Chat edit proposals requiring explicit review/application. Original, muted or replacement AAC audio. Preview plays the actual clip sequence with its thumbnail timeline; multitrack effects remain in Editor. No AI frame access or browser runtime.

- [packages/core/src/editing/clip-fragments.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/packages/core/src/editing/clip-fragments.ts)
- [packages/core/src/editing/ripple-trim-playhead.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/packages/core/src/editing/ripple-trim-playhead.ts)
- [apps/web/src/services/dynamic-trim.ts](https://github.com/Augani/openreel-video/blob/ed150e8900a6b75713d4fd57418ea132e1a0a888/apps/web/src/services/dynamic-trim.ts)

## Office — genspark-ai/genoffice (Apache-2.0)

Adapted field quoting and formula protection to Kotlin TSV export; added native GenOffice row parsing, A1 address and stable row sorting at the current audited pin. Editable Document, Spreadsheet, Presentation modes; lossless literal cell values with explicit limits, ordered slide text, private saved mode, reviewed correlated Chat edit proposals, staged new-file export. Multiple named worksheets and positioned slide text boxes are supported. Complex DOCX/PPTX layout is not retained. Imported formulas remain literal; explicit safe numeric evaluation is supported, not macro or automatic recalculation. No enterprise code or upstream desktop runtime.

- [csv-import.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/gateway/csv-import.ts)
- [cell-address.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/domain/cell-address.ts)
- [sort-range.ts](https://github.com/genspark-ai/genoffice/blob/3f26e99824ef9054ede620b407bff3f946551d61/packages/xlsx-gateway/src/domain/sort-range.ts)

- [apps/sheets/src/renderer/clipboard-tsv.ts](https://github.com/genspark-ai/genoffice/blob/67c5ccd1832138a23dad232b05c2b0bb43b492e1/apps/sheets/src/renderer/clipboard-tsv.ts)
- [packages/xlsx-gateway/src/domain/csv-formula-guard.ts](https://github.com/genspark-ai/genoffice/blob/67c5ccd1832138a23dad232b05c2b0bb43b492e1/packages/xlsx-gateway/src/domain/csv-formula-guard.ts)

## Learning — THU-MAIC/OpenMAIC (MIT)

Adapted answer comparison for offline quizzes. Local prompts use missing words or tab-separated pairs. Course drafts pass through Chat for review. Aksara supplies speech. Named lessons, quiz attempts, whiteboard strokes and inquiry progress persist privately by course. Classroom uses sequential actual Chat role turns with correlated receipts.

- [lib/quiz/grading.ts](https://github.com/THU-MAIC/OpenMAIC/blob/089454b647f55afc5590dab1b8c116018012674d/lib/quiz/grading.ts)

## World — bilawalsidhu/gods-eye-view (MIT)

Adapted USGS feed selection and GeoJSON normalization. On-demand USGS earthquake data, flat plot and rotatable orthographic globe. Explicit coordinate weather requests use Today and Open-Meteo.

- [src/layers/earthquakes/source.js](https://github.com/bilawalsidhu/gods-eye-view/blob/c91ea58f1396f6d5e482c8ee491555e894955948/src/layers/earthquakes/source.js)
- [src/layers/earthquakes/records.js](https://github.com/bilawalsidhu/gods-eye-view/blob/c91ea58f1396f6d5e482c8ee491555e894955948/src/layers/earthquakes/records.js)

## Data flow

Office sends notes to Learning. Learning sends a results table back to Office. World sends a filtered table and Video sends clip details to Office. Supported builds can open the clip in Editor. Each handoff is user initiated. Save drafts before switching. Office saves its current multi-worksheet workspace; Learning persists a named lesson library, Video named projects and the last export receipt, World the latest coverage snapshot. These private files are excluded from backup. Chat reads saved material through the existing Explore approval flow.

Device checks before release should cover SAF selection and export, cancellation, playback of the exported MP4, Editor handoff, offline reopening, USGS errors and approval denial. Verify font scales and both languages.

## Native classroom, analysis and map expansion — 31 Dec 2026

- OpenMAIC latest audited commit `88d1dd039e64e31dc0c211a7acf291a6c055eb1c`, MIT license blob `76abc5f13261e94fc0382b33ac8c101555288083`. Adapt [transition.ts](https://github.com/THU-MAIC/OpenMAIC/blob/88d1dd039e64e31dc0c211a7acf291a6c055eb1c/lib/pbl/v3/domain/orchestration/transition.ts) learner-state/tutor completion gates, [peer-context.ts](https://github.com/THU-MAIC/OpenMAIC/blob/88d1dd039e64e31dc0c211a7acf291a6c055eb1c/lib/orchestration/summarizers/peer-context.ts) completed other-role context and [inquiry-lesson.md](https://github.com/THU-MAIC/OpenMAIC/blob/88d1dd039e64e31dc0c211a7acf291a6c055eb1c/skills/agent-runtime/predict-observe-explain/references/inquiry-lesson.md). Separate actual user-initiated Chat turns, not independent model instances, structured receipt matched to exact adjacent complete reply + UUID + role; explicit learner answer, adaptive next topic, bounded local history, no generated code/HTML execution. Native inquiry computes free-fall readouts after saved prediction; animation, pause/replay, independent observation and explanation; model data, not physical measurements. Existing quiz/voice/whiteboard retained.
- God's Eye latest audited commit `28debdaf2fba6f00ca866d9ebac1ea18cbed5c73`, MIT license blob `fd010941da428f9a12340631493e2f416ff2dad2` with separate third-party dataset conditions. Adapt [source.js](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/layers/earthquakes/source.js), [records.js](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/layers/earthquakes/records.js), [model.js](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/layers/earthquakes/model.js), [geoDistance.js](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/geoDistance.js) and [firmsCsv.js](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/data/firmsCsv.js). One atomic USGS snapshot with fetch time, coverage, stable IDs, depth, filters and Haversine distance. Local Natural Earth land data (127 polygons, 5,143 points), globe and flat view. Explicit user CSV import aggregates NASA FIRMS detections to coarse 5-degree cells, no individual locations saved or shared; no key, automatic polling, private tracking, or third-party restricted datasets. Credit USGS, NASA FIRMS and Open-Meteo. See license asset for exact pin and hash. Natural Earth [public-domain terms](https://www.naturalearthdata.com/about/terms-of-use/).
- Office adds native explicit arithmetic/local range aggregation preview (SUM, AVERAGE, MIN, MAX, COUNT, arithmetic, parentheses); imported formula text is not executed, references must contain literal numbers, result is separately applied as a literal. No spreadsheet macro or network evaluation, no full rich-format parity. Shared OOXML parser now works on Android without unsupported desktop-only JAXP features; strict character decode plus DTD/entity rejection before DOM, resolver denial and XInclude rejection. Tests on actual Android remain required.
- No additional Node, WebView, Cesium, desktop runtime, proprietary model or ARM64 native library. Existing gateway, Brain, Chat provider routing, global UI and protected local read pathway reused. Live ILMU role calls and physical-device QA are not inferred from fixtures.

## Production refinement (owner 31 December 16:07 MYT)
The four application workspaces are direct routes from the existing Aksara Playground grid and use global monochrome Aksara glyphs with names above icons. Existing categories and apps remain. Presentation layers are native bounded editor canvases, not a shared scrolling form; the existing renderers, file paths and permissions remain.
Feature-by-feature source audits with pinned code, actual adaptations, test evidence and remaining gaps:
- [Video](VIDEO_PRODUCTION_PARITY.md)
- [Office](OFFICE_WORKSPACE_PARITY.md)
- [Learning](LEARNING_PARITY.md)
- [World](WORLD_PRODUCTION_PARITY.md)

The same approved Explore read protocol now supports explicitly selected saved content: Video projects and active timeline/last export; Office worksheets and selected sheet; Learning lessons and selected classroom/inquiry; World snapshot/thermal. The user may explicitly choose a named project/sheet/lesson; no automatic library upload or provider writes. New private catalog/lesson files are the authoritative records; the legacy projections are retained for compatibility, not independent sources of truth.
