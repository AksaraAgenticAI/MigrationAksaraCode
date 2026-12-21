#!/usr/bin/env python3
"""Actual streaming model regression on 16k English/Malay WAV fixtures."""
import json
import sys
import time
import wave
from pathlib import Path

import numpy as np
import sherpa_onnx

model, english, malay = (Path(arg) for arg in sys.argv[1:4])
recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
    tokens=str(model / "tokens.txt"),
    encoder=str(model / "encoder.int8.onnx"),
    decoder=str(model / "decoder.int8.onnx"),
    joiner=str(model / "joiner.int8.onnx"),
    num_threads=1, sample_rate=16000, feature_dim=80, decoding_method="greedy_search",
    enable_endpoint_detection=False,
)


def clip(path):
    with wave.open(str(path), "rb") as waveform:
        assert (waveform.getframerate(), waveform.getnchannels(), waveform.getsampwidth()) == (16000, 1, 2)
        return np.frombuffer(waveform.readframes(waveform.getnframes()), dtype="<i2").astype(np.float32) / 32768


def words(audio):
    config = sherpa_onnx.VadModelConfig()
    config.silero_vad.model = str(model / "silero_vad.onnx")
    config.silero_vad.threshold = .4
    config.silero_vad.min_silence_duration = .8
    config.silero_vad.min_speech_duration = .15
    config.silero_vad.window_size = 512
    config.silero_vad.max_speech_duration = 45.0
    config.sample_rate = 16000
    config.num_threads = 1
    vad = sherpa_onnx.VoiceActivityDetector(config, buffer_size_in_seconds=60)
    stream = recognizer.create_stream()
    result, ring = [], np.empty(0, dtype=np.float32)
    active = False

    def feed(samples):
        stream.accept_waveform(16000, samples)
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)

    def finish():
        feed(np.zeros(12800, dtype=np.float32))
        stream.input_finished()
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)
        text = recognizer.get_result(stream).strip()
        if text:
            result.append(text)

    for offset in range(0, len(audio), 320):
        piece = audio[offset:offset + 320]
        vad.accept_waveform(piece)
        completed = not vad.empty()
        while not vad.empty():
            vad.pop()
        if active:
            feed(piece)
        else:
            ring = np.concatenate([ring, piece])[-10240:]
            if vad.is_speech_detected() or completed:
                active = True
                feed(ring)
                ring = np.empty(0, dtype=np.float32)
        if active and completed:
            finish()
            stream = recognizer.create_stream()
            active = False
            # Mirrors SpeechUtterances: the closing window seeds the next utterance's pre-roll.
            ring = piece.copy()
    if not active and len(ring):
        feed(ring)
    finish()
    return " ".join(result)


a, b = clip(english), clip(malay)
start = time.perf_counter()
first = words(a)
second = words(b)
assert first and second and first != second, (first, second)
assert not words(np.zeros(16000 * 10, dtype=np.float32)), "silence produced text"
# Hold recognition and the input stream open across both utterances; only the
# decoder resets at a detected endpoint. Compare against independently decoded
# fixtures and verify a word from each / in order, not just a nonempty result.
def tokens(text):
    return "".join(c.lower() if c.isalnum() else " " for c in text).split()

kw1 = set(tokens(first)) - set(tokens(second))
kw2 = set(tokens(second)) - set(tokens(first))
assert kw1 and kw2, (first, second)
reports = {}
for pause in (3, 5, 10, 30):
    combined = words(np.concatenate((a, np.zeros(pause * 16000, dtype=np.float32), b)))
    result = tokens(combined)
    n = next((i for i, word in enumerate(result) if word in kw1), None)
    assert n is not None and any(word in kw2 for word in result[n+1:]), (pause, combined, first, second)
    joined = " ".join(result)
    assert joined.count("i dah bayar") == 1 and joined.count("the tribe") == 1, (pause, combined)
    reports[pause] = combined
print(json.dumps({"scope": "host CPU, reference English and role-played Malaysian speech, not Android", "en": first, "ms": second,
                  "pauses": reports, "elapsed_seconds": round(time.perf_counter() - start, 3)}, ensure_ascii=False))
