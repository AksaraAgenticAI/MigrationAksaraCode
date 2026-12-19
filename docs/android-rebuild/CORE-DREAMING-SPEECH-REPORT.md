# Aksara Core engineering report

Base `36fca52d` on main includes #251. The owner reported `cc04259` as the stable reference. The code comparison establishes the failure paths below. No device was attached to ADB, so the specific callbacks that occurred on the owner's phone remain unknown. See the PR for the CI snapshot. Owner approval remains required.

## Android Speech — PARTIAL

The key change in `8e4cb2d3` was moving manual Notes and Translation to segmented recognition on API 33+ with client reuse and the shared recovery budget. Previously these paths could close and restart after silence without accumulating consecutive failures. A normal timeout, no match or empty final could now consume the same two recoveries as a broken service. The third could end with “Android speech stopped. Start again.” Each start can cause another service tone. Composer already had this budget at the reference commit. That comparison alone cannot attribute a new Composer failure to #251.

A second path could restart an active segmented client after 65 seconds without text despite ongoing audio callbacks. Releasing ownership between attempts exposed a race with other capture surfaces. Retry setup could also lose the language switching configuration from the initial support probe.

- AksaraSpeechInput.kt distinguishes sustained readiness (at least four seconds) or transcript progress from rapid empty attempts. Manual endpoint hints move from 4/3.2 to 30/29.2 seconds. Automatic translation keeps 2.5/1.8 seconds and its TTS handoff. Sampled RMS callbacks refresh the segmented watchdog. A healthy endpoint can continue without exhausting the failure budget. Rapid failures still have bounded 200 and 750 ms retries. Failed clients can be discarded and recoverable service/network failures retried. Genuine terminal errors remain visible.
- VoiceCaptureLease.kt keeps a single owner through continuation. Session and attempt guards reject stale callbacks. Stop and Cancel invalidate pending work. Reuse preserves supported mode and language settings. Android Speech stays primary with existing Whisper fallback. The recognition service controls system audio and tones. There is no new focus request or stream muting.
- SpeechSegments.kt reconciles partial/final text, empty updates and punctuation at overlapping boundaries while preserving intentional single-word repetition. Recovery retains the draft. Service omissions, ambiguous repetitions and OEM overrides of silence hints remain possible. Repeated genuinely long silent sessions can still require new service starts.
- **PASS** source comparison. No build or workflow change between the reference and merge explains different speech logic. Android Source Checks uses assembleDebug with a preview suffix. Cortex Preview enables enableCortexPreview and aksaraCortexBasic, with aksaraStableCortex for stable Cortex. Both use the shared speech implementation. Different application IDs, installed assets, permission histories, recognition services and consent can affect observed behaviour. Installed parity is **UNVERIFIED**.

## Dreaming — PARTIAL

The implementation in `e6e75273` split lines and semicolons into 32–300 character excerpts, sampled eight across a response and ranked at most three. That could separate a heading from its evidence, miss whole concepts and promote an introduction. The classifier lacked the paired request. Exact deduplication missed paraphrases and a later receipt could displace earlier provenance. A partial model proposal could replace the selection. Repeated JSON decoding added work during consolidation.

- DreamingPassages.kt uses document structure, sentence boundaries, heading paths, inline subjects and supporting clauses. It gives independent subjects coverage before later detail. It skips oversized units instead of cutting qualifiers off at 420 characters. Isolated titles and unscoped preambles are poor evidence. No new extraction regex or keyword gate was added.
- DreamingKnowledge.kt pairs the question and response. Local multilingual E5 scores intent and evidence classes. Structured first definitions retain the 0.70 floor with a zero discard margin. Unstructured evidence must also clear a 0.021 margin. Creative scope travels with the individual propositions. Research needs a receipt and provider output stays unverified. The user profile remains separate from provider knowledge, decisions, proposals, research, hypotheses, fiction and conversation context. An eligible existing local model may refine labels only against grounded source spans. A partial proposal cannot erase uncovered facts. No new remote calls, automatic Askesis or new model distribution.
- Pure recall is skipped, with a separate follow-up check for an extension. Exact repeats are filtered before passage embedding. Near matches need the same kind, slot, date, numbers and term count, one sufficiently long changed term and cosine at least 0.985. Repeated assistant output does not confer verification. Complementary details share subject paths. Explicit dated updates can supersede a stale slot while other details survive. Ambiguous competing reports retain evidence. AksaraMemoryProfile.kt and the merge logic preserve edit and deletion fingerprints, including partial edits to shared subjects.
- UnifiedContextEngine.kt carries fiction warnings into authorized retrieval paths by source identity, including adjacent and graph results. Existing Context Sharing, encrypted storage, archive indexing, canonical reuse and retrieval remain in place. No destructive rewrite of earlier fragmented notes. Old claims lacking scope cannot be reliably repaired by this change.
- ChatContextMaintenance.kt, ChatDerivedContextCoordinator.kt, ChatViewModel.kt and DreamingAvailability.kt run work off the foreground path, observe capture and scheduler signals, recheck both after wakeup and yield between units. No polling delay was added. A native embedding already in progress can still overlap new foreground work. Decoding once per batch, cached prototypes and per-answer vectors limit repeated work. Existing limits of 40 pending, 40 retained and 32,000 note characters still constrain dense histories.
- This hybrid uses evidence structure for relationships and E5 for ranking. It cannot guarantee correct open-domain inference. Mixed fiction and fact, missing headings, single oversized clauses, novel information inside a recall answer, antonyms, substantial paraphrases and undated revisions remain risks. Optional generative quality and cost on the target phone are **UNVERIFIED**.

## Measurements and fixtures

