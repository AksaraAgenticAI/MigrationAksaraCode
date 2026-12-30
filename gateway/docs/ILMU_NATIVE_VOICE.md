# ILMU native voice transport

## Architecture and rollout

Voice Chat and the audio surfaces use two additional exact paths in the **same** Netlify Server. Its existing native stream remains the GLM text turn transport, including its shared Adaptive fallback and authorized conversation context. There is no audio-file HTTP ASR path, no Cloudflare deployment, and no client BYOK for ILMU speech. The server owns `ILMU_API_KEY`. The old Gemini live-token Function has been deleted; ordinary Gemini text fallback remains independent.

The voice routes accept only the published production deployment of `main`, with valid Netlify-provided client IP. They do not admit an unpublished preview or arbitrary branch. Installation authentication honors the existing `AKSARA_AUTH_MODE` policy, including legacy off/observe modes if the owner chose them. Enforcement is not silently enabled or disabled. A configured enforce mode denies a missing/invalid signed token before provider admission. The existing maintenance switch `AKSARA_DISABLE_AI` still applies. No untrusted IP, provider model, prompt override, key or URL is accepted as routing metadata.

## Client transport contracts

- `GET /api/aksara-voice-asr?language=auto&mode=vad` with standard WebSocket Upgrade and existing `X-Aksara-Installation` header. Language may be `auto` (no provider hint) or an ISO 639-1 two-letter code; mode may be `vad` or `manual`.
- After the upstream accepts the fixed transcription session, Android receives `{"type":"ready","sampleRate":16000}`. Client then sends raw binary PCM16 little-endian mono at 16 kHz, 20–100 ms/640–3200 B recommended; even shorter frames accepted. The proxy translates each frame to upstream base64 JSON. Manual commit requires at least 100 ms; send `{"type":"commit"}`. `{"type":"clear"}` discards the provider's buffered audio. No arbitrary client JSON, provider configuration, credentials or paid partial transcription.
- Server speech-start/stop/committed indications carry the provider item ID. The final `conversation.item.input_audio_transcription.completed` includes the stable item ID, transcript and billed seconds; duplicates are suppressed. Errors and close codes are sanitized. A provider receipt, not a partial or connection closure, establishes completion. Android owns recovery and must not replay ambiguous committed audio.
- The relay accepts audio at real-time pace, with a four-second jitter allowance; each active stream has bounded outgoing queues, a 15s connection/configuration watchdog and a 55s inactivity limit (Netlify closes outbound connections after 60s with no traffic). Its 1,790-second maximum is the platform's 30-minute ceiling minus shutdown margin, not the old Function timeout. Reconnect on expiry or connection replacement. No artificial keepalive/ping has been added.
- `POST /api/aksara-voice-tts` JSON `{"text":"...","voice":"voice_1","language":"auto","speed":1}`. The five canonical ILMU v2.1 voices are `voice_1` female, `voice_2` male, `voice_3` higher-pitched male, `voice_4` brighter female, and `voice_5` alternate male. Language auto/ms/en/id/zh/yue and speed 0.8–1.2. Split long text using the official 10,000-character request bound. Voice cloning is not included.
- TTS returns NDJSON: `{"type":"start","sampleRate":48000,"channels":1}`, zero or more `{"type":"audio","audio":"<base64 PCM16 LE mono>"}`, then `{"type":"done","characters":N}` only after an ILMU usage receipt, or `{"type":"error","code":"..."}`. The relay parses ILMU SSE, preserves sample alignment (even across provider chunks), applies backpressure, and aborts upstream on client cancellation. Abrupt EOF is not a successful utterance.

## Admission, usage and deployment settings

Audio uses the same atomic, site-wide ILMU Blobs ledger and common maximum concurrent admissions as text. Current official rates are RM0.0002/second of ASR and RM0.08/1,000 characters of TTS. The ASR relay reserves up to 1,790 seconds (RM0.358) or whatever smaller amount is available within all existing limits, then enforces that audio-byte ceiling. The TTS relay reserves the input character amount before dispatch. Final provider usage settles the existing reservation; an unequivocally refused/never-sent request releases it. An ambiguous interrupted ASR session uses its bounded accepted PCM seconds conservatively rather than claiming zero or clearing provider failure state. Interrupted TTS with no terminal usage retains its original reservation. A process crash leaves the existing expiring ledger hold, which conservatively counts as spent. No additional money allowance is introduced.

The voice ingress lane is 60 handshakes/synthesis requests per minute per existing authenticated identity/network, separate from ordinary chat (12/min), health (3/min) and background/auxiliary (4/min) so sentence-aligned reading does not starve chat. If the existing optional Redis global guard is configured, its voice lane respects a smaller explicit `AKSARA_V5_PER_MINUTE`; voice and chat share the configured optional daily request counter. This is not a new paid concurrency or spend allowance.

No new environment variable is required: retain existing server-side `ILMU_API_KEY`, existing ILMU limits and authentication/guard settings. Node 24 is already declared; `@netlify/server` is pinned for official WebSocket upgrade support. Instance remains small, scale min 0/max 1, Ohio. Voice routes need a manually published Netlify Server production deploy before a new Android release can use them. No extra platform, paid upgrade, or payment method is required. The obsolete `GEMINI_LIVE_MODEL` setting is no longer consumed by this gateway; ordinary Gemini model credentials may still support Adaptive text fallback.

The gateway does not log PCM, speech content, transcripts or keys. ILMU's documented per-request no-capture header is sent on both speech calls; actual speech service enforcement has not been live-verified. Audio still travels to the ILMU service; Android's permission and context-sharing policy must remain explicit.

Netlify credits: a live connection keeps the instance running; at the documented small-instance rate of 3 credits/hour, 30 minutes plus a 5-minute idle tail is approximately 1.75 compute credits, excluding bandwidth/requests. A long-running socket should close when the user stops or leaves audio inactive. The site's Free-plan account and monthly credit allocation remain unchanged; actual usage must be verified in the owner's dashboard, not inferred from the fixture.

## Primary documentation (checked 2026-12-30)

- https://docs.ilmu.ai/docs/api/speech-to-text
- https://docs.ilmu.ai/docs/api/text-to-speech
- https://docs.ilmu.ai/docs/models/pricing
- https://docs.ilmu.ai/docs/platform/request-logging
- https://docs.netlify.com/build/server/api/
- https://docs.netlify.com/build/server/real-time/
- https://docs.netlify.com/build/server/limits/
- https://docs.netlify.com/build/server/

The gateway contract tests use local socket/provider fixtures with no real ILMU inference. They prove route admission, framing, typed controls, all five voices, terminal receipt semantics, sample alignment, cancellation, bounded quota, paid reserve/settle, ingress separation, and no client key exposure. Node 24's native WebSocket authorization header was verified against a local HTTP upgrade fixture. A real Netlify WebSocket upgrade, ILMU live ASR/TTS latency, acoustic quality and production credit usage remain unverified until the owner publishes and tests. Green CI is code/contract evidence, not a live-service or acoustic benchmark.
