# Android microphone continuity follow-up

**Scope:** microphone continuity only. Base: post-#253 main `a00a656b2e100c619057b404212fe4e0241a4cd6`. The developer reported composer mic continuity on `cc04259`, and recurrent cues around three seconds after installing the newer official build. Neither a service callback trace from the phone nor a head-to-head run on the same installed speech engine is available.

## What the audit established

- `cc04259` requested 4.0/3.2-second OEM silence hints for composer dictation. `a00a656` requested 30.0/29.2 seconds in manual capture, but still used an OEM-silence-selected segmented session. Both revisions could call `startListening` again on the original client; reusing the client did not keep the underlying recognition session alive.
- The old post-#253 path classified recurring Ready → no-match/time-out after a short pause as an ordinary boundary, reset the budget, and issued another start. A fake OEM produced this second start with the actual old controller in 12/12 trials. This confirms the app mechanism capable of repeating the cue; it does not identify the callback or speech service on the physical phone.
- More aggressive silence hints or hiding cues would not repair continuity. [Android's descriptor-backed segments](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE) allow a participating recognizer to transcribe in segments and keep its session open until the app closes the input. OEM support is optional; platform callbacks and tones need device verification.

## What changed

Manual composer dictation, Voice Notes Dictate and manual Live Translation supply mono PCM16 at 16 kHz from one leased microphone to the existing Android Speech recognizer on API 33+. Audio is not stored or replayed. The app does not add a transport, permission or fallback model. Quiet, RMS and segment events do not restart descriptor recognition. Stop/Confirm close input, allow the final callback to drain once, and retain the accumulated draft if the finish deadline expires. Cancel invalidates callbacks and releases input. Startup and completion still have deadlines; genuine service failures retain bounded recovery. An early descriptor endpoint or an unread pipe selects the compatibility path once during that capture. OEM-owned compatibility cannot promise gapless input; empty endpoint retries are finite, and Android errors remain visible.

Auto Conversation still ends each completed utterance before translation playback. Hold, raw Voice Notes recording, Whisper fallback policy, language readiness, provider behavior, memory, visuals and Cortex Runtime are unchanged. No workflow or release gate is changed.

## Physical gate (developer phone)

1. In the composer, Voice Notes → Dictate, and the manual mic in Live Translation, speak a distinct first phrase. Pause **3, 5, 10, then 30 seconds**, using one new phrase after each pause. Each phrase must appear once, including its first word. Confirm or Stop; there must be no repeated reconnect cue, no phantom listening, and no spontaneous stop during the pauses.
2. Confirm while speech is still settling and check the final words. Cancel a separate session; it must not append a late result or reopen after dismissal. Start a fresh session immediately to verify microphone release.
3. Interrupt recognition (e.g. device microphone privacy toggle), verify a real error or clean exit and draft retention where captured, then re-enable and start a fresh session. Check Auto Conversation still alternates speech and playback without overlapping them.
4. Compare to the last-good build on the same phone and speech service if a cue or missing word persists. Record the installed APK SHA, Android version, active speech service, surface, pause length and whether capture resumed without tapping. A tone that repeats after initial startup, missing first words, or a spontaneous stop is **FAIL**. Source/host/CI results alone leave the phone status **UNVERIFIED**.

The callback fixture tested the real controller of that date against simulated service events; it was pinned to those commits and has since been removed. API compilation, Android CI and the physical gate are separate.
