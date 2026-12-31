# P0 Explore appearance consistency — 31 December 2026

Scope: PR #349, independent Bisik branding hotfix, baseline candidate `07ee27b` and owner-tested merged #348 `59311c5`. Physical screenshots supplied privately by the owner show Light (warm cream) Mochy Library with charcoal chips/ink, translucent charcoal mini-player and navigation with dark ink; Profile mixes black page with cream cards and invisible headings/white-on-cream; Home mixes protected dark artwork with dark foreground/status bar and a white ordinary body. Editor's ordinary dark background and low-contrast text indicate its separate dark theme remains active even while host Light ink is applied.

## Why the previous gate passed

[#348 suite-3 evidence](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/52930553979/artifacts/18315623286) contains actual installed screenshots `andromeda-music-ivory.png`, `andromeda-editor-ivory.png`, `andromeda-music-dark.png`, `andromeda-editor-dark.png`. These show readable **Glass on Ivory** and **Dark** ordinary labels; the old matrix never selected flat **Light**, never checked contrasting chrome over a playing album, and did not check Profile's mixed surfaces. A green gate is not physical acceptance.

## Shared owner contract

The same-UID appearance snapshot provider supplies the selected theme, independent text/icon ink, wallpaper, and Inter font to every integrated process when it starts/resumes. It is not a second preference store. The screenshots show that host ink and some cream cards already arrive in Mochy; the independent upstream surface/material roles fail to change with them. This is not evidence that the owner selected an incorrect color or that the optical kernel is broken.

Canonical opaque colors now live in the existing shared look module (`AksaraPalette`), and the host `AksaraVisualPolicy` consumes those same unchanged locked swatches:

- Light: page `#F5F1EB`, surface `#FFFCF8`, inset/secondary `#E9E2D9`, selected `#D1C6B8`; canonical dark ink `#211E1B`.
- Dark: black page, existing `#101010` inset and `#262626` selected, white automatic ink.
- Glass: exact approved optical renderer remains byte-for-byte untouched. Only opaque module/fallback surfaces consume the semantic role palette according to wallpaper luminance. Album covers, video preview, semantic media scrims and intentional content paper are separate surfaces; their foreground must be computed against actual local backing rather than assuming wallpaper ink.

AksaraLook exposes page, surface, secondary, and selected surface getters reading the current observed snapshot. Existing typography stays shared; local text/icon contrast correction is paired with the actual surface (4.5:1 and 3:1). No changes to appearance preferences, global ink semantics, optical kernel, project/media data, provider, or navigation.

## Verification plan

- Existing GlobalVisualPolicy tests retain literal approved palette and optical tests; new checks exercise all theme/brightness combinations against shared opaque role colors and protected black/white media backdrops.
- Existing Android integrated module matrix now captures and verifies actual Light, Dark, Glass, return to both Glass and Light, force-stopped cold Light/Dark, and the existing true cold Glass separate color-swatches scenario. Pixel receipts include actual dominant local background and minimum contrast for ordinary auto-ink labels; explicit custom Glass swatches retain the existing exact user preference contract. The evidence parser requires every screenshot and hierarchy.
- All existing in-host Explore pages open/return in all three themes, with actual screenshots of the real pages, not just card grids.
- Owner's physical screenshots are the before evidence for the Light regression; older emulator evidence is corroborating baseline only for the themes actually exercised. Post-fix screenshots will be taken from the exact new CI artifact and remain emulator evidence until physical acceptance.

## Module-specific root causes and corrective scope

| Module | Verified source problem | Limited correction |
|---|---|---|
| Mochy (pin `2f5b168`) | Upstream LightBaseColorScheme still white; FrostedChromeGlass used a charcoal fallback even in flat Light; Library chip hardcoded dark; Profile explicitly rendered black with light-card white labels; Home hero used owner ink on dark art; independent Material containers survived host foreground overrides. | Host semantic opaque page/card/selected/chrome roles, complete Material scheme pairings, local contrast over media and header/status bar. Keep real album art, protected playback surfaces and Glass renderer. |
| Editor/Concat (pin `08b59d72`) | Prior integration explicitly kept the editor dark in both flat host themes. Hardcoded page, launch panel, timeline/chrome, Material darkColorScheme and dimmed ink then conflicted with host foreground. | Real host page/elevation/selection roles, complete light/dark Material scheme, validate subtle text contrast, context-aware media matte/tracks/canvas, unchanged project/tool workflows. |
| Stream (pin `da0f329abcd3`) | Compose selected stock pink/red schemes distinct from legacy XML, flat wallpaper modifier supplied transparent, fixed/auto night mode state followed system rather than host. | Approved shared palette for ordinary surfaces via Android actual/expect bridge, guarded compile-time XML parity, opaque flat backing, host-aware auto mode and fixed-mode coherence. Preserve explicit private/OLED choice and protected media tint. |
| Browser (pin `48b027b6c16a`) | Incognito has separate process and intentionally dark theme, but inherited host Glass backdrop in that process. | Disable shared wallpaper optical effect only in incognito; preserve dark private scene and existing matching local ink. Normal Browser unaffected. |
| Warden (pin `cbdff3c7eb98`) | Incomplete Material mapping left stock Material containerHigh and related roles in dialogs; artwork icon inherited ordinary foreground over fixed art. | Alias shared AksaraPalette for ordinary colors and map all Material containers with matched ink, keep intentionally fixed report artwork. |
| Studio, Today, Crypto, Gutenberg, Philosophy, Typewriter, Literature, Cortex | Inspected actual routes and common typography/surface/appearance adapters. No equivalent conflicting independent ordinary scheme established; some media, books/paper, semantic status and ANSI terminal colors are deliberate. | No speculative redesign; actual native pages validated in all themes and existing Cortex header/tutorial/About evidence retained. |

## Additional actual device acceptance

`MochyAppearanceDeviceTest` exercises actual Home, Library filter chips and selected nav, Search, Profile, plus a locally imported synthetic 120-second silent PCM WAV using real MediaStore and playback across all three modes. It checks actual screenshot glyph contrast and palette pixels and records hierarchy and receipts. No downloaded media, real user library or provider request is used. Offline Home may not have live album art; the production hero uses contextual local media contrast, but live network artwork remains for owner testing.

`ConcatAppearanceDeviceTest` opens actual dashboard, New Project, Templates, Settings, and uses one locally recorded clip in the actual editor timeline, Auto Captions and Text to Speech panels in Light/Dark/Glass. Screenshots, hierarchy and measured contrast receipts are generated on emulator. The test does not run paid inference, download a model, or export a user file. Existing editor/media QA remains mandatory.

Baseline photos reflect the owner's handset; the new verified screenshots must be compared with those, not presented as new physical results.
