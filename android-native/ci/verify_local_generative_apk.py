"""Verify default/explicitly disabled APK payload without executing an Android binary."""
import argparse
import hashlib
import json
import struct
from pathlib import Path
from zipfile import ZipFile

LIB = "lib/arm64-v8a/libaksara_local_inference_jni.so"
NOTICE = "assets/licenses/llama-cpp-MIT.txt"
EXTRA_NOTICES = ("llama-xxhash-BSD-2-Clause.txt", "llama-yarn-MIT.txt",
                 "llama-ggllm-MIT.txt", "llama-source-attributions.txt")
JNI_PREFIX = b"Java_my_aksara_engine_localinference_LlamaCppNative_native"
SYMBOLS = ("SystemInfo", "Begin", "Cancel", "End", "Load", "Generate", "Unload")



def payload_inventory(archive):
    """Measure ZIP payload without inflating entries; exclude ZIP header overhead."""
    groups = {}
    largest = []
    for entry in archive.infolist():
        if entry.is_dir():
            continue
        name = entry.filename
        category = ("/".join(name.split("/")[:2]) if name.startswith("lib/")
                    else "dex" if name.startswith("classes") and name.endswith(".dex")
                    else name.split("/", 1)[0] if "/" in name else "root")
        row = groups.setdefault(category, {"entries": 0, "compressed_bytes": 0, "uncompressed_bytes": 0})
        row["entries"] += 1
        row["compressed_bytes"] += entry.compress_size
        row["uncompressed_bytes"] += entry.file_size
        largest.append({"name": name, "compressed_bytes": entry.compress_size,
                        "uncompressed_bytes": entry.file_size})
    return {"groups": dict(sorted(groups.items())),
            "largest_entries": sorted(largest, key=lambda row: (-row["compressed_bytes"], row["name"]))[:20],
            "compressed_payload_bytes": sum(row["compressed_bytes"] for row in groups.values()),
            "uncompressed_payload_bytes": sum(row["uncompressed_bytes"] for row in groups.values())}


def verify(path, enabled):
    with ZipFile(path) as archive:
        names = archive.namelist()
        assert len(names) == len(set(names)), "Duplicate APK entries"
        libs = [n for n in names if n.endswith("/libaksara_local_inference_jni.so")]
        assert not any(n.lower().endswith(".gguf") for n in names), "GGUF bundled into APK"
        assert not any(n.rsplit("/", 1)[-1] in {
            "aksara_llama_generation_smoke", "aksara_llama_native_smoke"
        } for n in names), "Native smoke executable in APK"
        assert libs == ([LIB] if enabled else []), "Unexpected local native library or ABI"
        assert (NOTICE in names) == enabled, "Native license notice must track runtime packaging"
        for name in EXTRA_NOTICES:
            asset = "assets/licenses/" + name
            assert (asset in names) == enabled, "Extra notice must track runtime packaging: " + name
            if enabled:
                expected = (Path(__file__).resolve().parents[1] /
                            "engine/local-inference/src/main/assets/licenses" / name).read_bytes()
                assert archive.read(asset) == expected, "Extra notice mismatch: " + name
        catalog_bytes = archive.read("assets/local-model-candidates.json")
        catalog_source = Path(__file__).resolve().parents[1] / "app/src/main/assets/local-model-candidates.json"
        assert catalog_bytes == catalog_source.read_bytes(), "APK catalog differs from reviewed source"
        catalog = json.loads(catalog_bytes)
        assert catalog["status"] == "evaluation-only", "Askesis must remain evaluation-only"
        assert [row["id"] for row in catalog["models"]] == ["askesis-135m"], "Unexpected chat model"
        model = catalog["models"][0]
        assert model["revision"] == "c6f2d396a5faa22c9722908d47e8da81a5d8cebc"
        assert model["sha256"] == "2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d"
        assert model["bytes"] == 105454432 and model["license"] == "Apache-2.0"
        assert "hostAcceptance" not in catalog, "Do not inherit old model acceptance"
        assert catalog["legacyMemory"]["id"] == "qwen35-08b", "Legacy on-disk memory compatibility changed"
        result = {"catalog_sha256": hashlib.sha256(catalog_bytes).hexdigest(),
                  "catalog_models": [row["id"] for row in catalog["models"]],
                  "enabled": enabled, "apk_sha256": hashlib.file_digest(open(path, "rb"), "sha256").hexdigest(),
                  "apk_bytes": Path(path).stat().st_size, "gguf_bundled": False,
                  "payload_inventory": payload_inventory(archive)}
        if enabled:
            data = archive.read(LIB)
            assert data[:6] == b"\x7fELF\x02\x01", "Not ELF64 little-endian"
            assert struct.unpack_from("<H", data, 18)[0] == 183, "Not ARM64"
            assert struct.unpack_from("<H", data, 16)[0] == 3, "Not shared object"
            offset = struct.unpack_from("<Q", data, 32)[0]
            size, count = struct.unpack_from("<HH", data, 54)
            assert size >= 56 and offset + size * count <= len(data)
            alignments = []
            for i in range(count):
                header = offset + size * i
                if struct.unpack_from("<I", data, header)[0] == 1:
                    alignment = struct.unpack_from("<Q", data, header + 48)[0]
                    alignments.append(alignment)
            assert alignments and min(alignments) >= 16384, "Missing 16 KiB ELF alignment"
            for name in SYMBOLS:
                assert JNI_PREFIX + name.encode() + b"\x00" in data, "Missing JNI symbol name: " + name
            notice = archive.read(NOTICE)
            assert notice == (Path(__file__).resolve().parents[1] /
                "engine/local-inference/src/main/assets/licenses/llama-cpp-MIT.txt").read_bytes(), "Notice mismatch"
            result.update({"jni_bytes": len(data), "jni_sha256": hashlib.sha256(data).hexdigest(),
                           "load_alignments": alignments, "jni_symbol_names": list(SYMBOLS),
                           "notice_sha256": hashlib.sha256(notice).hexdigest()})
        return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--enabled", action="store_true")
    mode.add_argument("--disabled", action="store_true")
    args = parser.parse_args()
    print(json.dumps(verify(args.apk, args.enabled), indent=2))
