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
