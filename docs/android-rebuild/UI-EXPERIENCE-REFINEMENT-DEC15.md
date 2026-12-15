# Aksara UI & Experience Refinement

Stacked on PR #203 (Living Memory, 1624cf9) to keep its branch and memory implementation unchanged. Retarget to main after #203 merges; do not merge either PR from this task.

1. Remove ChatGPT account summary row; retain Manage Accounts and authentication.
2. Qwen 0.8B (6–8 GB) and 2B (8–12 GB) recommendations. Hide SEA-LION from new-download UI; retain installed models' management/removal and reviewed manifest. No new RAM restriction.
3. Dreaming Memory uses original pink Sara artwork. Active/Hybrid/Off represents memory configuration and selected installed model, not live inference or E5 runtime success. Existing optional model eligibility remains unchanged.
4. On-Device LLM dialog title only. Original Aksara branding for Free Fallback and On-Device LLM.
5. Plugins navigation opens original Skill/MCP catalogs. Chat and Code share original clipboard history and content, with original Code paste drawable. Paste into draft only; existing sensitive-clip filtering and confirmed Clear retained.
6. Hide Chat & Attachments observatory presentation only.
7. Light WebView user-agent default independent of app chrome. Sites with saved dark preferences may still use dark. No forced CSS, cookie deletion or security changes.
8. Center Volume and Spoken language; thumb inside track; hide global Sara character presentation during Voice picker. Preserve voice session and animation code.
9. Data information follows Dashboard primary content, stale warning retained.

Update existing source contracts and JVM/UI fixtures. CI and physical verification required. No measured performance or actual Google account preference claim.
