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
        assert manifest["status"] == "evaluation-only"
        assert [row["id"] for row in manifest["models"]] == ["whisper-base-q5"]
        assert all(row.get("status") == "evaluation-only" for row in manifest["models"])
        assert not any(n.endswith(("ggml-base-q5_1.bin", "ggml-small-q5_1.bin")) for n in apk.namelist())
        return {"apk": Path(path).name, "jni": entry, "bytes": len(data),
                "packaging": "verified", "device_inference": "not_verified", "approval": "evaluation-only"}

if __name__ == "__main__":
    print(json.dumps(verify(sys.argv[1]), indent=2))
