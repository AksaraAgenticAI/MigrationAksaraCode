#!/usr/bin/env python3
"""Run real CPU ONNX inference and tokenizer checks for the pinned E5-Small artifact pair."""
from __future__ import annotations

import hashlib
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

MODEL_SHA256 = "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0"
TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
DIMENSIONS = 384
MAX_TOKENS = 256


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    if len(sys.argv) != 3:
        raise SystemExit("Usage: verify_e5_onnx_runtime.py MODEL.onnx TOKENIZER.json")
    model_path, tokenizer_path = map(Path, sys.argv[1:])
    if sha256(model_path) != MODEL_SHA256:
        raise SystemExit("Pinned E5 ONNX SHA-256 mismatch.")
    if sha256(tokenizer_path) != TOKENIZER_SHA256:
        raise SystemExit("Pinned E5 tokenizer SHA-256 mismatch.")

    tokenizer = Tokenizer.from_file(str(tokenizer_path))
    tokenizer.enable_truncation(max_length=MAX_TOKENS)
    session = ort.InferenceSession(str(model_path), providers=["CPUExecutionProvider"])
    inputs = {item.name for item in session.get_inputs()}
    required = {"input_ids", "attention_mask"}
    if not required.issubset(inputs) or not inputs.issubset(
        {"input_ids", "attention_mask", "token_type_ids"}
    ):
        raise SystemExit(f"Unsupported E5 ONNX input signature: {sorted(inputs)}")
    if "last_hidden_state" not in {item.name for item in session.get_outputs()}:
        raise SystemExit("Pinned E5 ONNX output 'last_hidden_state' is missing.")

    def embed(text: str, purpose: str) -> np.ndarray:
        encoded = tokenizer.encode(f"{purpose}: {text}")
        ids = np.asarray(encoded.ids, dtype=np.int64).reshape(1, -1)
        mask = np.asarray(encoded.attention_mask, dtype=np.int64).reshape(1, -1)
        if not 1 <= ids.shape[1] <= MAX_TOKENS:
            raise SystemExit("Tokenizer sequence length is outside the 256-token bound.")
        feed = {"input_ids": ids, "attention_mask": mask}
        if "token_type_ids" in inputs:
            feed["token_type_ids"] = np.asarray(encoded.type_ids, dtype=np.int64).reshape(1, -1)
        raw = session.run(["last_hidden_state"], feed)[0]
        if raw.dtype != np.float32:
            raise SystemExit(f"ONNX output dtype {raw.dtype} is incompatible with the Android FloatBuffer runtime.")
        if raw.ndim == 3 and raw.shape == (1, ids.shape[1], DIMENSIONS):
            active = mask.astype(np.float32)[..., None]
            pooled = (raw * active).sum(axis=1)[0] / active.sum()
        elif raw.ndim == 2 and raw.shape == (1, DIMENSIONS):
            pooled = raw[0]
        else:
            raise SystemExit(f"Unexpected E5 output tensor shape: {raw.shape}")
        norm = float(np.linalg.norm(pooled))
        if not np.isfinite(pooled).all() or not np.isfinite(norm) or norm <= 1e-10:
            raise SystemExit("E5 produced a non-finite or zero embedding.")
        normalized = pooled / norm
        if abs(float(np.linalg.norm(normalized)) - 1.0) > 1e-4:
            raise SystemExit("E5 embedding normalization failed.")
        return normalized

    fixtures = [
        ("bagaimana memori semantik berfungsi", "query"),
        ("semantic memory retrieves relevant conversation context", "query"),
        ("كيف يعمل استرجاع الذاكرة الدلالية", "query"),
        ("semantik " * 900, "passage"),
    ]
    vectors = [embed(text, purpose) for text, purpose in fixtures]
    repeated = embed(fixtures[0][0], fixtures[0][1])
    if not np.allclose(vectors[0], repeated, rtol=1e-5, atol=1e-6):
        raise SystemExit("E5 inference is not deterministic for a fixed input.")
    if len(tokenizer.encode(fixtures[-1][0]).ids) > MAX_TOKENS:
        raise SystemExit("Tokenizer truncation did not enforce the sequence bound.")
    print(
        "E5 CPU inference PASS: "
        f"onnxruntime={ort.__version__}, dimensions={DIMENSIONS}, "
        f"fixtures={len(vectors)}, max_tokens={MAX_TOKENS}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
