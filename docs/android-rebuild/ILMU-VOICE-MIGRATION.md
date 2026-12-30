# Aksara ILMU voice migration

## Scope and baseline

Existing draft PR #339, source HEAD `fd2906d4d82d03ac579fa5437d7010213f9e589e` on main `433e2f17450567ccfd4229ee9527ef2350987d29`. Prior ChatGPT Work reported a tested PCM16 proxy, but its unpushed workspace is unavailable on the connected Dot environment. Remote branch/PR inspection found no voice-migration commit. Preserve the existing provider-led document changes; reconstruct only missing voice work. Previous CI source failure was an unindexed engineering document, not a rendering or Android compile failure; index corrected without weakening tests.

Owner at 12:34 MYT explicitly reaffirmed ILMU AI is the default in every supported speech and listening path; Android Speech/Sherpa/phone TTS are fallback or explicit local-only choices. Owner-approved topology: Android native capture → Aksara Netlify Server WebSocket → ILMU ASR (`ilmu-asr-v4.2`) → existing Adaptive chat inference (ILMU GLM-5.3, eligible automatic Free Fallback) → ILMU TTS (`ilmu-tts-v2.1`) → native playback. No Cloudflare or HTTP ASR. The ILMU API key remains in the gateway. This is turn-based interaction with realtime audio capture, not direct duplex model audio.

## Existing root causes and boundaries

| Path | Baseline observation | Migration obligation |
| --- | --- | --- |
| Voice Chat | `LiveVoiceClient` owned Gemini token mint, vendor socket, setup, audio, tool packets, transcription, recovery and playback. Changing Adaptive text provider could not affect voice. | Separate transport, typed inference turn, actual model receipt, retained audio ownership and release. |
| Memory | `ChatViewModel.acceptVoiceTurns` attributed turns to Gemini even where actual provider could differ. | Preserve complete eligible voice turns and actual model/provider; no synthetic completion of partial turns. |
| Speech Input | `AksaraSpeechInput` owns screen-scoped capture; uses Sherpa or Android recognition. | ILMU ASR default with voice-data consent respected; offline fallback and No Speech/Stop preserved. |
| Voice Notes | `VoiceNoteRecorder` writes local M4A; local file decoder/transcription and store handle private recordings. | ILMU default for user-triggered/new recording transcription; never silently upload historical files. Recording, pause/resume, playback and local file retention preserved. |
| Live Translation | Local Bergamot packs and shared recognizer; no Gemini dependency. | ILMU default supported speech input/output; preserve ten-language offline translation, no cloud for unsupported language or explicit local-only mode. |
| Listening/Gutenberg | Shared `MessageListenEngine` uses local TextToSpeech, focus/media session and navigation. | ILMU TTS default via same transport, preserve secondary local playback path and lifecycle, no unsolicited upload. |
| Knowledge | Active Shared Brain and voice policy claimed Gemini Live. | One generated identity and one transport policy used across client and gateway; correct active tutorials/knowledge without changing archived evidence. |

## Official provider and platform contract

