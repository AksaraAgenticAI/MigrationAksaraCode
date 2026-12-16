#!/usr/bin/env python3
"""Verify APK packaging, not Android device inference or model approval."""
import json
import struct
import sys
import zipfile
from pathlib import Path

def verify(path):
    with zipfile.ZipFile(path) as apk:
        entry = "lib/arm64-v8a/libaksara_whisper_jni.so"
        assert apk.namelist().count(entry) == 1, "Missing/duplicate Whisper JNI"
        data = apk.read(entry)
        assert data[:6] == b"\x7fELF\x02\x01", "Not little-endian ELF64"
        assert struct.unpack_from("<H", data, 18)[0] == 183, "Not AArch64"
        manifest = json.loads(apk.read("assets/voice-model-candidates.json"))
        assert manifest["status"] == "approved"
        assert [row["id"] for row in manifest["models"]] == ["whisper-base-q5"]
        assert all(row.get("status") == "approved" for row in manifest["models"])
        model = manifest["models"][0]
        assert model["sha256"] == "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"
        assert model["bytes"] == 59707625 and model["license"] == "MIT"
        assert manifest["runtimePins"]["whisper.cpp"] == "2eeeba56e9edd762b4b38467bab96c2517163158"
        assert not any(n.endswith(("ggml-base-q5_1.bin", "ggml-small-q5_1.bin")) for n in apk.namelist())
        return {"apk": Path(path).name, "jni": entry, "bytes": len(data),
                "packaging": "verified", "device_inference": "not_verified", "approval": "approved"}

if __name__ == "__main__":
    print(json.dumps(verify(sys.argv[1]), indent=2))
