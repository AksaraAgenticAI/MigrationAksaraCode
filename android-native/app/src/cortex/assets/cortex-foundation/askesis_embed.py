#!/usr/bin/env python3
"""Askesis offline E5 embedding cache. Run from ~/askesis; one process at a time."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import time
import numpy as np

from askesis_profile import PROFILE, ROWS
DATA = Path('datasets')/(PROFILE+'.jsonl')
MODEL = Path('models/e5-small/model_O4.onnx')
TOKENIZER = Path('models/e5-small/tokenizer.json')
OUT = Path('embeddings')/PROFILE
MODEL_SHA = '4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0'
TOKENIZER_SHA = '0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39'


def sha(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024*1024), b''):
            h.update(chunk)
    return h.hexdigest()


def write_state(path, state):
    tmp = path.with_suffix('.tmp')
    with tmp.open('w', encoding='utf-8') as f:
        json.dump(state, f, indent=2)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)


def pool(raw, mask):
    if raw.ndim == 3 and raw.shape[:2] == mask.shape and raw.shape[2] == 384:
        active = mask[..., None].astype(np.float32)
        vec = (raw * active).sum(axis=1) / active.sum(axis=1)
    elif raw.ndim == 2 and raw.shape == (len(mask), 384):
        vec = raw
    else:
        raise ValueError(f'Unexpected E5 output: {raw.shape}')
    norm = np.linalg.norm(vec, axis=1, keepdims=True)
    if not np.isfinite(vec).all() or not np.isfinite(norm).all() or (norm <= 0).any():
        raise ValueError('Non-finite or zero embedding')
    vec = (vec / norm).astype(np.float32)
    if not np.allclose(np.linalg.norm(vec, axis=1), 1, atol=1e-4):
        raise ValueError('Normalization failed')
    return vec


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--limit', type=int, default=ROWS, help='Absolute row target, not additional rows')
    p.add_argument('--batch-size', type=int, default=8, choices=[1,2,4,8,16])
    p.add_argument('--threads', type=int, default=2, choices=[1,2])
    args = p.parse_args()
    if not 1 <= args.limit <= ROWS:
        p.error(f'--limit must be 1..{ROWS}')
    rows = [json.loads(line) for line in DATA.read_text(encoding='utf-8').splitlines() if line.strip()]
    labels = np.array([r['label'] for r in rows], dtype=np.int8)
    if len(rows)!=ROWS or set(labels.tolist())!={0,1} or int(labels.sum())!=ROWS//2:
        raise ValueError('Expected balanced profile dataset')
    if len({r['text'].casefold() for r in rows})!=len(rows):
        raise ValueError('Duplicate dataset texts')
    if sha(MODEL)!=MODEL_SHA or sha(TOKENIZER)!=TOKENIZER_SHA:
        raise ValueError('Pinned model/tokenizer checksum mismatch')
    meta = dict(schema=1, dataset_sha256=sha(DATA), model_sha256=MODEL_SHA,
                tokenizer_sha256=TOKENIZER_SHA, rows=len(rows), dimensions=384,
                max_tokens=256, prefix='query: ', dtype='float32')
    OUT.mkdir(parents=True, exist_ok=True)
    state_path = OUT/'state.json'
    xp, yp = OUT/'X.npy', OUT/'y.npy'
    if state_path.exists():
        state=json.loads(state_path.read_text())
        if any(state.get(k)!=v for k,v in meta.items()):
            raise ValueError('Cache provenance mismatch; do not overwrite existing cache')
        x=np.load(xp,mmap_mode='r+',allow_pickle=False)
        y=np.load(yp,allow_pickle=False)
        done=state['completed']
        if x.shape!=(len(rows),384) or x.dtype!=np.float32 or not np.array_equal(y,labels) or not isinstance(done,int) or not 0<=done<=len(rows):
            raise ValueError('Invalid cache or checkpoint')
        for start in range(0,done,1024):
            block=x[start:min(start+1024,done)]
            if not np.isfinite(block).all() or not np.allclose(np.linalg.norm(block,axis=1),1,atol=1e-4):
                raise ValueError('Previously committed vectors failed validation')
    else:
        if xp.exists() or yp.exists():
            raise ValueError('Uncommitted cache files exist; inspect before recreating')
        x=np.lib.format.open_memmap(xp,mode='w+',dtype=np.float32,shape=(len(rows),384))
        np.save(yp,labels,allow_pickle=False)
        x.flush()
        done=0
        write_state(state_path,{**meta,'completed':done})
    print(f'Cache: {done}/{len(rows)}; target: {args.limit}; batch: {args.batch_size}',flush=True)
    if done<args.limit:
        import onnxruntime as ort
        from tokenizers import Tokenizer
        ort.disable_telemetry_events()
        opts=ort.SessionOptions()
        opts.intra_op_num_threads=args.threads
        opts.inter_op_num_threads=1
        opts.log_severity_level=3
        tok=Tokenizer.from_file(str(TOKENIZER))
        tok.enable_truncation(max_length=256)
        tok.enable_padding()
        start=time.monotonic()
        session=ort.InferenceSession(str(MODEL),sess_options=opts,providers=['CPUExecutionProvider'])
        names={i.name for i in session.get_inputs()}
        if not {'input_ids','attention_mask'}<=names or not names<={'input_ids','attention_mask','token_type_ids'}:
            raise ValueError(f'Unexpected input signature: {names}')
        print(f'Model loaded: {time.monotonic()-start:.2f}s',flush=True)
        start=time.monotonic()
        initial=done
        last_saved=done
        try:
            while done<args.limit:
                end=min(done+args.batch_size,args.limit)
                enc=tok.encode_batch(['query: '+r['text'] for r in rows[done:end]])
                feed={'input_ids':np.asarray([e.ids for e in enc],dtype=np.int64),
                      'attention_mask':np.asarray([e.attention_mask for e in enc],dtype=np.int64),
                      'token_type_ids':np.asarray([e.type_ids for e in enc],dtype=np.int64)}
                raw=session.run(['last_hidden_state'],{k:v for k,v in feed.items() if k in names})[0]
                x[done:end]=pool(raw,feed['attention_mask'])
                done=end
                if done-last_saved>=64 or done==args.limit:
                    x.flush()
                    with xp.open('r+b') as f:
                        os.fsync(f.fileno())
                    write_state(state_path,{**meta,'completed':done})
                    last_saved=done
                    elapsed=time.monotonic()-start
                    print(f'Embedded {done}/{len(rows)} | {elapsed:.1f}s | {(done-initial)/max(elapsed,0.001):.2f} rows/s',flush=True)
        except KeyboardInterrupt:
            print(f'Paused. Resume from checkpoint {last_saved}.',flush=True)
            return 130
    print(f'Committed rows: {done}/{len(rows)}',flush=True)
    print('ASKESIS EMBEDDING CACHE PASS' if done==len(rows) else 'ASKESIS EMBEDDING SMOKE PASS',flush=True)
    return 0

if __name__=='__main__':
    raise SystemExit(main())
