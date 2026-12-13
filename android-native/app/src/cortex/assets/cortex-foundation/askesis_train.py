#!/usr/bin/env python3
"""Askesis physical POC: frozen E5 cache, NumPy AdamW, held-out template families.
No network, no model inference, no production deployment. Run from ~/askesis.
"""
import argparse, gc, hashlib, json, os, shutil, time
from pathlib import Path
import numpy as np

from askesis_profile import PROFILE, ARTIFACT_PROFILE, ROWS, HIDDEN, SPLIT_COUNTS, layers, parameters, name as model_name, shapes
DATA=Path('datasets')/(PROFILE+'.jsonl')
CACHE=Path('embeddings')/PROFILE
OUT=Path('checkpoints')/ARTIFACT_PROFILE
MODEL_SHA='4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0'
TOK_SHA='0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39'

def sha(p):
    with p.open('rb') as f: return hashlib.file_digest(f,'sha256').hexdigest()

def atomic_npz(path, **arrays):
    tmp=path.with_suffix('.tmp')
    with tmp.open('wb') as f:
        np.savez(f,**arrays); f.flush(); os.fsync(f.fileno())
    os.replace(tmp,path)

def atomic_json(path, value):
    tmp=path.with_suffix('.tmp')
    with tmp.open('w') as f:
        json.dump(value,f,indent=2,allow_nan=False); f.flush(); os.fsync(f.fileno())
    os.replace(tmp,path)

def load_data():
    rows=[json.loads(s) for s in DATA.read_text(encoding='utf-8').splitlines() if s.strip()]
    state=json.loads((CACHE/'state.json').read_text())
    expected={'schema':1,'dataset_sha256':sha(DATA),'model_sha256':MODEL_SHA,'tokenizer_sha256':TOK_SHA,'rows':ROWS,'dimensions':384,'max_tokens':256,'prefix':'query: ','dtype':'float32','completed':ROWS}
    if any(state.get(k)!=v for k,v in expected.items()): raise ValueError('Cache incomplete or provenance mismatch; do not regenerate blindly')
    x=np.load(CACHE/'X.npy',mmap_mode='r',allow_pickle=False)
    y=np.load(CACHE/'y.npy',allow_pickle=False)
    if len(rows)!=ROWS or x.shape!=(ROWS,384) or x.dtype!=np.float32 or y.shape!=(ROWS,) or not np.array_equal(y,[r['label'] for r in rows]) or set(y.tolist())!={0,1} or y.sum()!=ROWS//2: raise ValueError('Cache shape or label mismatch')
    if len({r['text'].casefold() for r in rows})!=ROWS: raise ValueError('Duplicate text')
    for start in range(0,len(x),1024):
        a=x[start:start+1024]
        if not np.isfinite(a).all() or not np.allclose(np.linalg.norm(a,axis=1),1,atol=1e-4): raise ValueError('Invalid cached vectors')
    # Entire template families held out; same domain/value vocabulary may recur.
    # This is not an independently authored evaluation.
    split={k:[] for k in SPLIT_COUNTS}
    owners={}
    for i,r in enumerate(rows):
        key=r['split']
        if key not in split or owners.setdefault(r['family'],key)!=key: raise ValueError('Family leakage')
        split[key].append(i)
    if {k:len(v) for k,v in split.items()}!=SPLIT_COUNTS: raise ValueError('V1 split size mismatch')
    split={k:np.asarray(v,dtype=np.int64) for k,v in split.items()}
    for k,v in split.items():
        if not len(v) or set(y[v].tolist())!={0,1}: raise ValueError('Bad split '+k)
    provenance={'dataset_sha256':expected['dataset_sha256'],'x_sha256':sha(CACHE/'X.npy'),'y_sha256':sha(CACHE/'y.npy'),'model_sha256':MODEL_SHA,'tokenizer_sha256':TOK_SHA,'split':'v1-explicit-family-split'}
    return x,y.astype(np.float32),split,provenance

def init(hidden,rng):
    dims=layers(hidden)
    p={}
    for i,(a,b) in enumerate(zip(dims,dims[1:]),1):
        w=rng.standard_normal((a,b),dtype=np.float32)
        w*=np.float32(.02 if hidden==0 else np.sqrt((1 if i==len(dims)-1 else 2)/a))
        p[f'W{i}']=w
        p[f'b{i}']=np.zeros(b,np.float32)
    return p

def sigmoid(z): return 1/(1+np.exp(-np.clip(z,-60,60)))

A=np.float32(np.sqrt(2/np.pi))
C=np.float32(.044715)

