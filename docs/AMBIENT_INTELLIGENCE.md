# Aksara Ambient Intelligence

Owner-locked local-first opening interaction. Three thousand Malay catalog entries plus 100 English entries across fifteen categories; one to three ordinary Aksara chat bubbles, no new UI or model.

## Audit and integration

- The old welcome bubble was a renderer-only Message in AksaraScreen, never part of ChatState.messages or SessionStore. Preserve the leading lazy-list slot and render the transient opening inside that slot or the anchored last transcript item. This preserves checkpoint and jump indexes.
- MainActivity installs a process-wide ActivityLifecycleCallbacks tracker. Count a foreground entry after all activities have stopped for at least 500ms; internal activity switches and configuration changes are not new openings. Returning from an external picker after a real background transition can count as an entry.
- Process-owned ChatViewModel holds AmbientController outside ChatState. Defer preparation and sequential typing until the main chat is active, loaded, resumed and not busy or covered by a modal/attachment/camera. No background generation.
- Select from bundled TSV catalog using time-of-day, weekday, verified fresh cached Dashboard weather/prayer data, battery, and permitted history presence. AmbientProfile uses existing ContextPolicy concept tokens from bounded, privacy-filtered active conversation, consent-gated prior turns and explicit preference notes to weight five broad non-sensitive categories. No raw user notes are rendered. Language selects Malay by default or English from strong recent conversation signals. No fresh network calls, location permission request or religion inference. Automatic prayer zone requires an exact fresh cached coordinate match; manual zone must be explicitly configured.
- Use distinct categories per opening, anchor on time of day, at most one question, rotate topic/category/sentence IDs, cooldown for prayer/device/health reminders, and a bounded concept-overlap check between candidate bubbles. Store only the last 180 IDs in local preferences; clear with Memory OFF / erase-local-data. This is lightweight topic and lexical/concept deduplication, not E5 semantic verification; no second embedding engine or inference startup.
- Existing shared AksaraChatBubble and motion render the opening. Never append ambient bubbles to persisted messages, memory, summary or semantic index. A first normal reply can include only revealed opening text as bounded request-local context in the existing provider payload; public-only commands, attachment/skill requests and non-following historical views omit it. After acceptance no additional ambient context is attached; the actual user and assistant turn follow normal storage policy.
- Selection is deterministic under seeded tests and random in production; no provider tokens are consumed by the opening itself.

## Catalog quality

The 350 temporal entries have been individually rewritten in natural Malay and the 100 English entries are independently authored. The remaining 2,650 Malay entries still use topic/intent framings and require individual editorial review; structural uniqueness and exact quotas are tested, not semantic uniqueness. The English catalog is a smaller supplemental catalog, not a full translation. Deeper continuity, quality review and end-to-end verification remain open. No raw personal history is shown in a greeting. Calendar currently uses weekday, not an unverified holiday claim.

## Verification

Existing source CI tests check count, unique IDs/text, metadata, absence of persistence/index/network paths in Ambient and the reply bridge. JVM tests cover selection eligibility, repeat avoidance, distinct categories, response scope, local language and consent-gated profile. Physical QA still required: cold launch, foreground re-entry, rotation, internal navigation, active streaming, existing-session scrolling, memory OFF/erase, permission changes, fresh/stale Dashboard data, and reply continuity across Basic/Cortex. No new dependency or release workflow.
