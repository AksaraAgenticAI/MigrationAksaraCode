"""Evaluation only. Verify observed ONNX digests against the immutable revision.
Do not promote the candidate or publish model bytes. Tokenizer digests are
observations for independent review, not automatic trust anchors."""
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import tempfile

manifest = json.loads(pathlib.Path("android-native/app/src/main/assets/voice-model-candidates.json").read_text())
source = next(m for m in manifest["models"] if m["id"] == "qwen3-asr-06b-int8")["reviewSource"]
repo = source["repository"]
revision = source["revision"]
assert repo == "csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"
assert re.fullmatch(r"[0-9a-f]{40}", revision)
assert {r["file"] for r in source["artifacts"]} == {"conv_frontend.onnx", "encoder.int8.onnx", "decoder.int8.onnx"}
assert set(source["requiredTokenizer"]) == {"tokenizer/merges.txt", "tokenizer/tokenizer_config.json", "tokenizer/vocab.json"}
report = {"status": "evaluation-only", "revision": revision, "repository": repo, "artifacts": [], "tokenizer": [], "license": source["licenseStatus"]}
out = pathlib.Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(prefix="qwen-voice-") as tmp:
    root = pathlib.Path(tmp)
    for row in source["artifacts"] + [{"file": p} for p in source["requiredTokenizer"]]:
        name = row["file"]
        dest = root / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        limit = row.get("bytes", 10_000_000)
        assert 0 < limit <= 1_000_000_000
        url = f"https://huggingface.co/{repo}/resolve/{revision}/{name}"
        subprocess.run(["curl", "--fail", "--location", "--proto", "=https", "--proto-redir", "=https", "--retry", "2", "--max-filesize", str(limit), "--connect-timeout", "20", "--max-time", "600", "--output", str(dest), url], check=True)
        size = dest.stat().st_size
        assert 0 < size <= limit
        with dest.open("rb") as f:
            digest = hashlib.file_digest(f, "sha256").hexdigest()
        item = {"file": name, "bytes": size, "sha256": digest}
        if "sha256" in row:
            assert size == row["bytes"] and digest == row["sha256"], name
            report["artifacts"].append(item)
        else:
            if name.endswith(".json"):
                json.loads(dest.read_text(encoding="utf-8"))
            report["tokenizer"].append(item)
        dest.unlink()
        (out / "review.json").write_text(json.dumps(report, indent=2) + "\n")
report["scope"] = "Artifact identity and tokenizer observations only; no license approval or ASR inference."
(out / "review.json").write_text(json.dumps(report, indent=2) + "\n")
