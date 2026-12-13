#!/usr/bin/env python3
"""Askesis physical POC: frozen E5 cache, NumPy AdamW, held-out template families.
No network, no model inference, no production deployment. Run from ~/askesis.
"""
import argparse, hashlib, json, os, time
from pathlib import Path
import numpy as np

from askesis_profile import PROFILE, ROWS, HIDDEN, SPLIT_COUNTS, name as model_name
DATA=Path('datasets')/(PROFILE+'.jsonl')
CACHE=Path('embeddings')/PROFILE
OUT=Path('checkpoints')/PROFILE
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
    split={'train':[],'validation':[],'test':[]} if PROFILE=='train_20k' else {k:[] for k in SPLIT_COUNTS}
    owners={}
    for i,r in enumerate(rows):
        if PROFILE=='train_20k':
            lang,idx=r['family'].rsplit('-',1); idx=int(idx)
            if lang!=r['language'] or lang not in ('ms','en','mixed') or not 0<=idx<=7: raise ValueError('Unexpected family')
            key='validation' if idx==3 else 'test' if idx==7 else 'train'
        else:
            key=r['split']
            if key not in split or owners.setdefault(r['family'],key)!=key: raise ValueError('Family leakage')
        split[key].append(i)
    if PROFILE=='train_v1' and {k:len(v) for k,v in split.items()}!=SPLIT_COUNTS: raise ValueError('V1 split size mismatch')
    split={k:np.asarray(v,dtype=np.int64) for k,v in split.items()}
    for k,v in split.items():
        if not len(v) or set(y[v].tolist())!={0,1}: raise ValueError('Bad split '+k)
    provenance={'dataset_sha256':expected['dataset_sha256'],'x_sha256':sha(CACHE/'X.npy'),'y_sha256':sha(CACHE/'y.npy'),'model_sha256':MODEL_SHA,'tokenizer_sha256':TOK_SHA,'split':'family-v1:validation=3,test=7,train=others' if PROFILE=='train_20k' else 'v1-explicit-family-split'}
    return x,y.astype(np.float32),split,provenance

def init(hidden,rng):
    if not hidden: return {'W':rng.normal(0,.02,(384,1)).astype(np.float32),'b':np.zeros(1,np.float32)}
    return {'W1':rng.normal(0,np.sqrt(2/384),(384,hidden)).astype(np.float32),'b1':np.zeros(hidden,np.float32),'W2':rng.normal(0,np.sqrt(1/hidden),(hidden,1)).astype(np.float32),'b2':np.zeros(1,np.float32)}

def sigmoid(z): return 1/(1+np.exp(-np.clip(z,-60,60)))

def forward(x,p):
    if 'W' in p: return (x@p['W']+p['b']).ravel(),None
    z=x@p['W1']+p['b1']; a=np.float32(np.sqrt(2/np.pi)); c=np.float32(.044715)
    t=np.tanh(a*(z+c*z*z*z)); h=.5*z*(1+t)
    return (h@p['W2']+p['b2']).ravel(),(z,t,h)

