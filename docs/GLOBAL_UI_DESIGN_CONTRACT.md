# Aksara Global UI Design Contract

Mandatory for every new or modified Android UI, including Chat, Linux/Cortex, Dashboard, plugins, Studio, settings, media and consent windows. This is a merge requirement, not a suggestion.

## Locked design system

- Reuse Attachment-style Liquid Glass: shared Floating/Modal optical material, light tint, transparency, minimal nested glass and no hard white outline.
- Reuse Liquid Glass Focus and AksaraMotion/Spring Motion. Keep the active modal sharp, preserve focus across nested routes, and reverse on dismissal. Default wallpaper mode defocuses the wallpaper only and suppresses inactive foreground drawing without disposing state; Light/Dark restore the original foreground-scene optics so underlying content remains visible. Never sample the active modal into its own optical source. Main directories stay fixed; entered configuration pages and searchable result lists may scroll. Platform-native windows remain subject to Android compositor limits; camera controls use the live viewfinder rather than workspace wallpaper. Respect reduced motion, resource budget and platform blur limitations.
- Use locked neutral Soft Light tokens for Light (#F5F5F5 background, #FFFFFF surface, #EAEAEA secondary surface, #DCDCDC selection, #171717 primary, #626262 secondary, #737373 muted); adapt neutral text to 4.5:1 on flat surfaces. Preserve Dark/default palettes; never gold, blue or indigo accents. Preserve the approved full-color Humanistic artwork and meaningful semantic status colours. Do not alter wallpaper when changing theme.
- Use the existing shared AksaraIcon API and AksaraVectorIcons registry for ordinary navigation, module, tool and action icons, restoring the original 24-unit vector viewport, 1.5-unit rounded stroke and existing caller-owned size, padding and alignment. Each distinct semantic identity has its own vector geometry or dedicated local vector drawable. All ordinary icons resolve to a non-empty vector; unknown IDs show a visible diagnostic help vector and are logged, never blank. Direct IDs and aliases resolve through the same renderer. Keep the Global Icon Color palette, its eight swatches, persisted selected color, White (#F4F7FB) fresh/reset default, theme-default ink option and independent Font Color. Vectors follow the existing selected ink, readable theme contrast, semantic status and protected surface rules. Protected authored identity marks remain unchanged outside the owner-approved list-icon refinement. On-Device LLM, Agentic Cortex Engine agent rows, BYOK directory, Skill directory/results, MCP catalog and Connectors/Google Workspace navigation use the shared tintable local vectors; connector XML vectors retain transparent internal detail under monochrome tint. Preserve the existing 23dp provider optical size. About and About Cortex artwork remain unchanged. Launcher and splash identity, notification icon, wallpaper thumbnails and creative Humanistic illustration assets remain unchanged. Notification actions use local vector drawables; embedded Code Engine actions use local vector paths with currentColor. Keep the existing secondary/muted 50-unit optical font weight step, sizes, line heights, literary and monospace content, waveform, chart, focus, progress, animation and camera/OS presentation. The Code terminal content surface uses the shared assistant-message Liquid Glass Bubble role, assistantBubble tint and fixed 3dp bubble blur instead of an explicit black backing; preserve existing terminal bounds, input, scrolling, runtime and Main Chat behavior. No emoji, Unicode glyphs, redundant chevrons or remote URL-based icons as substitutes. Chat | Code remain text-only. No unrelated layout, typography, theme, provider, attachment, navigation or runtime changes.
- Reuse global typography, header, back navigation, spacing, radius, scroll and sizing. No redundant back buttons or unnecessary explanations. English default; retain necessary permission, safety and data-disclosure text.
- No second design, blur, or motion engine. Preserve existing functionality, accessibility, consent, input trapping, navigation and lifecycle.
- Fullscreen camera/media surfaces and Android system pickers may have distinct functional presentation; their in-app controls still follow the icon, theme and motion contract. Native windows use the shared platform-focus helper where supported; never fake successful blur.
- Existing protected literary layouts are not silently redesigned.

## Mandatory merge gate

1. Inspect the changed UI and its integration against every item above.
2. Run the Global UI Compliance Audit inside Android Source Checks: the architecture tests plus full tracked-source lint (with a changed-source report against the PR base). Any detected violation fails source-check, including in unchanged files. Do not suppress or weaken the check to get green.
3. Record manual review evidence in the PR: impacted routes, Light/Dark, layout on compact/large screens, modal opening/closing and nesting, focus/scroll/input, accessibility and performance. Record any untested items honestly. Physical-device checks are separate; a reviewer may explicitly defer device checks to the Basic APK QA without claiming visual verification.
4. Obtain review of the evidence before merge. CI green is necessary, not sufficient for aesthetic or runtime correctness.
5. Any exception requires explicit owner approval with exact file, reason and scope; update the contract/test only when approved.

## Automation coverage and limitations

The source gate detects specific Kotlin patterns throughout tracked Android app production source (legacy gold tokens, hard white outlines, obvious glyph/emoji icons, literal remote icon URLs, raw dialogs without the shared focus hook) and checks key shared components/integration. It does not parse every Kotlin expression or measure actual appearance. Legacy code is not silently rewritten by the gate; every finding requires review and new or modified UI must still undergo manual review. Neutral foreground and highlight ink retain theme resolution; retired aliases are not reintroduced. No automatic check can prove visual consistency, icon alignment or real frame rate.

Local verification:
```sh
node --test tests/global-ui-audit.test.cjs
UI_AUDIT_BASE=$(git merge-base HEAD main) node scripts/global-ui-audit.cjs
```

The existing Android Source Checks workflow runs both commands. No additional APK build, Workstation cache change, or release workflow is introduced.

## Global semantic colour and language governance

Default app locale is English; Malay UI strings must follow the user's selected locale. User content and AI conversation language are independent. Use `AksaraSemanticColour.status` for status ink; preserve distinct evidence states and authored Humanistic artwork, not decorative brand gradients. Data sources remain accessible on demand; stale/error states stay explicit. Keep dialog content compact, retain consent at action boundaries, and never use a status colour as proof of successful runtime execution.

Status labels at migrated provider, model, voice and Cortex boundaries use `uiStatusLabel(raw)` for display only and `AksaraSemanticColour.status(raw)` for ink. Online, installed, verified, ready, degraded and private are distinct evidence families. Do not translate internal route IDs, operation identifiers, official names or user content. New translations and theme-dependent colours require source and device review; legacy screens outside the migrated boundaries remain subject to the same contract.

## Global optical typography

Reuse the shared weight/spacing policy for application chrome and prose, including native Markdown. Preserve existing fonts, layout, literary locks and terminal monospace. Minimal high-risk wallpaper shadow only; no flat-theme shadow. ChatGPT is a readability reference only; Dashboard is a diagnostic example. Preserve external web content and intentional camera/media contrast. Exact-head visual and device review is required.

Owner-approved 2026-12-17: Ordinary status labels (including Thinking Mode, installed, not installed, active, default, unverified and download progress) use neutral global font ink. Preserve raw evidence labels and semantic colors for actual failures, resource pressure, Stop/Delete/Record and positive/negative market movements. Cortex APP/RAM/DISK telemetry uses measured capacity and semantic normal/warning/critical bands; missing readings are neutral.

## Owner-approved visual refinement (2026-12-16)
- Attachment and Voice & Audio remain unchanged visual references. Shared centered modal optics retain the same Modal role and real backdrop renderer; the owner-scoped Dashboard, HUB, root Settings, Message, Tutorial Library, Smart Clipboard, Cortex HUB/Settings, About Aksara and About Cortex opt in to 80% of the existing wallpaper tint to reduce perceived density. Flat themes and reference sheets retain original material. About artwork, chat bubbles and the terminal content surface remain unchanged. Chat/Code and Cortex selector use the same default Floating material and refraction as the composers, with a lighter default selected tab overlay. Dynamic Island labels wrap and content determines height; preserve actions, timer and semantics. Ordinary ambient silent interval 20–35 seconds, hold eight seconds. BYOK details keep existing vault, discovery, consent, limits and activation behavior; collapse Usage & Balance and Advanced Settings by default and show saved model and vector provider icon.


Owner-approved 2026-12-17: Default Liquid Glass ordinary rendered font ink is fixed to pure white (#FFFFFF), including primary, secondary, tertiary/muted, legacy body and ordinary status/metadata. Source role identities remain distinct to preserve the existing secondary optical weight step and icon routing. The Font Color editor displays White only in Liquid Glass; saved font selections for Light/Dark and the independent Icon Color palette are preserved. Semantic status/action colors, intentional disabled ink, protected authored/literary identity surfaces, typography, material, wallpaper and layout remain unchanged.

Owner-approved 2026-12-17: Adaptive On-Device LLM directory presents Askesis · Evaluating only. No Qwen download/activation row, no unverified Askesis installation or inference claim. Preserve legacy private routing and weights; an existing selected model can be explicitly disabled on upgrade. Askesis research/runtime work remains separately owned by PR #185. Existing Dreaming and other model/provider routes are unchanged.
