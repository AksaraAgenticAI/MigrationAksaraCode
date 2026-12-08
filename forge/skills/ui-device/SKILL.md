---
name: forge-ui-device
description: UI and device validation for Aksara engineering. Load when the Forge router selects this domain.
---
# UI and device validation

Domains: design, visual, device, accessibility.

## Procedure
Read locked design contract. Trace shared tokens, modal focus, scroll and lifecycle. Run existing UI audit and relevant Compose/Android tests. Capture baseline screenshots in fixed theme, wallpaper, locale, font scale, resolution and animation state. Compare semantic and pixel differences; human review for rendering and device limitations. No UI changes for Forge.

## Existing references
- [docs/GLOBAL_UI_DESIGN_CONTRACT.md](../../../docs/GLOBAL_UI_DESIGN_CONTRACT.md)
- [scripts/global-ui-audit.cjs](../../../scripts/global-ui-audit.cjs)
- [tests/global-ui-audit.test.cjs](../../../tests/global-ui-audit.test.cjs)

## Required output
Baseline and impacted interfaces; findings with evidence levels; root cause or explicit unknown; risk-based test commands/results; unresolved limitations and next action. Follow the Forge Constitution and evidence policy. Do not weaken existing tests or claim unexecuted checks.
