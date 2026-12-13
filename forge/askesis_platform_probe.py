#!/usr/bin/env python3
"""Askesis experimental backend inventory and offline adapter proof.

Standalone research tool; does not install packages, download models, mutate the
Maximum Scale registry, or activate an Android runtime. Run in a trusted venv.
Inventory is discovery only, not compatibility or inference certification.
"""
import argparse
import hashlib
import importlib.metadata as metadata
import json
import platform
import shutil
import sys
from pathlib import Path

PACKAGES = ('numpy', 'onnx', 'onnxruntime', 'torch', 'transformers', 'peft',
            'bitsandbytes', 'safetensors', 'sentence-transformers', 'executorch',
            'ai-edge-litert')
COMMANDS = ('llama-cli', 'llama-quantize', 'llama-bench')


def inventory():
    packages = {}
    for name in PACKAGES:
        try:
            packages[name] = metadata.version(name)
        except metadata.PackageNotFoundError:
            packages[name] = None
    return {'status': 'discovery-only', 'production_activation': False,
            'machine': platform.machine(), 'system': platform.system(),
            'python': platform.python_version(), 'packages': packages,
            'commands': {name: shutil.which(name) for name in COMMANDS}}


def verify_artifact(path, expected):
    if len(expected) != 64 or any(c not in '0123456789abcdef' for c in expected):
        raise ValueError('Expected lowercase SHA-256 digest')
    path = Path(path)
    if path.is_symlink() or not path.is_file():
        raise ValueError('Expected a regular local file, not a symlink')
    digest = hashlib.sha256()
    size = 0
    with path.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
            size += len(chunk)
    if digest.hexdigest() != expected:
        raise ValueError('Artifact digest mismatch')
    return {'status': 'digest-verified-only', 'bytes': size, 'sha256': expected,
            'production_activation': False}


def lora_smoke():
    # Synthetic low-rank teacher: proves basic adapter math and frozen-base
    # training on this runtime, not PEFT or pretrained-model compatibility.
    import torch
    torch.set_num_threads(2)
    rng = torch.Generator().manual_seed(185)
    base = torch.randn(8, 12, generator=rng)
    original = base.clone()
    teacher_a = torch.randn(2, 12, generator=rng) * 0.2
    teacher_b = torch.randn(8, 2, generator=rng) * 0.2
    train = torch.randn(64, 12, generator=rng)
    test = torch.randn(32, 12, generator=rng)
    a = torch.nn.Parameter(torch.randn(2, 12, generator=rng) * 0.05)
    b = torch.nn.Parameter(torch.zeros(8, 2))
    target = base + teacher_b @ teacher_a
    optimizer = torch.optim.AdamW([a, b], lr=0.03, weight_decay=0.0)
    def loss(x):
        return ((x @ (base + b @ a).T - x @ target.T)**2).mean()
    before = float(loss(test).detach())
    for _ in range(200):
        optimizer.zero_grad()
        loss(train).backward()
        optimizer.step()
    after = float(loss(test).detach())
    frozen = bool(torch.equal(base, original) and base.grad is None)
    passed = frozen and after < before * 0.05
    return {'status': 'pass' if passed else 'fail', 'scope': 'synthetic-lora-math-only',
            'torch': torch.__version__, 'machine': platform.machine(),
            'base_parameters': base.numel(), 'trainable_parameters': a.numel()+b.numel(),
            'heldout_mse_before': before, 'heldout_mse_after': after,
            'base_unchanged': frozen, 'production_activation': False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='operation', required=True)
    sub.add_parser('inventory')
    check = sub.add_parser('verify-artifact')
    check.add_argument('path')
    check.add_argument('sha256')
    sub.add_parser('lora-smoke')
    args = parser.parse_args()
    try:
        if args.operation == 'inventory':
            result = inventory()
        elif args.operation == 'verify-artifact':
            result = verify_artifact(args.path, args.sha256)
        else:
            result = lora_smoke()
        print(json.dumps(result, indent=2))
        return int(result['status'] == 'fail')
    except (OSError, ValueError, ImportError, RuntimeError) as exc:
        print(json.dumps({'status': 'blocked', 'error': str(exc),
                          'production_activation': False}), file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main())
