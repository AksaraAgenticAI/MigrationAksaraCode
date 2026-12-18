#!/usr/bin/env python3
"""Research-only migration of the verified Askesis linear385 checkpoint into
a pinned SmolLM2 backbone using binary distillation and PEFT LoRA.
Run from the existing ~/askesis workspace. No downloads or production activation.
"""
import argparse
import json
import os
import sys
import tempfile
from pathlib import Path

from askesis_pretrained import verify, digest


def distillation_loss(logits, labels, teacher_logits, alpha=0.5, temperature=2.0):
    import torch
    import torch.nn.functional as F
    return ((1-alpha)*F.binary_cross_entropy_with_logits(logits, labels)
            + alpha*temperature**2*F.binary_cross_entropy_with_logits(
                logits/temperature, torch.sigmoid(teacher_logits/temperature)))


def save_resume(path, named, optimizer, config, epoch, initial):
    import json, os, tempfile
    import torch
    from safetensors.torch import save_file
    tensors = {}
    for name, p in named.items():
        tensors['weight.'+name] = p.detach().cpu().contiguous().clone()
        state = optimizer.state[p]
        if set(state) != {'step','exp_avg','exp_avg_sq'}:
            raise ValueError('Unexpected AdamW state')
        for key, value in state.items():
            tensors['adam.'+key+'.'+name] = value.detach().cpu().contiguous().clone()
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix='.resume-', dir=path.parent)
    os.close(fd)
    try:
        save_file(tensors, tmp, metadata={'state':json.dumps({'config':config,'epoch':epoch,'initial':initial},sort_keys=True,allow_nan=False)})
        with open(tmp,'rb') as stream:
            os.fsync(stream.fileno())
        os.replace(tmp,path)
        fd = os.open(path.parent, os.O_RDONLY)
        try: os.fsync(fd)
        finally: os.close(fd)
    finally:
        if os.path.exists(tmp): os.unlink(tmp)


def load_resume(path, named, optimizer, config):
    import json
    import torch
    from safetensors import safe_open
    if path.is_symlink() or not path.is_file():
        raise ValueError('Invalid resume file')
    with safe_open(str(path),framework='pt',device='cpu') as f:
        state=json.loads(f.metadata()['state'])
        if state['config']!=config or type(state['epoch']) is not int or state['epoch']<1:
            raise ValueError('Resume provenance mismatch')
        expected={prefix+name for name in named for prefix in ('weight.','adam.step.','adam.exp_avg.','adam.exp_avg_sq.')}
        if set(f.keys())!=expected: raise ValueError('Resume tensor inventory mismatch')
        staged={}
        for name,p in named.items():
            values={key:f.get_tensor(prefix+name) for key,prefix in [('weight','weight.'),('step','adam.step.'),('exp_avg','adam.exp_avg.'),('exp_avg_sq','adam.exp_avg_sq.')]}
            for key,v in values.items():
                if not torch.isfinite(v).all(): raise ValueError('Nonfinite resume tensor')
                if key=='step':
                    if v.ndim!=0 or v.item()<1 or v.item()!=int(v.item()): raise ValueError('Invalid AdamW step')
                elif v.shape!=p.shape or v.dtype!=p.dtype: raise ValueError('Resume shape/dtype mismatch')
            if (values['exp_avg_sq']<0).any(): raise ValueError('Invalid AdamW variance')
            staged[name]=values
    with torch.no_grad():
        for name,p in named.items():
            values=staged[name]
            p.copy_(values.pop('weight'))
            optimizer.state[p]=values
    return state['epoch'],state['initial']


