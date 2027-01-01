# Aksara Performance V3 and ILMU Voice refinement

## Baseline and preservation

Audited main `feca30eb9adcfa34f368aeb0577789cac4330338`, tree `15f243dc5317830097b3087da378ce7e0a0f4317` after #339. The owner reported the preceding ILMU voice migration passed physical phone evaluation; that does not establish measurements for the new candidate. One consolidated PR, no production deployment or release. Keep the existing Netlify Credit-Based Free Plan and model/quotas, device identity, current context/memory/Thinking modes, personality, fallback, Liquid Glass, Fluidity, living wallpaper, native audio and Cortex. Do not lower response fidelity, context budget, motion rate or visual resolution to meet a performance number.

## UI and runtime evidence

| Execution path | Baseline | Candidate | Evidence and limitation |
|---|---|---|---|
| Growing Markdown prose, nine chapters (62,530 characters) | 26,838,638 paragraph-scan characters | 185,477 | Actual Kotlin fixture; 99.31% less paragraph scan work. |
| Growing Markdown prose, 15 chapters (104,224 characters) | 74,482,318 paragraph-scan characters | 307,616 | Actual Kotlin fixture; 99.59% less paragraph scan work. |
| 2,000 previous message references, 500 tail updates | 1,000,000 references copied | One 2,000-reference owned immutable prefix | Deterministic operation-count fixture; terminal and persistence still use full canonical immutable text. |
| Liquid Glass, light-only change | 12 native uniform setters | 1 | Source work count; same AGSL, geometry, optical source and effect creation. |
| Five-kitten scene, one full frame | 22 repeated common uniform setters | 6 | Identical AGSL and draw calls; 20 explicit temporary float arrays removed. |
| 10,000 archive records, 100 live updates | 1,000,000 archive reads | 10,000 | Kotlin archive grouping fixture; exact ordering/deletion and active conversation retained. |
| Speculative module warm-up | Binds every 700ms; hold 8s; may overlap | One completion-acknowledged speculative preparation at a time | Lifecycle/foreground work gating; user-driven module launches unchanged. |
| JankStats lifecycle | Already re-enabled onStart | Preserved | Earlier source audit false-positive corrected. |

The paragraph counts exclude prefix equality, full immutable string construction, parser/layout and GPU. None of these values are device FPS, frame time, millisecond CPU improvement or hardware energy measurements. Incremental Markdown remains conservative for cross-block math, references, HTML, unsettled fences and arbitrary source replacement. Native compiler and source checks are not a substitute for physical rendering. Existing Baseline Profile is retained; do not fabricate a new profile without capture.

## Owner-reported production voice baseline

The owner observed ASR v4.2 54–108 ms, GLM 5.3 Flash 2.23–9.04 s, and one TTS v2.1 entry approximately 1.12 s. Fourteen fully visible TTS entries in the later console screenshot were all HTTP 200: 1120, 374, 452, 1010, 3610, 1660, 671, 1060, 1620, 242, 1210, 411, 1410, 1150 ms. Median 1090 ms (middle two averaged), nearest-rank p95 3610 ms, maximum 3610 ms, n=14. These are console durations, not microphone-to-speaker latency, network RTT or necessarily first audio. No matched character counts or stage spans are visible; the cause of variation cannot be assigned to text length, queue, upstream compute or buffering from the screenshot alone.

## Voice pipeline and credit-safe overlap

Use the same authenticated Netlify Server realtime PCM16 ASR → existing Adaptive GLM route → ILMU PCM48k TTS → ordered Android playback. Official ASR language hints are `ms`, `en`, `zh`; the chosen Voice Chat language is persisted, Malay by default, applied to ASR, GLM prompt and TTS. Retain other speech modes' existing preferences and provider-supported code-switching. Audio Settings disclosure note is removed from that page only; permission/privacy disclosure remains. No Gemini voice dependency.

A unified text-and-native-tool call can emit visible preface and later produce a tool handoff; a preface is not an irrevocable answer. Do not speak it speculatively, dispatch a duplicate inference, disable tools or force Quick merely to start TTS earlier. A typed `voice_text_committed` stage authorizes overlap only where the gateway can guarantee append-only ordinary visible answer text. Android accepts it only on the correlated voice request before any nonempty delta; the marker is held in the request until the first actual text arrives, so an orphan marker cannot propagate into fallback. The normal terminal path stays available wherever that guarantee is absent.

Observe separate stages: speech stop, ASR final, gateway ingress/admission, GLM first visible token/completion, TTS request/headers/first PCM/completion, actual playback-head/first audible estimate, total turn duration, observed ASR commits and GLM/TTS dispatches. Never include prompt, transcript, text, audio, API key or private identifier in latency telemetry. Character counts and request counts measure workload only. Reuse the existing gateway, audio session and inference credentials; no new paid provider service. Preserve billing settlement and explicit partial/interruption status.

## Controlled gateway evidence, not production latency

60 paired synthetic host trials, each 60 aligned 3,840-byte PCM frames (230,400 bytes); one dispatch and one settlement per turn, identical PCM. Candidate validates canonical aligned base64 and forwards it without 60 decodes and 120 re-encodes; split-sample carry and invalid encodings remain checked.

| Host relay interval | Baseline p50 / p95 / max (ms) | Candidate p50 / p95 / max (ms) |
|---|---:|---:|
| First NDJSON audio | 1.58 / 9.02 / 24.03 | 1.16 / 7.44 / 15.18 |
| Complete relay | 10.15 / 37.36 / 49.97 | 8.93 / 29.12 / 68.76 |

