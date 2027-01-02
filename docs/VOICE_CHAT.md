# Voice Chat: microphone, turns and Bluetooth

How Voice Chat decides that somebody is speaking, what it sends, and how it keeps one conversation in order. The server side is in [ILMU native voice transport](../gateway/docs/ILMU_NATIVE_VOICE.md).

## What was wrong (1 January 2027)

| Report from the owner's phone | Cause found in the code |
|---|---|
| With Bluetooth, Listening and Thinking alternate very fast | Every frame was sent to ILMU, whose own detector (`server_vad`, 500 ms of silence) was the only judge of speech. Each `speech_started` set Listening and **cancelled the answer**; each `speech_stopped` set Thinking, before any word was known. Two small noises were two rounds of this. |
| A fan or the room is heard as speech | Same path. Nothing on the phone told a voice from a noise, and every noise became a transcription request. |
| Captions while nobody spoke | Any text that was not empty was submitted as a question and shown as a caption. Nothing compared it with the sound. |
| Bluetooth is unreliable from the start | The microphone was listened to while the call link was still being negotiated, so the first seconds came from the phone's microphone and the switch happened inside a sentence. Each device event started its own route change, and the same route was asked for again after three seconds. |

**No duplicate capture was found.** `LiveVoiceClient` has one `AudioRecord` and one recogniser connection, `VoiceCaptureLease` keeps dictation, notes and Voice Chat apart, and nothing of the earlier Gemini Voice remains. The suspicion of two pipelines was wrong; the fault was one pipeline with its judge on the far side of the network. The phone now shows both counts in the diagnostics, so this can be checked on a device.

Three smaller faults were found on the way: a transcript that never came left Aksara in Thinking; a route that was given up stayed the preferred microphone; a second of speech after a pause cancelled the first half of the question and lost it.

## How it works now

```
AudioRecord 16 kHz (Android echo cancellation only)
  → SpeechGate: Silero VAD 6.3 on the phone, EchoGuard, start and end of speech
  → VoiceTurns: the only owner of turns
  → WebSocket (manual turns) → Netlify Server → ILMU ASR
  → TranscriptEvidence → question → Adaptive / ILMU GLM → ILMU TTS → AudioTrack
```

- **One judge.** The connection is opened in `mode=manual`, which ILMU documents (`turn_detection: null`). The phone sends sound only while it hears a voice, starting 320 ms before it, and ends the turn itself. ILMU no longer detects speech for Voice Chat. Sound that turns out not to be speech is cleared and never transcribed. The server needs no change for this; its `vad` mode stays for dictation and for older versions of the app.
- **Start and end.** 128 ms of voice (probability .6) opens the gate. 512 ms without voice closes it, up to 800 ms for a person who pauses inside the sentence.
- **Interrupting.** About a quarter of a second of voice silences the answer. The answer is given up only when a valid question follows; a cough or a word to somebody else lets it go on where it stopped.
- **Going on after a pause.** Nothing is asked while you are still speaking or a sentence is still being transcribed, so Aksara does not start to answer over you. If the answer has not been heard yet, the second part is joined to the first question.
- **Own voice.** EchoGuard learns how loudly the answer comes back on this route and lets through only what is clearly louder. A transcript that repeats the answer being spoken is refused.
- **Evidence for words.** A transcript must fit its sound: not more letters than can be said in that time, the script of the chosen language, and not only a sound label such as "[fan]". There is no list of forbidden words.
- **Sessions.** Each transcript belongs to a commit of its own connection. What arrives for an older connection, a discarded sentence or twice is counted as late and changes nothing.
- **Phases.** `enter()` is the only place that changes the phase, and keeps the reason. A conversation that ended cannot be revived by leftover work.
- **Routes.** One job owns route changes; a newer request replaces the one before. A route in use is not asked for again. With a headset, Aksara waits until its microphone really delivers, at most three seconds, and then uses the phone's with a warning.
- **Quiet connections** are kept open with 20 ms of silence every 25 seconds, which is cleared and so never transcribed.

Settings → Audio shows it as **Silero Engine**. It is always on and is not one of the three engines to choose from, because it writes no words.

