# Aksara Microphone / Unified Voice Engine — 10 December 2026

Base: PR #162 merged c1b4a02a. Preserve Liquid Glass, existing Voice Chat, Main Chat composer, provider routing, and existing memory ownership.

## Owner-approved audio scope
Microphone: speech to editable composer text; only explicit hold-to-send may submit a finalized result.
Voice Chat: existing live engine and UI, common ownership/lifecycle.
Voice Notes: recording/transcription, pause/stop, save/history and explicit Send to Chat.
Listening Mode: reuse existing MessageListenEngine for completed replies.
Live Translation: two language selectors, real translated output, read aloud, copy, Auto Conversation.
Audit local candidates (Sherpa-ONNX, whisper.cpp, RTranslator), model/ABI/license/CPU/RAM/power and avoid duplicate runtimes. No background listening or silent cloud fallback.

## First checkpoint
- Screen-scoped Android on-device SpeechRecognizer owner, token-invalidated callbacks, bounded timeout, cancellation, partial text and actual RMS callback.
- Dictation into editable composer; permission on explicit entry.
- Hold-to-send uses gesture acceptance and existing send callback; otherwise retains text as draft. Needs actual-device and race verification.
- Listening Mode reuses existing Listen engine, rather than creating another playback engine.
- Voice Notes receives editable speech segments and can transfer transcript to composer. Raw audio recording, pause/resume, persistence/history and summary/key points remain unimplemented.
- Live Translation runtime and automatic turn taking remain unimplemented. Existing disabled actions remain truthful.
- Existing Sherpa runtime is a compatibility probe, not a loaded speech model. Android recognizer availability and Malay offline language support are device-specific. No capability claim based solely on a class name.
- Single ownership across live session, recognition and audio routing needs deeper lifecycle audit; existing Voice Chat engine not replaced.
- Reconcile prior Personal Intelligence plan (semantic memory consolidation, identity separation, cross-session intelligence, voice/memory integration, README and brain/knowledge/Default Questions sync) with existing merged work; no duplicate memory engine and no unverified capability claims.
- CI, Forge, compilation and physical voice tests not yet verified.