DreamingFixtures.kt uses the owner's Malay prompts and reported excerpts. Missing provider text was reconstructed from the English summaries. The owner saw two psychology rows, then two additional unscoped rows and three on replay. Successful in-session recall does not establish which context source supplied it.

| Local reconstruction | Main | Branch |
|---|---|---|
| Psychology | 3 rows including intro and detached evidence | 3 named definitions, no intro |
| Aksara-729 | 2 unmarked rows | 5 fictional rows covering definition, three principles and experiment |
| Replay | 3 new rows | 0 new rows |

The final selection omitted speculative applications. The regression checks also cover repeated recall, multilingual long sections, edits, revisions, provenance, conflicts, cancellation and retrieval across sessions and providers.

Host benchmark used isolated Kotlin extraction and merge, local ONNX Runtime CPU with two threads, 256-token input, mean pooling and the manifest-checked multilingual-e5-small O4 model at ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3. The temporary harness used line IPC and no generative model. Three fresh JVM/ORT pairs per version ran one generic warmup embedding, then one cold-prototype and three warm sequences each with fresh notes. Medians are calculated independently.

| Three-turn workload | Main | Branch |
|---|---:|---:|
| Cold prototypes, 3 samples | 580 ms / 31 embeddings | 758 ms / 43 embeddings |
| Warm, 9 samples | 192 ms / 15 embeddings | 184 ms / 12 embeddings |
| Warm psychology | 59 ms | 64 ms |
| Warm fiction | 89 ms | 110 ms |
| Warm replay | 44 ms | 12 ms |

Cold cost increased and richer extraction cost more on both substantive turns. Replay was cheaper. The small warm total difference is noisy. This excludes Android startup, storage, scheduling and provider latency. Owner ApisFree-LLM free-ai Quick Thinking baseline was 2,768 ms to first token, 17,564 ms total, 0 ms preflight, 16,616 ms routing, no fallback. No comparable after-device trace exists.

## Philosophy of Love

[Editorial record, source URLs, edition hashes and rights](../PHILOSOPHY_OF_LOVE_SOURCES.md). **PASS** for 300 distinct originals and Malay renderings in philosophy-journey.json, 211 reworded including 18 boundary or selection changes within the same works, 89 appended. All 300 other records retain their content and positions. verify_love_sources.py matched all 300 excerpts across 18 editions. Public-domain evidence covers the US originals. Local distribution rules still apply.

**PARTIAL** for literary and semantic review. E5 compared 44,850 pairs per language with inspection of the top 25 in each. No further equivalent identified in reviewed pairs. This cannot prove exhaustive semantic uniqueness or independent native-reader approval. LocalJourneyCatalog.kt keeps metadata offline and sends only Malay text and author · work. Manual source review of AksaraScreen.kt found the Love path uses existing AksaraText, size 15 body and right-aligned size 12 secondary credit in the same bubble. Historical messages and other categories retain their existing paths. Visual and accessibility acceptance is **UNVERIFIED**.

## Verification record

- **PASS** compileDebugKotlin and 1,135 app debug JVM tests including SpeechReconnectPolicyTest, SpeechSegmentsTest, DreamingKnowledgeTest, UnifiedContextEngineTest, DreamingAvailabilityTest and LoveQuotationTest. Overlap testing used the real scheduler and lease signals with controlled work. It does not measure simultaneous hardware load.
- **PASS** 56 engine JVM tests across runtime, local-inference, speech-local, voice and knowledge-graph. **PASS** 450 Node source checks including aksara-experience-refinement and aksara-human-experience, 54 Forge tests, Forge validation, performance contracts, diff whitespace and Global UI Audit (13 changed and 409 tracked Kotlin files, zero violations).
- **FAIL** initial unfiltered Gradle run stopped at prepareCameraAccelerators with CMake unavailable on PATH. **PARTIAL** local Gradle coverage after toolchain setup. Cargo and large asset packaging were excluded due to missing Rust tooling and limited disk. The successful app command from android-native was

```sh
bash gradlew -x cargoBuild -x prepareCameraAccelerators -x prepareCameraRaw -x prepareCameraNeuralAssets -x prepareCameraObjectModel -x prepareCameraEsrgan -x prepareCameraDepthModel -x prepareMalayTranslationAssets -x prepareE5SmallAssets :app:compileDebugKotlin :app:testDebugUnitTest
```

## Owner device checklist — UNVERIFIED

1. Record APK SHA, package, OS, recognition service version, language packs, permission and consent for reference, QA and Cortex. Compare clean install and upgrade on the same phone.
2. Exercise Composer, Voice Notes and Live Translation with Malay and English, silence beyond 30 and 65 seconds, long dictation, repeated words and corrected partials. Count starts, audible tones, gaps and errors. Check automatic TTS handoff, Stop, confirmation, Cancel and rapid switching. Verify no stale callback or capture after exit.
3. Interrupt network and microphone access, test busy service, call interruption, denied permission and genuine unavailable service. Verify draft retention, truthful state, bounded recovery, visible terminal errors and fallback selection.
4. Repeat the three owner turns and five replays, add a fourth principle, revise one detail, edit and delete. Restart, change session and provider with sharing on and off, isolate same-thread history, inspect source IDs, unverified and fictional labels and deletion persistence.
5. During queued extraction start speech and inference in both orders. Compare cold/warm first token, duration, audio gaps, memory pressure and queue drain. Check Adaptive and Sara behaviour.
6. Offline, search, select and send short and long Love passages and a control category. Inspect dark/light backgrounds, narrow widths, enlarged fonts, TalkBack, copy and reopen. Confirm readable right credit, no URL or extra commentary. Obtain independent Malaysian Malay literary review.
