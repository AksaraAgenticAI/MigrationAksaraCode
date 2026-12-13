#!/usr/bin/env python3
"""Actual native E5 smoke, not import-only; no user data or network."""
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer
from askesis_embed import MODEL,TOKENIZER,MODEL_SHA,TOKENIZER_SHA,sha,pool
def main():
    if sha(MODEL)!=MODEL_SHA or sha(TOKENIZER)!=TOKENIZER_SHA: raise ValueError('E5 integrity mismatch')
    ort.disable_telemetry_events()
    opts=ort.SessionOptions(); opts.intra_op_num_threads=2; opts.inter_op_num_threads=1; opts.log_severity_level=3
    tok=Tokenizer.from_file(str(TOKENIZER)); tok.enable_truncation(max_length=256); tok.enable_padding()
    sess=ort.InferenceSession(str(MODEL),sess_options=opts,providers=['CPUExecutionProvider'])
    enc=tok.encode_batch(['query: Aku seorang penulis puisi','query: I use a mechanical keyboard'])
    feed={name:np.asarray([getattr(e,field) for e in enc],dtype=np.int64) for name,field in [('input_ids','ids'),('attention_mask','attention_mask'),('token_type_ids','type_ids')]}
    raw=sess.run(['last_hidden_state'],{i.name:feed[i.name] for i in sess.get_inputs()})[0]
    vectors=pool(raw,feed['attention_mask'])
    assert vectors.shape==(2,384) and np.isfinite(vectors).all()
    print('ASKESIS ENVIRONMENT VERIFIED: actual E5 CPU inference 2x384')
if __name__=='__main__': main()