The completion maximum regressed in this finite noisy host sample; report it rather than suppressing it. These numbers measure local proxy processing only, not ILMU time-to-first-audio, the network, voice quality or hardware playback. Replay via `gateway/scripts/profile-voice-relay.mjs`. Actual Node Server fixture with virtual timing also verifies dispatch→first visible text 2,230 ms and dispatch→terminal 5,230 ms, one dispatch and matching text; the delays are fixture inputs, not live model measurements. ASR relay regression tests cover delayed duplicate ACK and new manual utterance before prior commit acknowledgement; duplicate finals do not become new billed commits and new audio is retained.

Ordinary append-only overlap is conditionally usable on existing resolved, non-search writer routes. A client-shaped unresolved voice fixture exercises the existing optional unified opt-out path only when already configured. **Superseded for the unified path:** an app that keeps its spoken preface now receives the marker there too; see [ILMU native voice](../../gateway/docs/ILMU_NATIVE_VOICE.md). As measured for V3: the default unified path cannot promise early committed text while it may still choose a native tool; the patch neither changes this routing nor requests another classifier to force overlap. TTS still streams PCM immediately and can prepare ordered subsequent parts while prior audio plays. Real-world benefits depend on path and workload.

## Controlled Android voice pipeline evidence

Actual Kotlin K2 2.2.21 compile against API 35 stubs/jars; 37/37 engine JVM tests passed, including local real MockWebServer WebSocket/PCM and TTS contracts for Malay, English and Mandarin. Following the final terminal chunk grouping edit, recompiled the focused planner and passed 6/6 including terminal grouping, exact Unicode/order, mismatch/no replay, cancellation and monotonic timing (overlapping tests, not 43 unique tests).

Ten matched synthetic turns per language used identical model sentence delays (20–23 and 90–110 ms) and mock TTS first-PCM delay (12–14 ms). The following are observed host times to first **mock PCM**, not acoustic or real ILMU latency, and nearest-rank p95 equals maximum at n=10.

| Language | Serial terminal-only p50 / p95 / max (ms) | Committed overlap p50 / p95 / max (ms) |
|---|---:|---:|
| Malay | 149 / 332 / 332 | 37 / 109 / 109 |
| English | 141 / 150 / 150 | 36 / 109 / 109 |
| Mandarin | 142 / 215 / 215 | 36 / 48 / 48 |

An earlier noisy matched run produced Malay 155/394/394 → 40/65/65; English 148/203/203 → 40/208/208; Mandarin 152/1903/1903 → 45/119/119. English p95 in that earlier sample regressed; host scheduler jitter is not production evidence. Keep both series rather than treating only favorable samples as the full result. Actual physical acoustic quality, matched production p50/p95, and real underrun values are unverified.

Short terminal-only responses remain one TTS request; long terminal responses use adaptive sentence groups and a single serial synthesis consumer, with the next synthesis able to overlap prior queued/native playback. Bound PCM backpressure and reconcile committed prefix against the authoritative final receipt; no duplicated paid parts. Existing AudioTrack playback-head progress is specifically a native playback proxy and not acoustic output through Bluetooth. The route-observation workload fixture reduces 100 writes over two seconds to four periodic route samples (plus first-write and actual route callbacks); audio bytes and capture/playback ownership remain unchanged.

## Official references

- [ILMU realtime ASR](https://docs.ilmu.ai/docs/api/speech-to-text): 20–100 ms PCM frames, VAD duration and language hint; paid partial intervals are not free incremental final transcripts.
- [ILMU TTS](https://docs.ilmu.ai/docs/api/text-to-speech): model and voices, streaming PCM, provider input limit and billing.
- [Netlify Server limits](https://docs.netlify.com/build/server/limits/) and [realtime](https://docs.netlify.com/build/server/real-time/): 30-minute platform request/socket envelope, outbound 60-second idle limit, reconnect on shutdown; no idle artificial keepalive.
- [Compose performance](https://developer.android.com/develop/ui/compose/performance), [Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics), [Baseline versus Startup Profiles](https://developer.android.com/topic/performance/baselineprofiles/difference-baseline-startup).

## Release-equivalent physical validation

Use existing Forge and Macrobenchmark harnesses. Same APK flavor/device/thermal state, A-B-A controls and at least repeated cold, warm, hot and sustained workloads. Measure p50/p95/p99 frame overrun and maximum; 60 Hz budget 16.67 ms, 120 Hz 8.33 ms when supported. Use the same language/input/model/Thinking Mode for before/after voice measurements; separate end-of-speech, ASR, GLM, TTS and AudioTrack playback latencies. Test Malay, English, Mandarin/code-switching, pauses, interruption, network recovery and long response; scroll while generating, keyboard, Dashboard, Liquid Glass, Gravity, Liquid Touch, living wallpaper, Cortex, Dreaming and simultaneous audio. Visual equivalence and full correct output are acceptance requirements. Report any unobserved stage as unavailable, not zero or guessed. Exact-head Android CI must pass; physical candidate benchmark and live account credits remain separate from controlled local fixtures.

The owner manually publishes the new Netlify production gateway after reviewing and merging, before releasing the new APK. Existing secrets, deployment architecture and Free Plan should remain unchanged.
