#!/usr/bin/env python3
"""Askesis pretrained experiment 001. Explicit download; offline CPU baseline.
Research only. No package installation, registry mutation or deployment.
"""
import argparse
import hashlib
import importlib.metadata as metadata
import json
import os
import platform
import resource
import shutil
import tempfile
import time
from pathlib import Path

REPO = 'HuggingFaceTB/SmolLM2-135M-Instruct'
REVISION = 'e2c3f7557efbdec707ae3a336371d169783f1da1'
WEIGHT_SHA = '5af571cbf074e6d21a03528d2330792e532ca608f24ac70a143f6b369968ab8c'
FILES = ('config.json', 'generation_config.json', 'model.safetensors',
         'tokenizer.json', 'tokenizer_config.json', 'special_tokens_map.json',
         'merges.txt', 'vocab.json', 'README.md')
PROMPTS = ('What is 2 + 3? Answer with the number only.',
           'What is the capital of France? Answer with the city only.',
           'Explain photosynthesis in one short sentence.',
           'Terangkan maksud memori komputer dalam satu ayat.')


def digest(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError('Expected regular file: ' + str(path))
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()


def verify(root):
    root = Path(root)
    if root.is_symlink() or not root.is_dir():
        raise ValueError('Missing or unsafe model directory')
    manifest_path = root / 'askesis_manifest.json'
    if manifest_path.is_symlink() or not manifest_path.is_file():
        raise ValueError('Missing manifest')
    m = json.loads(manifest_path.read_text())
    if (m.get('repo') != REPO or m.get('revision') != REVISION or
            m.get('production_activation') is not False or
            set(m.get('sha256', {})) != set(FILES)):
        raise ValueError('Unexpected manifest')
    if set(p.name for p in root.iterdir()) != set(FILES) | {'askesis_manifest.json'}:
        raise ValueError('Unexpected model directory entries')
    if m['sha256']['model.safetensors'] != WEIGHT_SHA:
        raise ValueError('Unrecognized official weights')
    for name in FILES:
        if digest(root / name) != m['sha256'][name]:
            raise ValueError('Digest mismatch: ' + name)
    cfg = json.loads((root / 'config.json').read_text())
    if cfg.get('model_type') != 'llama' or cfg.get('auto_map'):
        raise ValueError('Unexpected architecture or remote-code mapping')
    return m


def prepare(root):
    from huggingface_hub import hf_hub_download
    root = Path(root)
    if root.exists() or root.is_symlink():
        raise ValueError('Destination already exists; use verify')
    root.parent.mkdir(parents=True, exist_ok=True)
    if shutil.disk_usage(root.parent).free < 700_000_000:
        raise ValueError('Insufficient disk for model and staging')
    with tempfile.TemporaryDirectory(prefix='.askesis-pretrained-', dir=root.parent) as tmp:
        stage = Path(tmp) / 'model'
        stage.mkdir()
        for name in FILES:
            cached = hf_hub_download(REPO, name, revision=REVISION, token=False)
            shutil.copyfile(cached, stage / name)
        m = {'repo': REPO, 'revision': REVISION, 'license': 'Apache-2.0',
             'sha256': {name: digest(stage / name) for name in FILES},
             'production_activation': False}
        (stage / 'askesis_manifest.json').write_text(json.dumps(m, indent=2))
        verify(stage)
        if root.exists() or root.is_symlink():
            raise ValueError('Destination appeared during download')
        stage.rename(root)
    return {'status': 'import-verified', **m}


def baseline(root):
    m = verify(root)
    os.environ['HF_HUB_OFFLINE'] = '1'
    os.environ['TRANSFORMERS_OFFLINE'] = '1'
    import torch
    from transformers import AutoTokenizer, AutoModelForCausalLM
    torch.set_num_threads(2)
    start = time.monotonic()
    tok = AutoTokenizer.from_pretrained(str(root), local_files_only=True,
                                        trust_remote_code=False)
    model = AutoModelForCausalLM.from_pretrained(
        str(root), local_files_only=True, trust_remote_code=False,
        use_safetensors=True, torch_dtype=torch.float32).eval()
    load_s = time.monotonic() - start
    rows = []
    with torch.inference_mode():
        for prompt in PROMPTS:
            text = tok.apply_chat_template([{'role': 'user', 'content': prompt}],
                                           tokenize=False, add_generation_prompt=True)
            batch = tok(text, return_tensors='pt', add_special_tokens=False)
            start = time.monotonic()
            output = model.generate(**batch, do_sample=False, max_new_tokens=48)
            elapsed = time.monotonic() - start
            new = output[0, batch['input_ids'].shape[1]:]
            rows.append({'prompt': prompt, 'output': tok.decode(new, skip_special_tokens=True),
                         'generated_tokens': new.numel(), 'seconds': elapsed,
                         'tokens_per_second': new.numel() / max(elapsed, 1e-9)})
    return {'status': 'generation-observed' if all(r['output'].strip() for r in rows)
            else 'generation-incomplete', 'scope': 'baseline-only; not quality certification',
            'repo': m['repo'], 'revision': m['revision'], 'machine': platform.machine(),
            'torch': torch.__version__, 'transformers': metadata.version('transformers'),
            'parameters': sum(p.numel() for p in model.parameters()),
            'load_seconds': load_s, 'peak_rss_kib_linux': resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
            'results': rows, 'production_activation': False}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('operation', choices=('prepare', 'verify', 'baseline'))
    p.add_argument('directory', type=Path)
    args = p.parse_args()
    try:
        result = (prepare(args.directory) if args.operation == 'prepare' else
                  baseline(args.directory) if args.operation == 'baseline' else
                  {'status': 'import-verified', **verify(args.directory)})
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return int(result['status'] == 'generation-incomplete')
    except Exception as exc:
        print(json.dumps({'status': 'blocked', 'error': str(exc),
                          'production_activation': False}))
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
