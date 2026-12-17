# Studio — existing feature refinement

Owner decision: 17 December 2026. Status: planning, not implemented or verified.

## Locked scope
- Keep the Aksara Hub entry **Image Generation**. Rename the visible **Studio Antara** title to **Studio** throughout the relevant UI and translations; preserve internal route IDs, stored data and compatibility.
- Audit Canvas, Gallery, History, Settings, Image Templates, Prompt Ideas, Enhance and their nested dialogs for consistency.
- Respect selected UI locale (English default, Malay when selected). Localize template categories, titles and descriptions. Preserve official model names and user content.
- Remove duplicated headings and unnecessary copy; fix duplicated aspect ratio in Wallpaper (9:16 once).
- Reuse existing shared Liquid Glass, focus and motion; replace the model chip's hard black backing with the appropriate existing glass role where applicable. Preserve layout and actual model/aspect-ratio selection.
- Review icon identities. Preserve protected creative Humanistic artwork; replace legacy ordinary icons with unique shared local vector identities that honor Global Icon Color. Do not add decorative gold, emoji, duplicate icons or a second icon system.
- Apply existing global typography, optical weight and contrast; verify labels and template cards remain legible on wallpaper, Light and Dark.
- Preserve generation engine, provider selection, settings, prompt handling, gallery/history persistence, media and all currently working functionality. No new feature, new restriction, provider replacement or unrelated refactor.

## Initial evidence
Owner screenshots show mixed English/Malay labels, inconsistent template icon treatments, black model chip, weak secondary contrast, duplicate Image Templates heading and Wallpaper aspect ratio. These are visual observations, not confirmed source root causes. Remaining routes require inspection.

## Implementation and acceptance
- [ ] Resolve actual source entrypoints and baseline HEAD; run Forge plan for affected paths.
- [ ] Implement cohesive changes using existing shared components and localization.
- [ ] Verify all template filters, prompt selection/enhancement, model/aspect ratio, navigation and persistence regressions.
- [ ] Run relevant tests, Android Source Checks and mandatory Global UI Compliance Audit without weakening gates.
- [ ] Record manual review of default wallpaper, Light/Dark, compact layouts, scrolling, nested focus and accessibility.
- [ ] Physical APK verification: owner; live generation only under existing provider permissions and budget.
- [ ] Record actual implementation HEAD, CI evidence, outstanding checks and blockers before review.

No implementation or verification is claimed by this planning document. No merge or deployment without owner approval.
