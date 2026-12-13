# Aksara Natural Memory Intelligence

Status: Draft design and physical baseline. No runtime implementation in this commit.
Base: PR #182 merge 48aae93037f083ffcc83da9e91a6ff22d5fadff3. Separate from PR #183 (Performance & Visual Integrity).

## Objective
Memory must understand ordinary conversation, automatically synthesize useful user knowledge, and recall relevant context across sessions, restarts and providers. Users must not have to learn a command language or grammatical template. Memory Summary is a truthful view of the canonical persistent memory, not merely a list of regex matches.

## Physical baseline — 13 December 2026
Owner-provided screenshots, build 48aae930:
- "nama projek aku jennacyclone" was understood within the same chat, including after a topic change, but ordinary recall in a new chat failed.
- Changing the statement to "projek aku ialah jennacyclone" without an explicit remember command produced Memory Summary: Active, 1 entry; Projek utama: jennacyclone.
- Ordinary "apa nama projek aku" succeeded in a new chat and again after force stop/relaunch at 13% battery.
- After connecting ChatGPT Plus, force stop, relaunch and New Chat, recall succeeded at 12% battery. Intelligence Inspector reported provider chatgpt_plan, model gpt-6.3-astra, first token 2206 ms, duration 2221 ms. This is app-reported metadata, not independently captured provider payload or model verification.
- These observations demonstrate supported structured fact capture and cross-session/restart/provider delivery for this example, not general semantic memory parity.

## Source findings
AksaraMemoryProfile.learn uses a small set of anchored regex rules and returns unchanged notes for unrecognized non-explicit statements. The exact failing utterance matches none of the 11 rules. NativeEpisodicMemory.request recognizes narrow historical phrases, and an implicit historical form requires an empty prior session. The ordinary query is not recognized by that route. Optional E5 retrieval is subject to resource admission; actual E5 execution on the test device is unverified. ChatViewModel.clearScreen preserves memoryNotes. ContextPolicy.selectMemory can select an existing relevant project note. AksaraReflection and ChatContextMaintenance primarily review procedures/skills rather than synthesize general owner facts. Existing tests largely exercise supported phrasing or preselected notes.

## Implementation scope (not yet implemented)
1. Audit and reuse AksaraMemoryProfile, UnifiedContextEngine, ContextPolicy, NativeEpisodicMemory, AksaraContinuousLearning, ChatContextMaintenance, existing encrypted SavedConversationContext/SessionContextStore, existing archive, E5 and graph. No duplicate memory engine, database, identity or provider-specific ownership.
2. Automatic semantic extraction of durable user-stated facts, preferences, projects, decisions, goals and other relevant knowledge from natural multilingual conversation starting with the first meaningful message. No mandatory keywords, fixed grammatical formats, explicit save command or rigid fact-category allowlist. Regex may remain as a fast path, not the gatekeeper. Distinguish user statements from model-generated guesses, hypotheticals, quoted content, third-party assertions and instructions. Do not indiscriminately persist every utterance.
3. Intelligent synthesis and consolidation: evidence/provenance, temporal ordering, correction, contradiction handling, deduplication, uncertainty and forgetting. Use the canonical store and existing revision/forgetting controls. Do not resurrect forgotten data through archive/index/reprocessing; distinguish forgetting from full archive erasure.
4. Implicit cross-session retrieval by meaning and relevance, not a historical-command gate. Provide a bounded lightweight local baseline independent of E5, battery level, provider, and optional heavy inference. E5/graph enhance ranking rather than being mandatory. Do not silently discard recall intent after a greeting.
5. Memory Summary automatically reflects successful canonical writes, updates and removals. Preserve current UI and edit controls; do not fabricate entries, add visual redesign or create a second summary store.
6. Preserve app-owned local-first memory and consistent delivery across Adaptive, Hybrid/BYOK, ChatGPT plan, local inference and Voice where supported. Reuse existing routing and context delivery; never send private archive or perform extra cloud memory processing without applicable user consent and existing disclosure controls. Prefer local processing, defer/retry optional synthesis safely, and avoid blocking replies or expensive per-turn model calls. Exact implementation choice follows source audit and measured cost.
7. Remove unnecessary linguistic, keyword, category and session-position restrictions, not Memory OFF, consent, deletion, secret handling, data isolation or prompt-injection protections. Preserve resource safeguards for genuinely heavy optional work. No hardcoded test names or production fixture data.
8. Preserve UI, Liquid Glass, motion, existing capabilities and all PR #182 integrity repairs. Reconcile PR #183 when merged without reverting its optimizations. Batch execution and consolidated verification; no speculative rewrite.

## Acceptance and evidence
- Reproduce the failing natural utterance and question, plus unseen paraphrases, informal Malay, English, code-switching, typos and other categories; no explicit remember command.
- Verify actual persisted record and Memory Summary, ordinary recall after unrelated chat and after greeting in New Chat, force stop/restart, provider switch with actual route evidence, and resource-restricted/E5-unavailable baseline.
- Test correction, ambiguity, multiple projects, negative/quoted/hypothetical statements, assistant hallucinations, unrelated queries, Memory OFF, privacy/consent, forgetting and no resurrection, persistence failure, concurrency and stale writes.
- Test actual capture -> encrypted persistence -> reload -> retrieval -> payload -> response path, not merely synthetic prefilled notes or serializer stand-ins. Include negative fixtures and real device/provider acceptance where access permits.
- Measure token overhead, latency, CPU/RAM and battery impact; avoid unnecessary calls and prompt duplication. Do not claim ChatGPT internal architectural parity or performance without evidence.
- Keep draft until explicit review; no merge or deployment.

## Implementation batch 1
- Extend canonical profile capture with open possessive attributes and extractive owner statements, optional local-only model suggestions when an already-selected runtime is available, shared voice capture, prioritized fact selection and bounded local archive fallback for ordinary owner questions. No new remote memory call, database, UI or required embedding runtime. Existing fact revisions recognize old supported natural fact statements and use source timestamp rather than later persistence time. Added regression fixtures for the physical failure, unseen attributes, correction, negative examples, grounding and route serialization.
- The default APK has no selected local generative model; broad model-assisted synthesis is not yet available there. The lightweight fallback remains heuristic. It does not recover all older missed facts, all phrasing/languages or all ambiguous corrections. Additional design and real device verification remain required. Do not claim complete ChatGPT parity.

## Implementation batch 2
- Reuse already retrieved local E5 archive matches as relevance hints for canonical saved facts across ChatGPT plan, ordinary Adaptive/BYOK and local text paths. Never use archived assistant claims as fact values or send additional raw private archive data to ChatGPT plan. Separate local fact hints from existing remote skill-topic ranking. No extra embedding inference per fact.
- Capture several independent statements in a message; avoid promoting reported speech, request values and examples. Added regression cases for natural multi-statement capture, exact canonical semantic hints and Memory OFF. Model-assisted extraction is still optional/local-only; general semantic extraction in the standard APK and comprehensive physical/provider verification remain outstanding.

## Final source-hardening pass
- Reuse per-row parsed topic results within revision filtering, recognize individual factual sentences in multiline evidence, and avoid optional model work for already recognized unchanged facts. Preserve current source timestamp when filtering superseded history. Additional regression fixtures added; full JVM/Android execution remains pending.
