# Humanistic asset migration — final source audit

Owner-authorized scope is consolidated in draft PR #209. Existing Sara stability fixes, motion parameters, Liquid Glass, Chat | Code text-only navigation, layout, permissions, runtime and provider behavior remain unchanged.

## Baseline and audit coverage

- A Library source snapshot named for commit `363868cb79d04f4929871a1f7716a682c791f82e` was compared to the remote Git tree. The ordered 498 path/blob-SHA inventory of Android production Kotlin/Java/XML/HTML/SVG and Node test sources matched the local inventory (two independent rolling fingerprints: 1695777304 and 3722866820). The snapshot contains 398 production Kotlin files.
- GitHub compare from that commit to pre-audit HEAD `fa63036c5587ac8b2ee7fb2ad7b474931f4d2e4d` reports 9 commits, 58 changed files, and 34 changed/added production Kotlin paths, all read at HEAD. Current production Kotlin count: 399.
- Reviewed icon registry and call-site data, direct resources, Tutorial/provider/connector/organization registries, custom Canvas usage, all literal AksaraIcon/HumanisticAsset calls, UI glyph strings, notification actions, widget layouts, Studio gallery and bundled Code Engine HTML. The scan is source-based, not a compiler-resolved call graph.

## Findings and repairs

- Distinct ink masks preserve painted negative space: naive flat tint collapsed Play, Pause and End Call into near-identical circles. Added 44 derived masks without changing 251 authored originals. Camera controls, notification actions and tinted global rendering use the appropriate mask. Colored module/provider artwork retains authored colors; monochrome tutorial and attachment artwork remains theme-tinted.
- Sixteen Studio template tiles use distinct mapped artwork rather than duplicated Unicode symbols.
- Native code Stop, legacy Linux Add/directional controls and embedded Code Engine HTML buttons now use bundled artwork. Legacy Linux branding uses the local Humanistic Linux asset while preserving watermark geometry. The WebView uses embedded local data URIs; no network request or permission change.
- Notification action resources are local, Sara status remains the platform monochrome silhouette.
- Root settings use intended illustrated module artwork; existing click actions and sizing remain.
- Retired favicon fetch is not a Gradle dependency. Old resources retained for historical provenance/system use where applicable; none of the migrated UI routes depend on legacy vector artwork. Textual symbols in code, commands, terminal output, mathematical dimensions, explanatory prose and chart/status geometry are not interchangeable with icon assets. Widget layouts with text-only controls retain text-only behavior. Animated Canvas effects are intentionally retained.

## Resource evidence

Archive SHA-256: `795f3459df6f51fc135b1640a037ec8c7ce0764548a39c340f47ae1e899ec640`; Git blob: `6528d189c919981189ed724fcaefa1e9377237cd`; 1,090,402 bytes. Local archive CRC, manifest SHA-256, decoded RGBA uniqueness and transparent alpha passed for 295/295 files (251 semantic originals + 44 tint variants). Local composite preview inspected with dark and light tint. Pixel uniqueness does not imply every human perception is identical; device visual review remains mandatory.

Added regression assertions for archive bytes, variant provenance, distinct resource IDs, literal call sites, direct resource references, Studio template coverage and embedded WebView artwork. Updated obsolete source assertions only for owner-approved artwork migration. Full Node/JVM/Gradle/Forge CI and physical APK review are separate verification gates and must not be claimed from this audit. No merge or deployment.