def forward(x,p,retain=False):
    a=x
    saved=[]
    depth=len(p)//2
    for i in range(1,depth+1):
        z=a@p[f'W{i}']+p[f'b{i}']
        if i==depth:
            if retain:saved.append((a,None,None))
            return z.ravel(),saved if retain else None
        t=np.tanh(A*(z+C*z*z*z))
        if retain:saved.append((a,z,t))
        a=np.float32(.5)*z*(1+t)
    raise ValueError('Empty network')

def grads(x,y,p):
    logits,saved=forward(x,p,retain=True)
    d=((sigmoid(logits)-y)/len(y))[:,None]
    g={}
    for i in range(len(saved),0,-1):
        a,z,t=saved[i-1]
        if z is not None:
            d*=np.float32(.5)*(1+t)+np.float32(.5)*z*(1-t*t)*A*(1+3*C*z*z)
        g[f'W{i}']=a.T@d
        g[f'b{i}']=d.sum(axis=0)
        if i>1:d=d@p[f'W{i}'].T
    return g

def available_bytes():
    try:
        with open('/proc/meminfo') as f:
            for line in f:
                if line.startswith('MemAvailable:'): return int(line.split()[1])*1024
    except (OSError,ValueError):pass
    return None

def batch_for(hidden,requested=0,available=None):
    # Conservative width-based ceiling. 6 weight-sized arrays + runtime headroom.
    cap=256 if hidden==0 else 128 if hidden<=1024 else 64 if hidden<=4096 else 32
    if requested:cap=min(cap,requested)
    avail=available_bytes() if available is None else available
    fixed=parameters(hidden)*4*6+192*1024**2
    if avail is not None:
        if avail<fixed+64*1024**2:raise MemoryError('Insufficient available memory for this architecture; pause and resume when resources permit')
        per_row=4*sum(layers(hidden))*12
        cap=min(cap,max(1,(avail-fixed-64*1024**2)//per_row))
    return int(cap)

def adamw(p,m,v,g,step,lr):
    # Chunk each tensor to bound temporary optimizer allocations.
    for k,w in p.items():
        wf=w.reshape(-1); mf=m[k].reshape(-1); vf=v[k].reshape(-1); gf=g[k].reshape(-1)
        for start in range(0,wf.size,262144):
            sl=slice(start,start+262144)
            mm=mf[sl]; vv=vf[sl]; gg=gf[sl]; ww=wf[sl]
            mm*=.9; mm+=.1*gg; vv*=.999; vv+=.001*gg*gg
            if k.startswith('W'):ww*=1-lr*.01
            ww-=lr*(mm/(1-.9**step))/(np.sqrt(vv/(1-.999**step))+1e-8)

def metrics(x,y,idx,p,batch=256):
    logits=np.concatenate([forward(x[idx[i:i+batch]],p)[0] for i in range(0,len(idx),batch)])
    target=y[idx]; pred=logits>=0; true=target==1
    loss=float(np.mean(np.logaddexp(0,logits)-target*logits))
    tp=int((pred&true).sum()); tn=int((~pred&~true).sum()); fp=int((pred&~true).sum()); fn=int((~pred&true).sum())
    return {'loss':loss,'accuracy':(tp+tn)/len(idx),'precision':tp/max(1,tp+fp),'recall':tp/max(1,tp+fn),'false_positive_rate':fp/max(1,fp+tn),'tp':tp,'tn':tn,'fp':fp,'fn':fn}

def train(x,y,split,provenance,args,hidden):
    name=model_name(hidden)
    path=OUT/name; path.mkdir(parents=True,exist_ok=True)
    ck=path/'resume.npz'; rng=np.random.default_rng(args.seed)
    batch=batch_for(hidden,args.batch_size)
    if shutil.disk_usage(path).free < parameters(hidden)*4*10+128*1024**2:raise OSError('Insufficient checkpoint storage')
    p=init(hidden,rng); m={k:np.zeros_like(v) for k,v in p.items()}; v={k:np.zeros_like(a) for k,a in p.items()}
    best={k:a.copy() for k,a in p.items()}; best_loss=float('inf'); best_epoch=0; stale=0; step=0; epoch=0; history=[]
    config={'schema':2,'hidden':hidden,'layers':list(layers(hidden)),'seed':args.seed,'batch':batch,'lr':args.lr,'patience':args.patience,'weight_decay':0.01,'provenance':provenance}
    if ck.exists():
        with np.load(ck,allow_pickle=False) as a:
            meta=json.loads(str(a['meta'].item()))
            # Preserve optimizer batch on resume; do not silently change its history.
            prior=meta['config']['batch']
            if prior>batch:raise MemoryError('Resume requires original batch capacity; free resources first')
            batch=prior;config['batch']=batch
            if meta['config']!=config: raise ValueError('Checkpoint configuration mismatch: '+name)
            for k in p:
                for prefix,d in [('p_',p),('m_',m),('v_',v),('best_',best)]:
                    q=a[prefix+k]
                    if q.shape!=d[k].shape or not np.isfinite(q).all(): raise ValueError('Bad checkpoint array')
                    d[k]=q.copy()
            epoch,step,best_loss,best_epoch,stale,history=[meta[k] for k in ('epoch','step','best_loss','best_epoch','stale','history')]
            rng.bit_generator.state=meta['rng']
        print(f'{name}: resume epoch {epoch}',flush=True)
    count=sum(a.size for a in p.values()); assert count==parameters(hidden)
    print(f'{name}: {count} trainable parameters | batch {batch}',flush=True)
    start=time.monotonic()
    if args.epochs<epoch: raise ValueError('Requested epoch target below committed epoch')
    while epoch<args.epochs and stale<args.patience:
        order=rng.permutation(split['train'])
        for i in range(0,len(order),batch):
            ix=order[i:i+batch]; g=grads(x[ix],y[ix],p); step+=1
            adamw(p,m,v,g,step,args.lr)
            del g
        epoch+=1
        train_m=metrics(x,y,split['train'],p,batch=batch); val_m=metrics(x,y,split['validation'],p,batch=batch)
        if not np.isfinite(train_m['loss']) or not np.isfinite(val_m['loss']): raise ValueError('Nonfinite training loss')
        history.append({'epoch':epoch,'train':train_m,'validation':val_m})
        if val_m['loss']<best_loss-1e-5:
            best_loss=val_m['loss']; best_epoch=epoch; stale=0
            for k in p:np.copyto(best[k],p[k])
        else: stale+=1
        meta={'config':config,'epoch':epoch,'step':step,'best_loss':best_loss,'best_epoch':best_epoch,'stale':stale,'history':history,'rng':rng.bit_generator.state}
        arrays={'meta':np.array(json.dumps(meta))}
        for prefix,d in [('p_',p),('m_',m),('v_',v),('best_',best)]: arrays.update({prefix+k:a for k,a in d.items()})
        atomic_npz(ck,**arrays)
        print(f'{name} | epoch {epoch}/{args.epochs} | train loss {train_m["loss"]:.5f} | val loss {val_m["loss"]:.5f} | val acc {val_m["accuracy"]:.2%} | FP {val_m["fp"]} | {time.monotonic()-start:.1f}s | checkpoint committed',flush=True)
    if best_epoch==0: raise ValueError('No trained model')
    atomic_npz(path/'best.npz',**best)
    report={'architecture':name,'parameters':count,'best_epoch':best_epoch,'completed_epochs':epoch,'optimizer_steps':step,'validation':metrics(x,y,split['validation'],best,batch=batch),'config':config,'history':history,'held_out_test':'not evaluated; reserved for step 10','limitations':'Synthetic template-family split; shared domains and values, not independent real-world evaluation.'}
    atomic_json(path/'training.json',report)
    return report

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--epochs',type=int,default=100); ap.add_argument('--batch-size',type=int,default=0); ap.add_argument('--lr',type=float,default=.001); ap.add_argument('--patience',type=int,default=10); ap.add_argument('--seed',type=int,default=20261213)
    ap.add_argument('--model',choices=['all','linear','1024','4096','8096','10256'],default='all'); args=ap.parse_args()
    if not 1<=args.epochs<=100 or not 0<=args.batch_size<=256 or not 0<args.lr<=.1 or args.patience<1: ap.error('invalid configuration')
    x,y,split,provenance=load_data(); OUT.mkdir(parents=True,exist_ok=True)
    atomic_npz(OUT/'split.npz',**split)
    print('Cache verified:',x.shape,x.dtype,flush=True)
    print('Split:',{k:len(a) for k,a in split.items()},flush=True)
    print('Held-out test reserved for evaluation; no test inference during training.',flush=True)
    for hidden in (HIDDEN if args.model=='all' else [0] if args.model=='linear' else [int(args.model)]):
        r=train(x,y,split,provenance,args,hidden)
        print('Best validation:',r['architecture'],r['validation'],flush=True)
        del r; gc.collect()
    print('ASKESIS TRAINING PASS (execution only; quality not certified)',flush=True)

if __name__=='__main__':
    try: main()
    except KeyboardInterrupt:
        print('Paused. Resume with the same configuration; incomplete epoch will repeat.',flush=True)
        raise SystemExit(130)
