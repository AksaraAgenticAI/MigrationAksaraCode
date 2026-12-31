# Aksara Ambient Intelligence

## Current contract (PR #146)
Owner-approved refinement, 2026-12-10: one compact, non-interactive message in the existing Dynamic Island, not a chat bubble. Retain the bundled 3,000 Malay and 100 English catalog entries and existing profile classifier. No new island, model, location permission, cloud inference, alarm or background service. Foreground refresh reuses the existing Dashboard repository and its TTLs.

- Fresh task entry: one locally selected compact statement. New messages are selected only while Main Chat is resumed, idle and unobstructed. Once published, the existing controller owns a monotonic 8 second deadline independently of navigation and modal composition. Active work takes display priority without resetting the deadline; no expired message is replayed. The root workspace renders one host, with the native Camera dialog as a separate-window adapter.
- After the first launch greeting, contextual reminders take precedence over periodic random messages: one reminder per dated prayer/zone within the 30-minute window using a verified cached timetable, reported rain or a forecast probability of at least 70% in the next three hours (three-hour cooldown), low battery at 15% or less (one-hour cooldown). These are cache-based informational reminders, not official severe-weather alerts or exact alarms. Stale/unavailable data is omitted. While Main Chat is idle and resumed, Ambient may refresh prayer/weather through the existing Dashboard repository at most once per five minutes; the repository TTLs still govern actual HTTP calls. Only a manually configured zone or an already permitted, fresh last-known location is used. No new active GPS request, permission prompt or unrelated feed refresh.
- Ordinary sentences are scheduled 20–120 seconds after the previous message expires, subject to eligibility; reminders and the greeting of a fresh launch do not wait for that.
- The foreground loop checks every 15 seconds when idle, with bounded refresh work when due. A reminder may be later than 30 minutes if the app is busy, backgrounded or its data is unavailable. No Android notification when closed.
- Existing recent IDs and bounded reminder deduplication keys are stored locally in the Ambient preferences and cleared by existing memory/local erase handling. No ambient text is added to ChatState.messages, SessionStore, summaries, embeddings or provider requests. The old request-local ambient reply bridge remains for compatibility but is not activated by Main Chat.
- The current Dynamic Island is status-only for Ambient: no expand, no cancel button, no chat actions. Actual downloads, inference, OAuth and other live operations retain priority and existing controls.
- Existing Global Liquid Glass and Spring Motion unchanged.

## Historical design and catalog quality
The previous implementation rendered up to three transient chat bubbles with optional request-local reply context. Its selector, compatibility methods and fixtures are retained for existing callers; the live Main Chat no longer prepares or renders that opening. The original catalog remains intact, including question entries, while the compact selector admits only short statements and avoids context-sensitive categories that need verified evidence.

The catalog audit verifies 3,000 distinct Malay texts and category quotas. English remains a 100-entry supplemental catalog. Individual semantic uniqueness and naturalness of every utterance are not proven.

## Verification
Source contract updated for foreground compact island, timing and priority. JVM fixtures cover compact selection, exclusions and deduplication; old compatibility tests remain. Physical verification still required for cold launch, warm resume, five-minute cadence, prayer window, cached rain/battery reminders, stale data, active streaming/download/OAuth precedence, keyboard, rotation, navigation, themes and local erase. No CI or device pass claimed.
