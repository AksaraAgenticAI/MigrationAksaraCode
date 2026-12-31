# Explore implementation checkpoint

Owner direction 31 Dec 2026: continue #345; sequential Video → Office → Learning → World, stable milestone commits, CI repair, actual functional evidence and final UI mockups. No PR merge/production deploy. Preserve all existing Explore modules and shared Brain, ILMU main + Free Fallback, E5/Askesis/memory and global appearance.

## Baseline

- Original `e190a8229c542047b10b9f32c674779d46783242`: CI 52872443838 source and release passed; JVM 1831 tests, one failure (NativeEvolutionContractTest dashboard expected 12 vs 16, three new module icons reused existing IDs). Device suites skipped by aggregate prerequisite, not green; SBOM passed.
- Reconcile latest main `b6d7f71b7210a7a4d4ef25562b9d0512c5c893ad` into feature branch, keep Core settings/navigation and Brain v50 facts, apply 26 readers and four new modules from old revision; canonical Brain v51 generated copies synced, core compact (<4000), no retrieval precision or quota changes. Use unique known icon IDs, still preserve tile artwork. Keep exact icon test and validate 16 module IDs.

## Audit and next steps (not completion claims)

### Video — current upstream `ed150e8900a6b75713d4fd57418ea132e1a0a888`, MIT

Existing native VideoView preview, ordered list of compatible MP4 cuts, MediaExtractor/Muxer, original or AAC audio or mute, saved URI grants, Office receipt and Editor handoff. No arbitrary-codec render, multitrack compositing, independently editable layers or correlated AI editing. Upstream mobile code is React browser/PWA (`apps/web/src/components/editor/mobile/`); this pinned tree has no native Android/Gradle implementation. Pure edit algorithms are portable; WebGPU/WebCodecs/FFmpeg WASM, desktop Blender/FFmpeg GPL sidecars, assets/models are not bundled. Reuse native Android media and existing Editor instead of duplicate media engine. Next: inspect ripple/edit/trim and native renderer capability; implement actual timeline selection/split/reorder and export integrity, production AI draft/validated plan through existing Chat; test real MP4, not just metadata.

### Office — upstream latest `3f26e99824ef9054ede620b407bff3f946551d61`, prior `67c5ccd1832138a23dad232b05c2b0bb43b492e1`

Apache-2.0 community LICENSE/NOTICE unchanged, exclude ee (commercial license), third-party fonts/Unicode/WordNet/icons/VAD/assets and desktop runtime. Prior plain-text DOCX/XLSX/PPTX import and seven export formats, real handoff. P0: tabs/newlines/quotes inside imported cells lost by line/tab split. Adapt `packages/xlsx-gateway/src/gateway/csv-import.ts` (blob 42b70f8534e279c450f4b0991507344d76bcba82), `domain/cell-address.ts` (ed471aa97b1f90a4605e5d3881816bc96d86ee8d), `domain/sort-range.ts` (4e26d5fb89f773ae15b981f98f7847149589c1e2). Keep lossless internal quoting distinct from export formula guard, sparse cells and unicode, explicit document/grid/presentation modes, SAF staged export. Narrow DOCX text-patch/story-find-replace and PPTX narration/paging as feasible; never claim formatting parity absent proofs. Independent OOXML readers plus real device SAF round-trip. No wholesale Node/Electron/Univer.

### Learning — upstream latest `def2ac968c3a10ee4eda46acf6ef8c107ce91f74`, prior `089454b647f55afc5590dab1b8c116018012674d`

MIT © 2026 THU-MAIC, root license identical. Existing prose slides, saved quiz, retry missed, voice callback, free-fall table, temporary whiteboard, Office transfers, draft-only Chat request (latest answer import is uncorrelated). Adapt unchanged pure `lib/pbl/v3/domain/orchestration/{transition,quiz,decisions,types,remediation,prompts}.ts`, registry/built-in roles, `lib/orchestration/summarizers/peer-context.ts` for actual learner-paced host receipt transitions and completed peer reference, no duplicate/self speaker. Connect to existing Chat send owner with request/response correlation and explicit learner consent; do not launch direct provider or execute generated HTML/JS. Reuse StudyAttempt and grading, adapt Predict–Observe–Explain source `skills/agent-runtime/predict-observe-explain/references/inquiry-lesson.md` persistent prediction/observation/explanation with native simulation. No upstream Node/Next/Postgres/runtime, Pi vendor, non-MIT fonts or bundled libraries. Tests stale/partial/cancelled response, immutable course, recovery and real execution.

### World — upstream latest `28debdaf2fba6f00ca866d9ebac1ea18cbed5c73`, prior `c91ea58f1396f6d5e482c8ee491555e894955948`

MIT source only, relevant blob unchanged. Existing USGS 24h M2.5+, private snapshot, basic globe/flat projection, coordinate weather, handoffs. Adapt `src/layers/earthquakes/source.js` (c896111ab850443b4fe434d4b35fb4e3636156de), `records.js` (7cb508cecdf686d3c4c90bfcd8afa1666a707c73), `model.js` (4c2f2d8532faf216dd3439ba110b1f26d3409a76), `src/geoDistance.js` (854ee339217041a4373599a44e675851e5a321b1) day/week/month, real cutoff, stable IDs, depth, Haversine and source freshness. Atomic unified snapshot, no stale write on cancel; no background polling. Natural Earth coarse public domain map separately pinned/attributed; optional explicit NASA FIRMS CSV import aggregated thermal anomalies, not confirmed fires; live FIRMS needs key, no embedded key. USGS attribution and Open-Meteo CC BY 4.0 with noncommercial free endpoint terms. Exclude noncommercial third-party imagery/data, OSM infrastructure DB, aircraft/vessel/person tracking, military/sensitive layers, web/Cesium runtime. Test dateline/depth/empty/stale/malformed, offline recovery, real device, AI approved read/handoffs.

## Acceptance rules

All 26 existing registered readers must remain discoverable, actual scoped authorized reads and honest availability, no new unrestricted mutations. Add real safe cross-app handoffs through existing runtime. Every claim must cite tested execution; distinguish native CI, external readers, real data, provider execution and physical device. Final report and mockups after milestones and exact head CI. No production deployment.

## Video milestone implementation — candidate

- Fixed baseline red documentation index (the checkpoint itself was unlisted); added docs/README link.
- Added portable single-track source-range model from OpenReel and precise Android Media3 Transformer using existing 1.11.1 dependency, preserve fast copy, timeline selection/split/reorder/replace/undo, rendered preview, saved mode and URI grants. Existing Editor owns multitrack effects. Added correlated token and local fingerprint for metadata-only AI plan via existing Chat; exact constrained ranges and source indices only, no file paths, automatic actions or direct provider. Explicit preview and Apply, restored timeline required. Video approved `explore.read` returns sanitized saved time ranges/receipt, not raw URIs.
- Media3 exact 1.11.1 AAR and upstream source signature inspection, local isolated Kotlin 2.2.21 compile against Android 15 + Media3 jars PASS. Real fixture: generated 2s red/blue H264 160x96 20fps, only initial keyframe. New Forge Android test renders non-keyframe blue→red 700ms each, inspects actual output duration, frames and muted audio. Pending CI; no physical PASS.
- Remaining Video gaps: no arbitrary OpenReel effect/AI frame analysis parity, no claim all formats/physical codecs. Existing native Editor provides separate advanced editing. Actual ILMU proposal and device model verification remain pending.