## Second implementation checkpoint
- Voice capture lease shared by app recognition, note recording, and live voice client lifecycle. Stale release cannot cancel a different owner. JVM lease regression fixture added.
- Private M4A recording with actual pause/resume, 10-minute/12 MiB limit, explicit save, private history, playback through existing MessageListenEngine, delete and integration with canonical local erase. Dictating text and raw recording are separate actions; automatic file-to-text transcription is not yet integrated. No parallel microphone owners. Summary/key points prepare a prompt in the composer and require user submission.
- Local Malay/English translation uses pinned ML Kit Translate 17.0.3 (https://developers.google.com/ml-kit/language/translation/android; supported languages include ms). Explicit microphone action initiates recognition; model download Wi-Fi only, translated text stays local, no cloud fallback. Existing playback supports offline voices; automatic turn taking waits for playback completion and stops on errors, dismissal or lifecycle stop. Required provider attribution retained.
- First head afc3ab0 Android compile passed; source failed two legacy UI assertions, updated to check the replacement callbacks and release path. New head still requires CI and physical tests.
- Remaining: actual saved-audio transcription, full advanced audio quality and real local speech capability/model audit, deeper memory/knowledge/README sync, lifecycle/device routing acceptance, and full CI/Forge. No claim of complete UX or offline Malay availability on every phone.


## Third checkpoint: file transcription, audio quality, memory, capability audit

- Existing Android on-device recognition is the active local STT path. Android's documented EXTRA_AUDIO_SOURCE behavior permits an unsupported recognizer to open the microphone instead; do not pass saved audio into it as if file support were assured. https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE
- Saved and draft M4A files can be explicitly sent to the existing Groq Whisper route after a file-specific confirmation. Maximum 3.6 MB, no history/memory, cancellable request, response must prove Groq/audio_transcription. A larger file stays local; no automatic upload or fallback. Cloud configuration and physical behavior remain unverified. Offline file-to-text is not implemented.
- AGC is attached only when Android reports availability; diagnostics distinguish actual enabled status and teardown clears effects. Existing AEC and NS remain. No claims of studio quality or every device supporting the same processing.
- Completed voice user statements with explicit save intent reuse AksaraMemoryProfile, continuous-learning synchronization, encrypted SessionContextStore and existing privacy checks. Canonical voice history invalidates the derived index; no assistant content or raw audio is implicitly learned.
- README, both bundled knowledge registries and native voice brain guidance updated. Local erase includes private note audio/metadata.
- Local model decision: retain the existing Android recognizer as active path; do not ship additional model binaries on this PR without measured evidence.
  - Sherpa-ONNX: repository already pins v2.0.3 and shares ORT 1.31.1 in its build/probe. Upstream lists Qwen3-ASR 0.6B int8 supporting Malay, but model size, transitive licenses, supported ABI, runtime compatibility, real-time factor, thermal behavior and accuracy must be measured. No existing probe proves speech inference. https://k2-fsa.github.io/sherpa/onnx/qwen3-asr/pretrained.html
  - whisper.cpp: upstream Android example and multilingual models are candidates for offline file transcription; a separate JNI/ggml inference runtime would require non-duplication analysis, pinned source, model manifest and actual Malay evaluation. No English-only model qualifies. https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android
  - RTranslator: architecture reference only (ONNX Whisper/NLLB); upstream describes model quantization and nontrivial RAM use. Do not import its code/model assets without reviewing each redistribution license and ORT compatibility. https://github.com/niedev/RTranslator
  - Required acceptance: ARM64 build and native smoke, verified model checksum/license, offline Malay fixture accuracy, cancellation/resource recovery, peak RSS, cold start, real-time factor and battery/thermal tests on representative devices. These are not executed in this checkpoint.
- ML Kit stable 17.0.3 and Malay code ms confirmed in official docs: https://developers.google.com/ml-kit/language/translation/android and https://developers.google.com/ml-kit/language/translation/translation-language-support.
- First compile passed on afc3ab0; source check passed on 71257a5, compile was cancelled by superseding commits. Final head still needs compilation, SBOM/Forge and physical verification. No assurance of crash-free behavior, no unsupported claims about local speech packs.


## Owner-locked additions (2026-12-10)
- Reference: owner screenshots from previous build. Thinking/Adaptive group stays centered and current size; entire underlying header/messages/composer must follow the shared focus layer, with only active panel sharp. No new scrim or redesign.
- Crypto dashboard and detail: price grouped tightly with unsigned percentage on right. Signed source data and accessibility direction retained; semantic green/red, neutral zero.
- Shared Liquid Glass: remove outer modal shadow likely contributing to square corner artifacts; clip optical layer to shared shape. Root cause not proven by screenshots alone; verify Light, Dark and wallpaper variants physically.
- Settings > Voice & Audio > Voice Models: Speech | Translation, no model logos, no individual cards or separators, action icons only. Malay default provision on opening Translation or using it, over Wi-Fi; English is built into ML Kit and cannot be downloaded/deleted. Optional language packs use official RemoteModelManager and downloaded state; no silent optional download. Google API: https://developers.google.com/android/reference/com/google/mlkit/nl/translate/TranslateRemoteModel
- RAM guidance globally: Low End 4–8 GB, Mid Range 6–8 GB, Flagship 8–12 GB. LLM manifest labels changed only, actual admission unchanged. Speech candidates Base Q5 (~60 MB), Small Q5 (~190 MB), Qwen3-ASR 0.6B INT8 (~1 GB) remain evaluation-only.
- Shared model operation owner reused for explicit ML Kit downloads/deletes. ML Kit owns its transport; do not claim byte progress/resume/cancel of underlying Google task. No duplicate downloader. Actual native STT model integration, immutable weight manifests/checksums, generalized shared installer/resource admission, model selection/runtime lifecycle, and offline saved-file transcription remain implementation work. Do not enable candidate downloads until an executable and verified engine is available.
- Baseline 70c4428 passed Android Source Checks (including compile) and Dependency SBOM before these additions. New commits require fresh CI/Forge and physical verification.
