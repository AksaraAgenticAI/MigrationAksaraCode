# Android Speech: continuous capture (root-cause fix)

## Root cause
Earlier revisions tiled many one-shot `SpeechRecognizer` sessions. Each `startListening` let the recognition
service open the microphone itself, so every endpoint (silence ~3 s, `ERROR_NO_MATCH`, `ERROR_SPEECH_TIMEOUT`,
the service's own ~60-64 s cap) ended capture, played the service's start/stop cue and needed a restart.
Restart gaps lost audio, and the old retry budget (200 ms, 750 ms, then give up) ended the mic before the user
pressed Stop. The 65 s watchdog and `SpeechReconnectPolicy` were retry/timeout layers over that design.
`e3b1cd9` had the right idea (app-owned PCM) but asked for silence-length segmentation and was dropped in `788f6ac`.

## Design
* One app-owned `AudioRecord` (`PcmCapture`, 16 kHz mono PCM16) runs from Start to the user's Stop/check mark
  and holds `VoiceCaptureOwner.lease`. Audio goes into a 12 s ring (`PcmRing`, in memory only, never persisted).
* The recogniser reads a pipe (`RecognizerIntent.EXTRA_AUDIO_SOURCE`, API 33) with
  `EXTRA_SEGMENTED_SESSION = EXTRA_AUDIO_SOURCE`, so silence does not end the session and the service does not
  open the microphone or play its cue.
* If the service still ends a session (cap, disconnect, no-match) the next one starts on a new pipe from the
  last end-of-speech cursor (`SpeechReplay.resumeCursor`), so nothing is lost and the microphone is never reopened.
  `SpeechRestartPolicy`: silence endpoints restart immediately; service failures back off (250 ms to 3 s) and
  only 6 consecutive failures end the session, with captured text delivered.
* Stop/check: the sink flushes every captured byte, closes the pipe (end-of-audio) and the service finalises.
  Text is delivered once (dictation also streams cumulative text). A 6 s bound keeps what the service has.
* Purposes: dictation, hold, Voice Notes, Live Translation (manual). Auto Conversation keeps shorter end-of-turn
  detection and finishes on the first utterance.
* Engines: Android Speech is the default (`asr_engine_v2` unset). Sherpa ONNX stays built-in and selectable and
  is used below API 33. Whisper is not reintroduced. System (network-capable) recognition still needs consent.

## Not verifiable without a device
Whether the installed recognition service honours `EXTRA_AUDIO_SOURCE` and a segmented audio-source session.
If it ignores it, expect the pre-existing behaviour (service-owned mic) and report the service/device.
