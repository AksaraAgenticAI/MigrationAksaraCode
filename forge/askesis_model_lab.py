#!/usr/bin/env python3
"""Offline research: safetensors metadata, synthetic distillation and INT8.
No installation, downloads, registry mutation or production activation.
"""
import argparse
import json
import platform
import tempfile
from pathlib import Path


def inspect_weights(path):
    from safetensors import safe_open
    path = Path(path)
    if path.suffix != '.safetensors' or path.is_symlink() or not path.is_file():
        raise ValueError('Expected local regular safetensors file')
    # Upstream parser validates format; do not materialize tensors.
    with safe_open(str(path), framework='np') as f:
        tensors = {key: f.get_slice(key).get_shape() for key in f.keys()}
    return {'status': 'metadata-only', 'bytes': path.stat().st_size,
            'tensors': tensors, 'production_activation': False}


def smoke():
    import torch
    from safetensors.torch import save_file, load_file
    torch.set_num_threads(2)
    torch.manual_seed(185)
    teacher = torch.nn.Sequential(torch.nn.Linear(16, 64), torch.nn.Tanh(), torch.nn.Linear(64, 4))
    teacher.requires_grad_(False)
    student = torch.nn.Sequential(torch.nn.Linear(16, 12), torch.nn.Tanh(), torch.nn.Linear(12, 4))
    train, test = torch.randn(512, 16), torch.randn(128, 16)
    with torch.no_grad():
        targets = teacher(train)
        expected = teacher(test)
    opt = torch.optim.AdamW(student.parameters(), lr=0.015)
    def mse():
        with torch.no_grad():
            return float(torch.nn.functional.mse_loss(student(test), expected))
    before = mse()
    for _ in range(300):
        opt.zero_grad()
        torch.nn.functional.mse_loss(student(train), targets).backward()
        opt.step()
    after = mse()
    state = student.state_dict()
    quantized, restored = {}, {}
    for name, value in state.items():
        if name.endswith('weight'):
            scale = value.abs().amax(dim=1, keepdim=True).clamp_min(1e-8) / 127
            q = (value / scale).round().clamp(-127, 127).to(torch.int8)
            quantized[name] = q
            quantized[name + '.scale'] = scale
            restored[name] = q.float() * scale
        else:
            quantized[name] = restored[name] = value
    with tempfile.TemporaryDirectory() as tmp:
        original = Path(tmp) / 'student.safetensors'
        packed = Path(tmp) / 'student-int8.safetensors'
        save_file(state, str(original))
        save_file(quantized, str(packed))
        metadata = inspect_weights(original)
        loaded = load_file(str(original))
        roundtrip = all(torch.equal(v, loaded[k]) for k, v in state.items())
        loaded_q = load_file(str(packed))
        decoded = {k: (loaded_q[k].float() * loaded_q[k + '.scale'] if k.endswith('weight') else loaded_q[k]) for k in state}
        reference = student(test).detach()
        student.load_state_dict(decoded)
        candidate = student(test).detach()
        error = float((reference - candidate).abs().max())
        agreement = float((reference.argmax(1) == candidate.argmax(1)).float().mean())
        invalid = Path(tmp) / 'invalid.safetensors'
        invalid.write_bytes(b'invalid')
        rejected = False
        try:
            inspect_weights(invalid)
        except Exception as exc:
            from safetensors import SafetensorError
            if not isinstance(exc, SafetensorError):
                raise
            rejected = True
        passed = after < before * 0.25 and roundtrip and rejected and error < 0.03 and agreement >= 0.95
        return {'status': 'pass' if passed else 'fail', 'scope': 'synthetic-only',
                'machine': platform.machine(), 'torch': torch.__version__,
                'teacher_parameters': sum(p.numel() for p in teacher.parameters()),
                'student_parameters': sum(p.numel() for p in student.parameters()),
                'heldout_mse_before': before, 'heldout_mse_after': after,
                'safetensors_roundtrip': roundtrip, 'malformed_rejected': rejected,
                'fp32_file_bytes': original.stat().st_size, 'int8_file_bytes': packed.stat().st_size,
                'int8_max_abs_error': error, 'int8_argmax_agreement': agreement,
                'tensor_count': len(metadata['tensors']),
                'quantization_scope': 'weight storage; dequantized FP32 inference, not INT8 acceleration',
                'production_activation': False}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest='operation', required=True)
    sub.add_parser('smoke')
    inspect = sub.add_parser('inspect')
    inspect.add_argument('path')
    args = p.parse_args()
    result = smoke() if args.operation == 'smoke' else inspect_weights(args.path)
    print(json.dumps(result, indent=2))
    return int(result['status'] == 'fail')


if __name__ == '__main__':
    raise SystemExit(main())
