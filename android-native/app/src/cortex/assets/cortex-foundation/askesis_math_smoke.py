#!/usr/bin/env python3
"""Small deterministic math and ONNX contract checks only; no corpus training."""
import tempfile
from pathlib import Path
import numpy as np
import onnxruntime as ort
import askesis_train as t
import askesis_evaluate as e
from askesis_profile import HIDDEN, parameters, shapes

assert [parameters(h) for h in HIDDEN]==[385,2503697,10002449,28224833,37726585]
rng=np.random.default_rng(31)
x=rng.normal(0,.1,(4,384)).astype(np.float32)
y=np.array([0,1,0,1],np.float32)
# Tiny hidden dimensions exercise the exact same generic multi-layer code, without
# allocating or training the real maximum models in CI.
dims=(384,7,5,3,1)
p={}
for i,(a,b) in enumerate(zip(dims,dims[1:]),1):
    p[f'W{i}']=rng.normal(0,.2,(a,b)).astype(np.float32)
    p[f'b{i}']=rng.normal(0,.05,b).astype(np.float32)
g=t.grads(x,y,p)
def loss():
    z=t.forward(x,p)[0].astype(np.float64)
    return np.mean(np.logaddexp(0,z)-y*z)
for k,w in p.items():
    for index in [tuple(0 for _ in w.shape),tuple(n-1 for n in w.shape)]:
        old=w[index]; eps=np.float32(.005)
        w[index]=old+eps; hi=loss()
        w[index]=old-eps; lo=loss()
        w[index]=old
        assert np.isclose(g[k][index],(hi-lo)/(2*eps),atol=2e-5,rtol=.025), (k,index,g[k][index],(hi-lo)/(2*eps))
before=loss()
m={k:np.zeros_like(v) for k,v in p.items()}
v={k:np.zeros_like(w) for k,w in p.items()}
t.adamw(p,m,v,g,1,.001)
assert loss()<before
with tempfile.TemporaryDirectory() as d:
    path=Path(d)/'tiny.onnx'
    e.export_onnx(p,path)
    sess=ort.InferenceSession(str(path),sess_options=e.session_opts(ort),providers=['CPUExecutionProvider'])
    expected=t.forward(x,p)[0]
    actual=sess.run(['logits'],{'embedding':x})[0].ravel()
    assert np.allclose(expected,actual,atol=1e-5,rtol=1e-5)
    assert np.array_equal(expected>=0,actual>=0)
assert t.batch_for(10256,available=2*1024**3)==32
try:t.batch_for(10256,available=256*1024**2)
except MemoryError:pass
else:raise AssertionError('Resource guard did not reject insufficient memory')
print('ASKESIS MULTILAYER MATH AND ONNX SMOKE PASS')
