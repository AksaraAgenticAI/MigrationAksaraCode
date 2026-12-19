#!/usr/bin/env python3
"""Stage immutable Scicom ASR weights and the existing pinned Aksara ARM64 JNI."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tempfile

REV = "2468e86fe1110cf9ce546ec97a5923b30db9183e"
REPO = "https://huggingface.co/Scicom-intl/Tiny-Malaysian-STT-Transducer"
FILES = {
    "encoder.int8.onnx": (38973506, "ff00dadbadbc3a7ad06ffb4110fb84c84e9986a9996453790d3719264e32af9a"),
    "decoder.int8.onnx": (6672512, "4402a37175b5e3c3c0c0c043757a491dd20e67347c55d90d3d3e0dec9b7a842e"),
    "joiner.int8.onnx": (3584346, "10c7a3acb2af86c36d26c8d4d37318ef9c546bb8707db9c0e6e47943d68522fe"),
    "tokens.txt": (75767, "5e45859f93c2ee11bbc52cd8394a1c845814f7110fb25b25b68441187d585604"),
}
VAD = {
    "silero_vad.onnx": (
        643854, "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
    ),
    "SILERO-MIT.txt": (
        1075, "2e63e9a38b6e8fc0c7bc37ce174caca1862870856c6daf5697cfb785e925520b",
        "https://raw.githubusercontent.com/snakers4/silero-vad/60b7ffa243625ebdc1070275a29f18c87843786a/LICENSE",
    ),
}
PAYLOAD = {name: (size, digest, f"{REPO}/resolve/{REV}/streaming/640ms/{name}") for name, (size, digest) in FILES.items()} | VAD
LIBRARIES = ("libaksara_speech_local_jni.so", "libsherpa-onnx-c-api.so")


def valid(file, size, digest):
    return file.is_file() and file.stat().st_size == size and hashlib.sha256(file.read_bytes()).hexdigest() == digest


def stage_assets(output):
    assets = output / "assets" / "speech" / "scicom-v1"
    assets.mkdir(parents=True, exist_ok=True)
    for name, (size, digest, url) in PAYLOAD.items():
        dest = assets / name
        if not valid(dest, size, digest):
            with tempfile.TemporaryDirectory(dir=assets) as stage:
                candidate = Path(stage) / name
                subprocess.run(["curl", "--fail", "--location", "--proto", "=https", "--proto-redir", "=https",
                                "--max-filesize", str(size), "--retry", "3", "--max-time", "180",
                                url, "-o", str(candidate)], check=True)
                if not valid(candidate, size, digest):
                    raise ValueError(f"Model size or digest mismatch: {name}")
                candidate.replace(dest)
    return assets


def prepare(output, native):
    assets = stage_assets(output)
    libs = output / "jniLibs" / "arm64-v8a"
    libs.mkdir(parents=True, exist_ok=True)
    for name in LIBRARIES:
        shutil.copyfile(native / name, libs / name)
    # The app already packages the same ONNX Runtime dependency. Never stage a second copy.
    shutil.copyfile(native / "LICENSE", assets / "APACHE-2.0.txt")
    (assets / "NOTICE.txt").write_text(
        f"Scicom (MSC) Bhd: Tiny Malaysian STT Transducer, Apache-2.0.\n"
        f"Source: {REPO}/tree/{REV}/streaming/640ms\n"
        "sherpa-onnx by k2-fsa and contributors, Apache-2.0.\n"
        "Silero VAD by the Silero Team, MIT, ONNX export from k2-fsa.\n",
        encoding="utf-8",
    )


def verify(apk):
    import zipfile
    from collections import Counter
    with zipfile.ZipFile(apk) as archive:
        counts = Counter(archive.namelist())
        for name, (size, digest, _) in PAYLOAD.items():
            path = "assets/speech/scicom-v1/" + name
            with archive.open(path) as stream:
                if counts[path] != 1 or archive.getinfo(path).file_size != size or hashlib.file_digest(stream, "sha256").hexdigest() != digest:
                    raise ValueError(f"Invalid bundled speech asset: {path}")
        for name in (*LIBRARIES, "libonnxruntime.so"):
            assert counts["lib/arm64-v8a/" + name] == 1, f"Missing or duplicate library: {name}"
        for name in ("APACHE-2.0.txt", "NOTICE.txt"):
            assert counts["assets/speech/scicom-v1/" + name] == 1
        assert not any("whisper" in name.lower() for name in counts), "Whisper payload in APK"
    print(f"PASS: bundled Sherpa, exact Scicom weights ({sum(x[0] for x in PAYLOAD.values())} bytes), one ORT, no Whisper payload")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    command = parser.add_subparsers(dest="command", required=True)
    stage = command.add_parser("prepare")
    stage.add_argument("output", type=Path)
    stage.add_argument("native", type=Path)
    model = command.add_parser("model-only")
    model.add_argument("output", type=Path)
    inspect = command.add_parser("verify")
    inspect.add_argument("apk", type=Path)
    args = parser.parse_args()
    if args.command == "prepare":
        prepare(args.output, args.native)
    elif args.command == "model-only":
        print(stage_assets(args.output))
    else:
        verify(args.apk)
