# Aksara AI

**A native Android ecosystem for adaptive intelligence, Linux workstations, research, creativity and everyday tools.**

Adaptive AI selects eligible inference routes according to task, context, capability and observed health rather than a fixed number of providers. ChatGPT Plus is optional authenticated access; Aksara Fallback is the shared free-provider group; the Alibaba Cloud Paid Core roadmap is withdrawn. Local inference depends on installed models and runtime validation. The existing APIsFreeLLM adapter can use its documented alternate domain for eligible standalone public text only after connection failure, without separate quota or provider identity. Studio retains its existing image engines.

Aksara AI brings conversational AI, local intelligence, developer tooling and multimedia into a single Android application, with a dedicated gateway for cloud services. Developed by Shaiful Ridhwan.

[QA releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [Build and device testing](docs/android-rebuild/TESTING.md) · [Workstation delivery](docs/android-rebuild/cortex-full-workstation.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Ecosystem

| Area | Source-level capabilities |
| --- | --- |
| Aksara Intelligence | Capability-based adaptive chat, streaming, context management, deep research, local knowledge, history and privacy controls. |
| Local intelligence | Bundled multilingual E5-Small ONNX embeddings, semantic retrieval and separate local inference, speech and knowledge-graph modules. Local generative and speech runtime availability depends on supported integration, models and verification. |
| Tools and extensions | Skill Plugins, MCP integration and native Android capabilities, subject to permissions and runtime availability. |
| Voice and vision | On-device dictation and hold-to-send where supported, existing Gemini Live Voice Chat, private Voice Notes recording/history, Listening Mode, and Malay–English local text translation with turn-taking. Recorded-file transcription uses the existing Groq gateway only after file-specific consent. Camera Vision and all voice hardware/language capabilities require device acceptance. |
| Cortex Workstation | ARM64 Ubuntu workstation delivery with OpenCode and Hermes; separate in-app Kali Linux runtime. |
| Aksara HUB | Shared browser, literary content, games, cloud image generation, music player and video editor. Online media depends on provider capabilities, availability and playback rights. |
| Aksara Today | Dashboard and system utilities. |
| Android experience | Native Kotlin and Jetpack Compose interface with shared Liquid Glass, modal backdrop focus, and spring motion; native-window blur depends on Android support. |

### Unified Execution Engine

Main Chat reuses the existing Autonomous dispatcher, journal, task cancellation and artifact store. A bounded Android-only resize path accepts one local JPEG/PNG/WebP (`/agent resize image: 1024 px`) and returns a verified PNG without requiring Cortex. Rotation of one JPEG/PNG/WebP by 90, 180 or 270 degrees (`/agent rotate image by 90 degrees`) uses the same private PNG path, with both source dimensions limited to 2048 pixels and no silent resize. The same existing dispatcher can export locally extracted attachment text to PDF, DOCX or TXT (`/agent export attached text as pdf`). For a single supported local MP4/M4A attachment (up to 3.6 MB and 10 minutes), `/agent mute video` copies an H.264 video track into a silent MP4 and `/agent extract audio as m4a` copies an AAC track into M4A. These are bounded remux operations, not general transcoding. `/agent trim audio from 5 to 10 seconds` uses the same AAC remux with integer-second bounds within the known source duration, output timestamps rebased to the first included sample, no re-encoding, and sample-boundary rather than waveform precision. These deterministic operations run before provider selection; their turns are excluded from later cloud history. They are not full-fidelity document conversion or proof of full-document OCR. These are source-level implementations, pending runtime/device verification. Cortex remains Ubuntu ARM64 using the native ELF loader; Automatic in Code and Main Chat share an eligibility-aware agent selection policy; current session, workspace, provider and permission boundaries remain intact. The existing Engineering Runtime inspector attempts bounded JSON-RPC initialize probes for clangd, gopls, rust-analyzer, TypeScript and Pyright in empty temporary directories, plus a GDB MI version response without a target or attach. Other servers remain presence-only. The supervised inspector also attempts clangd diagnostics on a fixed synthetic C++ document, not user source. Equivalent initialize and synthetic diagnostic requests passed on a separate Linux host; Android Cortex, other servers, full editor integration, debugger attach and capability parity remain unverified. Cortex writes its recovery checkpoint durably before native agent dispatch; if the write fails, execution does not start. Exceptions after dispatch without a confirmed outcome retain Outcome Unknown for inspection, without automatic replay. GitHub CLI auth status selects a uniquely active account and its protocol, without exposing token output; ambiguous selection is Unverified. Main Chat Cortex OpenCode requires a matching private-bridge terminal receipt; legacy non-Cortex CLI retains step-stop and per-call evidence handling. Hermes Main Chat reuses the existing finite JSON stream bridge and verifies job/session/admission binding plus a successful final receipt, without enabling native auto-approval. Both share completion predicates with Code. Uncertain agent outcomes are not retry authorization: a queue persists the unknown entry and paused state together, and never automatically replays that entry. The shared dispatch identity rejects foreign session events; Code OpenCode terminal receipts are bound to the exact delivered inbox admission and job/session, while Hermes requires the previously bound session/admission. Shared semantic ink distinguishes evidence and reasoning families; migrated provider, model, voice and Cortex labels follow English-default/Malay UI presentation without changing identifiers or conversation language. Global changed-source audit and device review are separate; legacy screen coverage and full runtime parity are not claimed. Cortex Main Chat and Code now select the same private OpenCode bridge, using a finite policy that stops on a permission request for unattended tasks. Explicit foreground Hermes/OpenCode Chat turns can use the existing shared approval dialog and decision inbox for one-time consent. Both now use one terminal evidence reader, with matching interactive approval closure required in Code and eligible foreground Chat, and no approval auto-grant. Malformed structured output invalidates completion. Chat and Code now use the same owned-process registry with isolated cancellation scopes; incomplete Code execution is Outcome Unknown unless a pre-launch refusal is evidenced. `/agent crop image: 0,0,512,512` crops one local decoded JPEG/PNG/WebP source up to 2048 pixels per side without resizing or inference. Workspace Symbols and Workspace Diagnostics route bounded isolated C/C++, Python, Go and JavaScript/TypeScript snapshots to installed clangd, Pyright, gopls and TypeScript language servers. Symbols require advertised documentSymbol capability and a matching response; diagnostics require matching document URI. Missing servers and unanswered requests remain explicitly unavailable/unverified; server requests for edits or command execution are rejected. The existing workspace artifact preview now has a bounded UTF-8 Source Editor with explicit diagnostics and symbols against an unsaved buffer; edits can be copied or saved as a separate revision without overwriting the original. Explicit cursor hover, completion labels and same-buffer definition requests reuse the bounded inspector; local definition locations can select the corresponding UTF-16 offset. Server edits and command requests are refused, external definition locations omitted, and suggestions are not auto-applied. Project LSP is an explicit workspace-trust session using the real file URI and workspace root, document versions and one retained language-server process for up to 32 requests. It supports diagnostics, symbols, hover, completion labels, and validated same-file/cross-file definition navigation; versionless diagnostics after editing are not accepted as fresh evidence. Save Copy never overwrites the original. Debug at Cursor starts an explicitly approved owned C/C++ snapshot in a retained GDB MI session with exact breakpoint evidence, step over/into/out, continue, locals, stack and stop controls. Both use the existing workspace supervisor and controller job, with bounded session lifetime, ordered replies and cleanup. Real clangd on a Linux host passed project include resolution, cross-file definition, symbols, edited-buffer diagnostics, hover, close and symlink rejection on the extracted script; mocked GDB MI passed finite and persistent control, breakpoint relocation rejection, sequence rejection and close. These are host tests, not Android device acceptance, full agent parity, or arbitrary process attach. Attach to Owned Run explicitly compiles and starts the chosen C/C++ buffer, then requests GDB MI attach only to its live unreaped child after validating parent, executable and Linux start token. Matching GDB-reported PID and stopped event are required, and the identity is checked again before subsequent commands. Additional cursor breakpoints are supported in the retained session. No arbitrary PID attach, privilege escalation or ptrace bypass; device restrictions or early exit report Unverified. A real-child/mock-MI regression covers acceptance, foreign PID refusal and cleanup; it is not real ptrace acceptance. Existing explicit paid media calls now checkpoint Outcome Unknown immediately before the single charged POST; cancellation or failure after dispatch preserves uncertainty and never replays the request. Successful artifact publication closes the checkpoint. No new provider or billing entitlement is implied. Explicit foreground single-agent Hermes/OpenCode non-video Chat tasks now share Code's existing job/session/nonce decision inbox and Chat's existing approval modal. Only once/deny are offered, matched to an admitted job, current request lifetime and validated event. Unattended queue/project/automatic work retains finite fail-closed behavior; no approvals are persisted or replayed. Decision delivery and terminal closure must be verified separately. Source regressions and updated protocol fixtures are included; actual interactive device verification and full upstream parity remain outstanding. Additional legacy Settings, HUB, Code and approval labels use the existing locale selector; protected literary text and route IDs are unchanged. Explicit `/agent run premiumanimate: gemini-omni-1.2-flash SECONDS RESOLUTION ASPECT: prompt` accepts one validated local reference image, sends it with text through the documented Gemini Omni Interactions request, and reuses the existing paid dispatch journal, video receipt recovery, scheduler and MP4 artifact publication. Workspace Sessions on both existing engineering routes lists only locally recorded sessions for the selected workspace and selects the same backend without dispatch or replay. Tool configuration and CLI compatibility inspection are exposed to both routes; unsupported upstream commands report unavailable rather than equivalent capability. Additional Cortex screens use locale-aware display labels and neutral design tokens. Source implementation only; full upstream parity, live provider acceptance and whole-app locale acceptance remain unverified. Explicit `/agent run premiumedit: MODEL SIZE QUALITY: prompt` accepts exactly one local PNG/JPEG/WebP attachment up to 3.6 MB, validates its signature, uses the existing OpenAI BYOK/Hybrid scheduler and official multipart Images Edits endpoint, and shares the single-POST uncertainty journal and verified PNG artifact publication. No automatic upload, fallback or retry. Source Editor now also offers explicitly confirmed Save Original under the existing workspace supervisor: bounded UTF-8, SHA-256 conflict check, no symlink or hard-link target, atomic same-directory replacement, preserved ordinary permission bits, and matching output receipt. External writers ignoring the workspace lock are not covered by an atomic compare-and-swap guarantee. New host regression fixtures added; real provider and device acceptance remain unverified. For an existing Gemini video operation whose valid response ID was durably received, the private task checkpoint stores the operation receipt and SHA-256 credential fingerprint (never the raw key). `/agent run recovervideo: LOCAL_TASK_UUID` performs one read-only GET with the original credential, validates operation identity and completion, imports the verified video as a new artifact and marks the original checkpoint recovered. No POST, automatic replay, or recovery of an unknown operation ID. Both engineering routes also expose bounded workspace SKILL.md discovery without claiming installation, loading or execution. Source implementation; actual provider and device acceptance remain unverified. Android runtime acceptance remains pending. Local pure crop logic passed 6/6 assertions and an equivalent Linux host documentSymbol request passed; neither establishes Android execution or full editor parity. This does not establish full interactive approval parity; the foreground Chat once/deny path has source implementation, not device acceptance. Started external queue tasks without a verified artifact are unknown, even if an unrelated recoverable checkpoint exists. Workspace Diagnostics uses up to four isolated UTF-8 source snapshots (64 KiB each, bounded scan, no project build flags or symlinks) with the installed language-specific server and reports diagnostic lines. An explicit Debugger Target Test builds and launches a fixed owned synthetic executable with GDB, requiring a real breakpoint, source step, actual target variable value and normal inferior exit; it never attaches to other processes or runs user binaries. Equivalent host clangd fixture checks passed 4/4; GDB is absent on the separate host, and Android execution remains unverified. These are source-level changes, not runtime parity or independent tool success. Standalone OpenCode/Hermes remain until actual capability parity. Whisper Base Q5 and other candidates remain Evaluating; the Cortex APK build now requests the pinned Whisper JNI and checks the packaged ARM64 ELF, while independent candidate approval and actual on-device inference are still required. Music Player and Video Editor remain available.

This is an inventory of the merged source and documented integration boundaries, not a guarantee that every feature is operational on every device. The master integration and runtime integrity audit is tracked separately in [PR #119](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/119).

## Distribution: Basic and Full

Both Cortex distributions share the same application, codebase, version and UI. The difference is how the workstation payload is delivered.

| | Basic | Full |
| --- | --- | --- |
| Workstation payload | Downloaded after explicit installation consent | Bundled in the APK |
| First-time workstation installation | Requires network access and a published matching payload | Designed for offline payload installation |
| Payload integrity | APK-pinned SHA-256 and bounded download with verification | Bundled payload verified by the QA pipeline |
| Application capabilities | Same application and workstation design | Same application and workstation design |

Full does not make cloud AI or other network services available offline. Both distributions remain QA builds until their corresponding artifacts and device acceptance have been verified. See [dual distribution implementation](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/118).

## Repository architecture

| Path | Responsibility |
| --- | --- |
| `android-native/app/` | Android application, feature UI, native integrations, chat and workstation orchestration |
| `android-native/engine/runtime/` | Shared runtime module |
| `android-native/engine/voice/` | Voice engine |
| `android-native/engine/local-inference/` | Local inference integration boundary |
| `android-native/engine/speech-local/` | Local speech integration boundary |
| `android-native/engine/knowledge-graph/` | Knowledge graph storage and retrieval module |
| `android-native/engine/avatar/` | Avatar engine |
| `android-native/engine/chess/` | Chess engine |
| `gateway/` | Standalone gateway runtime and regression tests |
| `.github/workflows/` | Source validation, workstation builds, APK QA and gateway workflows |
| `docs/` | Architecture, audit, delivery and testing documentation |

The dedicated gateway is the default Android gateway in the current Gradle configuration; the legacy origin remains an explicit build-time rollback option. E5-Small is an embedding model, not a bundled generative chatbot. See the [P2 integration contract](docs/P2-LOCAL-INTELLIGENCE-INTEGRATION.md) for the distinction between runtime modules and production-ready capabilities.

## Android build

Requirements: JDK 17, Android SDK 36 (compile SDK), and Android 12 (API 31) or newer for installation. The ordinary application targets API 35; workstation/legacy Linux build configurations have additional requirements.

```bash
cd android-native
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest \
  :engine:runtime:testDebugUnitTest \
  :engine:voice:testDebugUnitTest \
  :engine:avatar:testDebugUnitTest \
  :engine:chess:test
```

The command above is the standard Android debug build, not the complete Cortex Workstation packaging pipeline. See [Android build and device testing](docs/android-rebuild/TESTING.md) and [Cortex Workstation delivery notes](docs/android-rebuild/cortex-full-workstation.md) for installation and acceptance steps.

## CI and build ownership

- **Android Source Checks** validates source contracts, gateway regression, workflow syntax, and pull-request Android compilation/JVM tests.
- **Cortex APK QA** follows **Workstation → Cortex**: build the ARM64 Workstation payload, integrate it into the Android application, verify APK contents and signatures, and publish run-bound QA artifacts. The dual-distribution workflow is designed to publish matching Basic and Full APKs and the exact workstation payload after verification.
- **Kali Linux** remains an in-app runtime. Its payload workflow is manual maintenance only and does not own the main APK pipeline.
- **Dedicated Gateway** workflows are migration/preflight utilities. Production-facing acceptance probes are serialized to avoid overlapping provider requests.

## Verification and release status

Aksara AI is under active beta development. A merged source change, successful CI run, verified APK and physical-device acceptance are distinct milestones.

- Root integration and runtime integrity: [Master Repair PR #119](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/119).
- Physical-device acceptance remains necessary, including browser rendering, camera capture, workstation installation and runtime behaviour.
- Persistent signing configuration and distribution/license review remain separate release requirements.
- QA artifacts are not a claim of production readiness or Google Play readiness.

## License and provenance

See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and the [P0 Foundation Audit](docs/P0-FOUNDATION-AUDIT.md). Third-party runtimes, models, media and dependencies retain their respective licenses and usage terms; the repository license does not automatically clear their redistribution.

## Developer

**Shaiful Ridhwan · Aksara AI**

Aksara AI is an independent project combining artificial intelligence, native Android engineering, Linux tooling and creative expression.

---

Documentation baseline: merged main-branch source reviewed on 7 December 2026. Pending audit work is identified separately rather than presented as verified functionality.