def run(args):
    os.environ['HF_HUB_OFFLINE'] = '1'
    os.environ['TRANSFORMERS_OFFLINE'] = '1'
    import numpy as np
    import torch
    from transformers import AutoTokenizer, AutoModelForCausalLM
    from peft import LoraConfig, get_peft_model, get_peft_model_state_dict, set_peft_model_state_dict
    from safetensors.torch import save_file, load_file
    from importlib.metadata import version
    sys.path.insert(0, str(args.cortex_scripts.resolve()))
    import askesis_train as source
    from askesis_evaluate import load_frozen, metrics
    torch.set_num_threads(2)
    torch.manual_seed(185)
    if args.output.exists() or args.output.is_symlink():
        raise ValueError('Research output already exists; choose a new directory')
    manifest = verify(args.model)
    available = source.available_bytes()
    if available is not None and available < 2*1024**3:
        raise MemoryError('Conservative 2 GiB available RAM gate; actual peak not yet certified')
    x, y, split, provenance = source.load_data()
    teacher, _ = load_frozen('linear385', provenance)
    checkpoint = source.OUT/'linear385'/'best.npz'
    teacher_sha = source.sha(checkpoint)
    rows = [json.loads(line) for line in source.DATA.read_text(encoding='utf-8').splitlines()
            if line.strip()]
    rng = np.random.default_rng(185)
    def select(key, limit):
        ids = split[key]
        chosen = np.concatenate([rng.permutation(ids[y[ids]==label])[:limit//2]
                                 for label in (0,1)])
        return rng.permutation(chosen)
    chosen = {'train': select('train', args.train_rows),
              **{k: select(k,args.eval_rows) for k in ('validation','test','adversarial')}}
    # Teacher labels are computed only from the validated E5 cache, not re-created
    # from student features. No test examples are used to update student weights.
    teacher_scores = {k: source.forward(x[ids],teacher)[0] for k,ids in chosen.items()}
    tokenizer = AutoTokenizer.from_pretrained(str(args.model), local_files_only=True,
                                              trust_remote_code=False)
    if tokenizer.pad_token_id is None:
        tokenizer.pad_token = tokenizer.eos_token
    tokenizer.padding_side = 'right'
    lm = AutoModelForCausalLM.from_pretrained(str(args.model),local_files_only=True,
        trust_remote_code=False,use_safetensors=True,torch_dtype=torch.float32)
    base_count = sum(p.numel() for p in lm.parameters())
    lm.requires_grad_(False)
    backbone = get_peft_model(lm.model,LoraConfig(r=4,lora_alpha=8,lora_dropout=0.0,
                                  target_modules=['q_proj','v_proj'],bias='none'))
    hidden = lm.config.hidden_size
    del lm
    head = torch.nn.Linear(hidden,1)
    named = {'backbone.'+n:p for n,p in backbone.named_parameters() if p.requires_grad}
    named.update({'head.'+n:p for n,p in head.named_parameters()})
    params = list(named.values())
    if not any(p.requires_grad for p in backbone.parameters()):
        raise RuntimeError('No LoRA parameters selected')
    opt = torch.optim.AdamW(params,lr=1e-4)
    def predict(ids):
        tokens = tokenizer([rows[int(i)]['text'] for i in ids],padding=True,
                           truncation=True,max_length=128,return_tensors='pt')
        hidden_states = backbone(**tokens,use_cache=False,return_dict=True).last_hidden_state
        last = tokens['attention_mask'].sum(1)-1
        return head(hidden_states[torch.arange(len(ids)),last]).flatten()
    def evaluate(key):
        backbone.eval();head.eval()
        ids = chosen[key]
        with torch.no_grad():
            logits = torch.cat([predict(ids[i:i+args.batch]) for i in range(0,len(ids),args.batch)]).numpy()
        t = teacher_scores[key]
        return {'rows':len(ids),'student':metrics(logits,y[ids]),'teacher':metrics(t,y[ids]),
                'teacher_agreement':float(np.mean((logits>=0)==(t>=0)))}
    config = {'schema':1,'model_manifest':manifest,'teacher_sha256':teacher_sha,
              'dataset':provenance,'seed':185,'train_rows':args.train_rows,
              'eval_rows':args.eval_rows,'batch':args.batch,'max_tokens':128,
              'rank':4,'alpha':8,'lr':1e-4,'loss_alpha':0.5,'temperature':2.0,
              'torch':str(torch.__version__),'numpy':np.__version__,
              'transformers':version('transformers'),'peft':version('peft'),
              'trainer_sha256':digest(Path(__file__).resolve())}
    resume_path = args.output.with_name(args.output.name+'.resume.safetensors')
    start_epoch = 0
    if resume_path.exists() or resume_path.is_symlink():
        if not args.resume:
            raise ValueError('Existing checkpoint; use --resume explicitly')
        start_epoch,initial = load_resume(resume_path,named,opt,config)
        if start_epoch>args.epochs: raise ValueError('Requested epochs precede checkpoint')
    else:
        if args.resume: raise ValueError('No checkpoint to resume')
        initial = evaluate('validation')
    for epoch in range(start_epoch,args.epochs):
        backbone.train();head.train()
        # Epoch-addressed permutation, independent of interruption history.
        order = np.random.default_rng(185+epoch).permutation(len(chosen['train']))
        for start in range(0,len(order),args.batch):
            j = order[start:start+args.batch]
            opt.zero_grad()
            logits = predict(chosen['train'][j])
            loss = distillation_loss(logits,torch.tensor(y[chosen['train'][j]]),
                                     torch.tensor(teacher_scores['train'][j]))
            if not torch.isfinite(loss):
                raise ValueError('Nonfinite training loss')
            loss.backward()
            torch.nn.utils.clip_grad_norm_(params,1.0,error_if_nonfinite=True)
            opt.step()
        if source.sha(checkpoint)!=teacher_sha: raise ValueError('Teacher checkpoint changed')
        save_resume(resume_path,named,opt,config,epoch+1,initial)
        print('epoch',epoch+1,'checkpoint committed; validation',json.dumps(evaluate('validation')),flush=True)
    report = {'status':'research-only','production_activation':False,
              'base_repo':manifest['repo'],'base_revision':manifest['revision'],
              'base_weight_sha256':manifest['sha256']['model.safetensors'],
              'base_causal_lm_parameters':base_count,'student_backbone_parameters':
              sum(p.numel() for p in backbone.parameters()),
              'trainable_parameters':sum(p.numel() for p in params),
              'teacher':'linear385','teacher_checkpoint_sha256':teacher_sha,
              'dataset_provenance':provenance,'seed':185,'epochs':args.epochs,
              'batch':args.batch,'max_tokens':128,'train_rows':len(chosen['train']),
              'initial_validation':initial,'resumed_from_epoch':start_epoch,'checkpoint_sha256':digest(resume_path),'final':{k:evaluate(k) for k in
              ('validation','test','adversarial')},
              'limitations':['Synthetic family splits, not independent human evaluation.',
              'Classification only; no claim of improved language generation.',
              'Epoch-boundary resume only; incomplete epochs restart. No independent fresh-process reload, ONNX export parity or deployment in this pilot.']}
    if source.sha(checkpoint)!=teacher_sha:
        raise ValueError('Teacher checkpoint changed during experiment')
    args.output.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='.askesis-transfer-',dir=args.output.parent) as tmp:
        staged=Path(tmp)/'artifact';staged.mkdir()
        backbone.save_pretrained(staged/'adapter',safe_serialization=True)
        save_file({k:v.detach().cpu().contiguous() for k,v in head.state_dict().items()},
                  str(staged/'classifier.safetensors'))
        # Verify serialized adapter tensors and classifier, then reapply to the
        # existing in-memory backbone; this is NOT a fresh-process reload.
        expected = get_peft_model_state_dict(backbone)
        stored = load_file(str(staged/'adapter'/'adapter_model.safetensors'))
        if set(expected)!=set(stored) or not all(torch.equal(expected[k].cpu(),stored[k]) for k in stored):
            raise ValueError('Adapter serialization mismatch')
        saved_head = load_file(str(staged/'classifier.safetensors'))
        if set(saved_head)!=set(head.state_dict()) or not all(torch.equal(v.cpu(),saved_head[k]) for k,v in head.state_dict().items()):
            raise ValueError('Classifier serialization mismatch')
        backbone.eval();head.eval()
        sample = chosen['validation'][:min(args.batch, len(chosen['validation']))]
        with torch.no_grad(): before = predict(sample).clone()
        set_peft_model_state_dict(backbone,stored)
        head.load_state_dict(saved_head,strict=True)
        with torch.no_grad(): after = predict(sample)
        if not torch.allclose(before,after,atol=1e-6,rtol=1e-6) or not torch.equal(before>=0,after>=0):
            raise ValueError('In-memory adapter reload parity failed')
        report['reload']={'scope':'same-instance serialization/reapply','samples':len(sample),
                          'max_abs_logit_error':float((before-after).abs().max()),
                          'decision_disagreements':0}
        report['artifact_sha256']={str(p.relative_to(staged)):digest(p)
            for p in sorted(staged.rglob('*')) if p.is_file()}
        (staged/'report.json').write_text(json.dumps(report,indent=2,allow_nan=False))
        if args.output.exists() or args.output.is_symlink():
            raise ValueError('Output appeared during training')
        staged.rename(args.output)
    print(json.dumps(report,indent=2,allow_nan=False))


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--model',type=Path,required=True)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--cortex-scripts',type=Path,default=Path('/usr/local/bin'))
    p.add_argument('--train-rows',type=int,default=128,choices=[128,256,512,1024])
    p.add_argument('--eval-rows',type=int,default=64,choices=[64,128,256])
    p.add_argument('--epochs',type=int,default=1,choices=[1,2,3])
    p.add_argument('--batch',type=int,default=1,choices=[1,2,4])
    p.add_argument('--resume',action='store_true')
    args=p.parse_args()
    import fcntl
    args.output.parent.mkdir(parents=True,exist_ok=True)
    lock=args.output.with_name(args.output.name+'.lock')
    fd=os.open(lock,os.O_CREAT|os.O_RDWR|os.O_NOFOLLOW,0o600)
    try:
        fcntl.flock(fd,fcntl.LOCK_EX|fcntl.LOCK_NB)
        run(args)
    finally:
        os.close(fd)


if __name__=='__main__':
    main()