def grads(x,y,p):
    logits,aux=forward(x,p); d=((sigmoid(logits)-y)/len(y))[:,None]
    if aux is None: return {'W':x.T@d,'b':d.sum(axis=0)}
    z,t,h=aux; a=np.float32(np.sqrt(2/np.pi)); c=np.float32(.044715)
    dz=(d@p['W2'].T)*(.5*(1+t)+.5*z*(1-t*t)*a*(1+3*c*z*z))
    return {'W1':x.T@dz,'b1':dz.sum(axis=0),'W2':h.T@d,'b2':d.sum(axis=0)}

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
    p=init(hidden,rng); m={k:np.zeros_like(v) for k,v in p.items()}; v={k:np.zeros_like(a) for k,a in p.items()}
    best={k:a.copy() for k,a in p.items()}; best_loss=float('inf'); best_epoch=0; stale=0; step=0; epoch=0; history=[]
    config={'schema':1,'hidden':hidden,'seed':args.seed,'batch':args.batch_size,'lr':args.lr,'patience':args.patience,'weight_decay':0.01,'provenance':provenance}
    if ck.exists():
        with np.load(ck,allow_pickle=False) as a:
            meta=json.loads(str(a['meta'].item()))
            if meta['config']!=config: raise ValueError('Checkpoint configuration mismatch: '+name)
            for k in p:
                for prefix,d in [('p_',p),('m_',m),('v_',v),('best_',best)]:
                    q=a[prefix+k]
                    if q.shape!=d[k].shape or not np.isfinite(q).all(): raise ValueError('Bad checkpoint array')
                    d[k]=q.copy()
            epoch,step,best_loss,best_epoch,stale,history=[meta[k] for k in ('epoch','step','best_loss','best_epoch','stale','history')]
            rng.bit_generator.state=meta['rng']
        print(f'{name}: resume epoch {epoch}',flush=True)
    count=sum(a.size for a in p.values()); assert count==(385 if hidden==0 else 386*hidden+1)
    print(f'{name}: {count} trainable parameters',flush=True)
    start=time.monotonic()
    if args.epochs<epoch: raise ValueError('Requested epoch target below committed epoch')
    while epoch<args.epochs and stale<args.patience:
        order=rng.permutation(split['train'])
        for i in range(0,len(order),args.batch_size):
            ix=order[i:i+args.batch_size]; g=grads(x[ix],y[ix],p); step+=1
            for k in p:
                m[k]*=.9; m[k]+=.1*g[k]; v[k]*=.999; v[k]+=.001*g[k]*g[k]
                if k.startswith('W'): p[k]*=1-args.lr*.01
                p[k]-=args.lr*(m[k]/(1-.9**step))/(np.sqrt(v[k]/(1-.999**step))+1e-8)
        epoch+=1
        train_m=metrics(x,y,split['train'],p); val_m=metrics(x,y,split['validation'],p)
        if not np.isfinite(train_m['loss']) or not np.isfinite(val_m['loss']): raise ValueError('Nonfinite training loss')
        history.append({'epoch':epoch,'train':train_m,'validation':val_m})
        if val_m['loss']<best_loss-1e-5:
            best_loss=val_m['loss']; best_epoch=epoch; best={k:a.copy() for k,a in p.items()}; stale=0
        else: stale+=1
        meta={'config':config,'epoch':epoch,'step':step,'best_loss':best_loss,'best_epoch':best_epoch,'stale':stale,'history':history,'rng':rng.bit_generator.state}
        arrays={'meta':np.array(json.dumps(meta))}
        for prefix,d in [('p_',p),('m_',m),('v_',v),('best_',best)]: arrays.update({prefix+k:a for k,a in d.items()})
        atomic_npz(ck,**arrays)
        print(f'{name} | epoch {epoch}/{args.epochs} | train loss {train_m["loss"]:.5f} | val loss {val_m["loss"]:.5f} | val acc {val_m["accuracy"]:.2%} | FP {val_m["fp"]} | {time.monotonic()-start:.1f}s | checkpoint committed',flush=True)
    if best_epoch==0: raise ValueError('No trained model')
    atomic_npz(path/'best.npz',**best)
    report={'architecture':name,'parameters':count,'best_epoch':best_epoch,'completed_epochs':epoch,'optimizer_steps':step,'validation':metrics(x,y,split['validation'],best),'config':config,'history':history,'held_out_test':'not evaluated; reserved for step 10','limitations':'Synthetic template-family split; shared domains and values, not independent real-world evaluation.'}
    atomic_json(path/'training.json',report)
    return report

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--epochs',type=int,default=10); ap.add_argument('--batch-size',type=int,default=256); ap.add_argument('--lr',type=float,default=.001); ap.add_argument('--patience',type=int,default=10); ap.add_argument('--seed',type=int,default=20261213)
    ap.add_argument('--model',choices=['all','both','linear','mlp','256','512','1024','2056'],default='all'); args=ap.parse_args()
    if not 1<=args.epochs<=100 or not 1<=args.batch_size<=1024 or not 0<args.lr<=.1 or args.patience<1: ap.error('invalid configuration')
    x,y,split,provenance=load_data(); OUT.mkdir(parents=True,exist_ok=True)
    atomic_npz(OUT/'split.npz',**split)
    print('Cache verified:',x.shape,x.dtype,flush=True)
    print('Split:',{k:len(a) for k,a in split.items()},flush=True)
    print('Held-out test reserved for evaluation; no test inference during training.',flush=True)
    for hidden in (HIDDEN if args.model=='all' else [0,256] if args.model=='both' else [0] if args.model=='linear' else [256] if args.model=='mlp' else [int(args.model)]):
        r=train(x,y,split,provenance,args,hidden)
        print('Best validation:',r['architecture'],r['validation'],flush=True)
    print('ASKESIS TRAINING PASS (execution only; quality not certified)',flush=True)

if __name__=='__main__':
    try: main()
    except KeyboardInterrupt:
        print('Paused. Resume with the same configuration; incomplete epoch will repeat.',flush=True)
        raise SystemExit(130)
