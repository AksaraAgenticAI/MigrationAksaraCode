# Aksara Global Visual Refinement

Owner-approved 11 Dec 2026; baseline 670c1a3 (#166). One PR. Dashboard is diagnostic, ChatGPT is a readability reference, not a design reference.

- Locked Soft Light palette with surface-aware neutral text contrast. Preserve original Dark/default materials, wallpaper, semantic and brand colours.
- Optical weights map 400→450, 450→500, 500→550, 550→600, 600→650; existing fonts, dimensions and line heights stay. Variable families include weight 550, and native Markdown shares the weight and tracking. Retain literary and terminal/code fonts, selection and parsing.
- Minimal wallpaper shadow at high contrast risk; no flat-theme shadow. Shared glass, Main Chat, Composer, Markdown, Code and workspace selection use common tokens.
- Unit fixtures cover contrast, palette, hierarchy and shadow bounds. Existing source gates retained.
- Remaining: broad raw Text/BasicText and hardcoded surface audit, WebView/native window boundaries, exact-head CI/Forge and physical device visual acceptance. No measured visual equivalence or eye-strain claim.
