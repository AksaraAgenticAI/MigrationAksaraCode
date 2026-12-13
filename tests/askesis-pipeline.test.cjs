const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const dir=path.resolve(__dirname,'../android-native/app/src/cortex/assets/cortex-foundation');
test('Askesis profiles preserve POC and expose five architectures',()=>{
 const p=spawnSync('python3',['-B','-c','from askesis_profile import HIDDEN,name,shapes; import math; assert [name(h) for h in HIDDEN]==["linear385","mlp98817","mlp197633","mlp395265","mlp793617"]; assert [sum(math.prod(s) for s in shapes(h).values()) for h in HIDDEN]==[385,98817,197633,395265,793617]'],{cwd:dir,encoding:'utf8'});
 assert.equal(p.status,0,p.stderr);
});
test('Askesis 125K generator is deterministic, balanced, group-separated',()=>{
 const p=spawnSync('python3',['-B','-c','from askesis_dataset_v1 import generate; from collections import Counter; r=generate(); assert len(r)==125000; assert Counter(x["split"] for x in r)=={"train":100000,"validation":10000,"test":10000,"adversarial":5000}; assert len({x["text"].casefold() for x in r})==len(r); assert Counter(x["label"] for x in r)=={0:62500,1:62500}; f={}; assert all(f.setdefault(x["family"],x["split"])==x["split"] for x in r)'],{cwd:dir,encoding:'utf8',timeout:60000});
 assert.equal(p.status,0,p.stderr);
});
test('Askesis scripts parse without loading native models',()=>{
 const scripts=fs.readdirSync(dir).filter(n=>n.startsWith('askesis_')&&n.endsWith('.py'));
 const p=spawnSync('python3',['-B','-c','import ast,sys; from pathlib import Path; [ast.parse(Path(s).read_text()) for s in sys.argv[1:]]',...scripts],{cwd:dir,encoding:'utf8'});
 assert.equal(p.status,0,p.stderr);
 const b=spawnSync('bash',['-n','aksara-askesis'],{cwd:dir,encoding:'utf8'});assert.equal(b.status,0,b.stderr);
});