- [ILMU realtime ASR](https://docs.ilmu.ai/docs/api/speech-to-text): WebSocket model `ilmu-asr-v4.2`; header authentication only on server; mono little-endian PCM16 16/24 kHz; 20–100 ms audio frames; ASR duration metering. Do not send a vendor key in a query or APK.
- [ILMU TTS](https://docs.ilmu.ai/docs/api/text-to-speech): model `ilmu-tts-v2.1`, maximum 10,000 input characters; speed 0.8–1.2; output native mono 48 kHz with PCM streaming. Catalogue IDs: `voice_1` (female), `voice_2` (male), `voice_3` (higher male), `voice_4` (brighter female), `voice_5` (alternate male). No voice cloning or unsupported names.
- [Netlify Server API](https://docs.netlify.com/build/server/api/) and [realtime](https://docs.netlify.com/build/server/real-time/): same Server as production chat; native Node WebSocket upgrade, exact routes, standard deployment context. [Limits](https://docs.netlify.com/build/server/limits/): Free instance scale one; small handles 32 HTTP requests concurrently with separate socket capacity; 30-minute connection envelope including WebSocket, 20-second initial response, 60-second outbound inactivity, instance stops after five minutes without requests, rotates after eight hours. No artificial keepalive while not actively using voice, no new instance or paid plan.
- ILMU bills ASR audio duration and TTS text length separately from GLM usage. Netlify credit consumption is separate. Prior Free-plan budget assumptions at [gateway credit report](../../gateway/docs/NETLIFY_FREE_CREDIT_PLAN.md) preserved; voice can keep Server warm while active and increase egress. Calculate from real billed duration/bytes, not unmeasured model latency. No plan upgrade or credit purchase.

## Owner configuration and verification

Use the existing `aksara-native-gateway` project, production main, Node 24+, Server small min0/max1 and existing server-only ILMU credentials/ledger/quota. No client key, no IP allowlist and no extra production publication until owner review. After merge, owner manually publishes the gateway first, then APK. Validate endpoint admission and correct provider attribution; do not disclose secrets or infer a live result from mock tests. Physical acceptance is explicitly deferred by owner; distinguish CI from actual microphone/headset and cloud connection tests.


## Integration checks and known limitations

The specific gateway route, protocol, rate lane, provider pricing, reservation/settlement, and Netlify rollout details are maintained in [ILMU native voice transport](../../gateway/docs/ILMU_NATIVE_VOICE.md). The voice lane is separate from chat to allow normal sentence-aligned reading without starving inference, while monetary caps, concurrency, authentication and shared daily guard remain authoritative. Earlier red PR #339 documentation-index check now passes locally. The prior provider-led document content and code are retained unchanged, except for indexing its audit report.

Local fixtures and CI distinguish captured audio, final ASR text, terminal Adaptive completion, TTS audio and terminal usage; no real ILMU speech benchmark is performed before the owner publishes. A completed GLM response does not on its own certify delivery of speech. Existing raw recording/playback, offline translation, music and voiceover do not need a new cloud inference adapter; they must not route original music or video audio through a speech service merely because they contain sound.

### Credit envelope and actual deadline ownership

The Free Netlify Server uses the existing 30-minute HTTP and socket platform envelope. ASR relay explicitly reserves 10 seconds for shutdown (1,790s), with a 55s outbound inactivity guard matching the 60s platform limit and a connection-setup watchdog; the ASR socket is independent of the admitted GLM/TTS turn, so muting or ASR idle/reconnect need not abort valid inference. Android's GLM call remains the existing production 1,820s call / 1,840s collection contract. No old 30–40s Function inference cap is reintroduced. TTS has bounded request size, provider terminal and stream cancellation, not a fixed short answer-length budget.

Illustrative cost (not account billing): 10 minutes of ASR costs RM0.12 and 10,000 synthesized characters RM0.80 at the documented ILMU rates, plus actual GLM usage. A warm Netlify small instance occupied 30 minutes plus the five-minute idle tail estimates 1.75 compute credits. Native 48 kHz mono PCM16 is 96,000 bytes/second; its base64 NDJSON audio is about 128,000 bytes/second before small framing overhead. Ten minutes of delivered audio is approximately 77 MB, about 1.54 bandwidth credits at 20 credits/GB, exclusive of other traffic and account metering differences. Native 48 kHz avoids the provider's documented lower-rate resampling capacity constraint. Reuse one active session, no paid repeated ASR partial intervals, close when inactive, do not regenerate a paid sentence simply for a playback speed change. A future compact downstream binary framing could lower base64 overhead, but is not needed to change this gateway architecture and must preserve explicit terminal usage; use measured billing before adding complexity.

No new cap or credit purchase is introduced. Existing ILMU daily/per-IP RM20, weekly RM50, monthly RM80 and configured concurrency remain in effect, with the speech PAYG units and GLM provider usage accounted through the same ledger. The auth mode remains the owner's existing setting: off/observe is not equivalent to enforced device identity, so verify enforcement in Netlify if the owner expects every request to present a signed installation token. Never print the secret.

## Local verification checkpoint (30 Dec 2026)

- Gateway suite 421/421 PASS with real mocked socket/HTTP routes, five voice IDs, shared CAS spend, ordered sanitized commit links, cancellation and explicit receipts. No live ILMU paid request.
- Engine actual Kotlin K2 2.2.21 compile with Android API 35 Robolectric compile jar and project-compatible coroutine/OkHttp dependencies; 30/30 JVM tests PASS including MockWebServer binary WebSocket, real local upgrade, manual commit, ordered finals and streamed TTS terminal handling. Full Gradle/Android APK build is verified in GitHub CI, not inferred from this engine compile.
- Targeted Android voice source suite 54/54 PASS, secondary integration source suite 34/34 PASS, root consolidated knowledge/voice/transport source checks 44/44 PASS, Global UI source audit 491 tracked Kotlin files and zero violations with 24/24 guard tests. Canonical Brain/voice policy generation checks and documentation index 2/2 PASS. Local broad source run had the known Cortex dpkg root-ownership limitations of the host (not changed by this PR); voice assertions that changed as work was in progress were rerun after the final implementation. Full final GitHub CI is required.
- No active Gemini Live token client, server handler, dedicated model configuration or transport label remains. Ordinary Gemini text fallback is intentionally left in the existing Adaptive provider registry; it is not an alternative voice API. Existing clean UI/Fluidity/Cortex changes and prior document-quality commit retained.
- Outstanding: production WebSocket/TTS interop, microphone acoustics, Bluetooth hardware, live first-transcript/first-audio latency, real account credits and ILMU consumption. The owner requested completion on green CI, not physical acceptance; none of these live outcomes are represented as tested.