- **Sound for a recogniser, not for an ear.** Noise suppression and automatic gain are off; echo cancellation stays. [Android's own advice](https://source.android.com/docs/core/audio/implement-pre-processing) is not to suppress noise for speech recognition. The microphone has a buffer of one second and a thread of its own, because sound that is read too late is lost silently. The diagnostics count such losses.

If the detector cannot be loaded, Voice Chat says so and hold-to-talk still works.

## How long a conversation lives (owner decision 2027-01-02)

Until 2 January the microphone, the connection and the sound belonged to the page, so leaving it ended the conversation. They now belong to the process (`VoiceConversation`), and the page is a window on them.

| What happens | The conversation |
|---|---|
| Back to Chat, Code or Explore; Home; another app; the screen is locked | goes on |
| Stop in the Dynamic Island or the notification, Aksara swiped away from the recent apps | ends |
| A phone call | waits, and goes on after it |
| Another app starts to play, or a song asked for by voice | waits without microphone and connection until you open Voice Chat again |
| Five minutes of silence away from the page | ends only if **Settings → Audio → End After 5 Minutes of Silence** is on. It is off unless you choose it. |
| The connection cannot be restored | ends and says so |

Android lets the microphone go on behind other apps only for a foreground service with a notification (`VoiceSessionService`, type `microphone`), started while Aksara is on the screen. If Android refuses the service, the conversation ends within seconds of leaving Aksara instead of becoming deaf without a word. Chat, Thinking Mode and memory are read anew for each question. Another chat begins without the words of the one before.

## What was heard counts

An answer you speak over is kept up to the word that was really played, and ends with "…". The model sees that part, so "sambung tadi" goes on from there. A transcript of only a cough, "ahem" or "hmm" asks nothing, and the answer goes on. A single English "cough" with no answer playing is accepted as a word.

## Diagnostics

Voice Chat → settings button → Audio Device → Audio Diagnostics. It shows open microphones, connections and Android recordings, the devices in use, voice likelihood, room noise, the headset's sample rate, turns heard, sent and asked, sounds refused, late results, interruptions, route changes, and the last phase changes with their reasons. These are counts, levels and times of the current conversation, held in memory. Words, sound and credentials are never part of them.

## Measurements

Host CPU, packaged detector and the shipped Kotlin code. Not a phone, not a Bluetooth link, and not ILMU's recogniser.

Rooms: 560 recordings of ESC-50 (28 kinds, the half that was not used for choosing the values). Speech: 50 Malay sentences of the FLEURS test set, also unseen. "Before" is a **stand-in** for the server's detector, which cannot be run here: one window of probability .5 starts a turn, 500 ms end it.

| | Before (stand-in) | Now |
|---|---:|---:|
| Household and machine sounds that became a turn | 18.9% | 0.9% |
| The same through a hands-free band | 15.4% | 0.4% |
| Coughs, sneezes, laughter, snoring, breathing | 60% | 10% |
| Listening–Thinking rounds per minute of household sound | 2.08 | 0.11 |
| Sentences missed: clear, −46 dBFS, Bluetooth band, fan at 10, 5 and 0 dB | – | 0 of 300 |
| Sentences split by a pause, clear / fan at 5 dB | 18% / 44% | 8% / 16% (joined again) |
| Detector, per 32 ms of sound | – | about 0.13 ms |

What the treatment of the sound costs, in wrong words. 32 Malay sentences of the FLEURS test set, read by Aksara's offline Malay recogniser, with WebRTC's suppressor and gain standing in for the phone's (ILMU may react differently):

| Sound | Wrong words |
|---|---:|
| Clean | 11.5% |
| Bluetooth band (8 kHz) | 12.1% |
| The same, suppressed twice and with automatic gain, as until 2 January | 15.1% |
| Fan at 10 dB | 16.8% |
| The same, suppressed twice and with automatic gain | 20.9% |
| 120 ms lost about once a second | 21.3% |

The detector was chosen by the same test on the other half of the recordings. The older Silero model of the offline recogniser let 23% of household sounds through with that recogniser's values, and 9% with stricter ones; version 6.3 let about 1% through. It costs 1.25 MB. RNNoise and WebRTC's audio processing were not added: a noise suppressor changes the voice for the recogniser, and the detector alone reached the goal.

Regression tests (`engine/voice/src/test`) use the same code: a minute each of silence, fan, air conditioner, wind and household sound on three routes give no turn and no phase change; one sentence gives one turn in every room; twenty minutes of talk in a noisy room stay in order; interrupting, echo, stale results, and "hello, hello" that must never become a Mandarin sentence, an unrelated caption or an invented prompt.

## Limits

- Another person or a television nearby is a voice too. Aksara does not know whose voice it is.
- A cough can still reach the recogniser; its text is then judged. A wrong text as short as the sound cannot be told from a right one.
- A single very short word can be missed. Cut out of Malay sentences and played alone, clear, softly, through a Bluetooth band and beside a fan, 77% of pieces of 0.3 s were accepted, 89% of 0.4 s and 94% of 0.6 s.
- With the phone's loudspeaker and no echo canceller, interrupting needs a clearly louder voice than Aksara's. Hold to talk always works.
- Real headsets, real rooms, battery use and the time to ILMU's answer are measured only on a phone: rows V1–V12 of [Physical QA](PHYSICAL-QA.md).
