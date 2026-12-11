# Aksara Global Visual Refinement

Owner-approved 11 Dec 2026; baseline 670c1a3 (#166). One PR. Dashboard is diagnostic, ChatGPT is a readability reference, not a design reference.

- Locked Soft Light palette with surface-aware neutral text contrast. Preserve original Dark/default materials, wallpaper, semantic and brand colours.
- Optical weights map 400→450, 450→500, 500→550, 550→600, 600→650; existing fonts, dimensions and line heights stay. Variable families include weight 550, and native Markdown shares the weight and tracking. Retain literary and terminal/code fonts, selection and parsing.
- Minimal wallpaper shadow at high contrast risk; no flat-theme shadow. Shared glass, Main Chat, Composer, Markdown, Code and workspace selection use common tokens.
- Unit fixtures cover contrast, palette, hierarchy and shadow bounds. Existing source gates retained.
- Follow-up bypass audit: actual flat ChatWallpaper uses the shared Soft Light background even in isolated hosts. Notification text and Cortex explicit weights use optical policy, metric role defaults to tabular numbers, isolated glass Material Text inherits the body weight without overriding media/locked typography. Browser blank/loading backing follows Soft Light without altering external page content. Camera viewfinder/recording overlays, document highlights and official marks retain their functional colors. Native terminal emulation and authored literary layouts remain separate intentional content paths.
- The existing isolated Forge visual/device suite includes a pixel-level Light/Dark backing regression and source checks for the shared typography/material paths. Local knowledge and ecosystem bridge match the shared brain.
- Remaining: exact-head CI/Forge capture review and physical device acceptance (compact/large font, actual contrast and readability across routes). Source sampling is not an exhaustive per-pixel audit. No measured ChatGPT visual equivalence, eye-strain reduction, or speedup claim.
