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


def run(args):
    os.environ['HF_HUB_OFFLINE'] = '1'
    os.environ['TRANSFORMERS_OFFLINE'] = '1'
    import numpy as np
    import torch
    from transformers import AutoTokenizer, AutoModelForCausalLM
    from peft import LoraConfig, get_peft_model
    from safetensors.torch import save_file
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
    params = [p for p in backbone.parameters() if p.requires_grad] + list(head.parameters())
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
    initial = evaluate('validation')
    for epoch in range(args.epochs):
        backbone.train();head.train()
        order = rng.permutation(len(chosen['train']))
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
        print('epoch',epoch+1,'validation',json.dumps(evaluate('validation')),flush=True)
    report = {'status':'research-only','production_activation':False,
              'base_repo':manifest['repo'],'base_revision':manifest['revision'],
              'base_weight_sha256':manifest['sha256']['model.safetensors'],
              'base_causal_lm_parameters':base_count,'student_backbone_parameters':
              sum(p.numel() for p in backbone.parameters()),
              'trainable_parameters':sum(p.numel() for p in params),
              'teacher':'linear385','teacher_checkpoint_sha256':teacher_sha,
              'dataset_provenance':provenance,'seed':185,'epochs':args.epochs,
              'batch':args.batch,'max_tokens':128,'train_rows':len(chosen['train']),
              'initial_validation':initial,'final':{k:evaluate(k) for k in
              ('validation','test','adversarial')},
              'limitations':['Synthetic family splits, not independent human evaluation.',
              'Classification only; no claim of improved language generation.',
              'No resume, export parity, reload proof or deployment in this pilot.']}
    if source.sha(checkpoint)!=teacher_sha:
        raise ValueError('Teacher checkpoint changed during experiment')
    args.output.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='.askesis-transfer-',dir=args.output.parent) as tmp:
        staged=Path(tmp)/'artifact';staged.mkdir()
        backbone.save_pretrained(staged/'adapter',safe_serialization=True)
        save_file({k:v.detach().cpu().contiguous() for k,v in head.state_dict().items()},
                  str(staged/'classifier.safetensors'))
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
    run(p.parse_args())


if __name__=='__main__':
    main()
