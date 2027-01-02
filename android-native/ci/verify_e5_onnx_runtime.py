#!/usr/bin/env python3
"""Run real CPU ONNX inference and tokenizer checks for the pinned E5-Small artifact pair."""
from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

MODEL_SHA256 = "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0"
TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
DIMENSIONS = 384
MAX_TOKENS = 256
# UnifiedContextEngine.MIN_SEMANTIC_SIMILARITY
MIN_SEMANTIC_SIMILARITY = 0.62


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    if len(sys.argv) not in (3,4):
        raise SystemExit("Usage: verify_e5_onnx_runtime.py MODEL.onnx TOKENIZER.json [MEMORY_EVIDENCE.json]")
    model_path, tokenizer_path = map(Path, sys.argv[1:3])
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
    # What the application recalls a saved fact with, measured in the owner's languages on synthetic notes.
    import memory_retrieval_fixtures as retrieval
    recall, problems = retrieval.measure(embed, MIN_SEMANTIC_SIMILARITY)
    print("E5 memory recall:", json.dumps({key: recall[key] for key in ("questions", "first", "first_three", "below_admission", "languages")}))
    for row in recall["cases"]:
        if row["place"] > 1:
            print(f"  place {row['place']}: {row['question']!r} expected {row['expected']!r}, first {row['first']!r}")
    if problems:
        raise SystemExit("E5 memory recall: " + "; ".join(problems))
    # Topics, ideas and which earlier answers go with a question.
    import memory_meaning_fixtures as meaning
    understood, problems = meaning.measure(embed)
    print("E5 memory meaning:", json.dumps(understood))
    if problems:
        raise SystemExit("E5 memory meaning: " + "; ".join(problems))
    if len(sys.argv)==4:
        # A deliberately simple baseline, not a trained or calibrated classifier.
        # Reuses the exact bundled model and same normalized query embedding path.
        import memory_stage_fixtures as stages
        stages.self_test()
        centroids={}
        for label,texts in stages.ANCHORS.items():
            center=np.mean([embed(text,"query") for text in texts],axis=0)
            centroids[label]=center/np.linalg.norm(center)
        rows=[]
        for i,(lang,text,accepted) in enumerate(stages.CASES):
            vector=embed(text,"query")
            sims={key:float(np.dot(vector,center)) for key,center in centroids.items()}
            margin=sims["SAVE"]-sims["SKIP"]
            decision="SAVE" if margin>0 else "SKIP"
            expected="SAVE" if accepted else "SKIP"
            rows.append({"id":i,"language":lang,"expected":expected,"decision":decision,
                         "margin":margin,"correct":decision==expected})
        positive=[r for r in rows if r["expected"]=="SAVE"]
        negative=[r for r in rows if r["expected"]=="SKIP"]
        result={"schema":2,"memory_recall":recall,"memory_meaning":understood,"model_sha256":MODEL_SHA256,"tokenizer_sha256":TOKENIZER_SHA256,
                "fixtures_sha256":hashlib.sha256(json.dumps([stages.CASES,stages.ANCHORS],ensure_ascii=False).encode()).hexdigest(),
                "method":"normalized nearest centroid, fixed zero margin, 8 anchors per class",
                "positive_correct":sum(r["correct"] for r in positive),"positive_total":len(positive),
                "negative_correct":sum(r["correct"] for r in negative),"negative_total":len(negative),
                "false_save_gates":sum(r["decision"]=="SAVE" for r in negative),"cases":rows,
                "limitations":["Synthetic development data, not calibrated or independently held-out.",
                               "Host CPU; no actual Android storage or dispatch.","Classification only, no generation."]}
        output=Path(sys.argv[3]);output.parent.mkdir(parents=True,exist_ok=True)
        output.write_text(json.dumps(result,ensure_ascii=False,indent=2)+"\n")
        print("E5 staged classification:",json.dumps({k:v for k,v in result.items() if k not in ("cases","memory_recall")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
