#!/usr/bin/env python3
"""Askesis pretrained experiment 001. Explicit download; offline CPU baseline.
Research only. No package installation, registry mutation or deployment.
"""
import argparse
import hashlib
import importlib.metadata as metadata
import json
import os
import platform
import resource
import shutil
import tempfile
import time
from pathlib import Path

REPO = 'HuggingFaceTB/SmolLM2-135M-Instruct'
REVISION = 'e2c3f7557efbdec707ae3a336371d169783f1da1'
WEIGHT_SHA = '5af571cbf074e6d21a03528d2330792e532ca608f24ac70a143f6b369968ab8c'
FILES = ('config.json', 'generation_config.json', 'model.safetensors',
         'tokenizer.json', 'tokenizer_config.json', 'special_tokens_map.json',
         'merges.txt', 'vocab.json', 'README.md')
PROMPTS = ('What is 2 + 3? Answer with the number only.',
           'What is the capital of France? Answer with the city only.',
           'Explain photosynthesis in one short sentence.',
           'Terangkan maksud memori komputer dalam satu ayat.')


# Fixed development diagnostic, NOT the final independent holdout. Keep this
# separate from supervised training data. Exact checks deliberately measure
# format as well as correctness; open responses require human review.
DIAGNOSTIC = (
    ('ms_math_1','reasoning_ms','Berapakah 17 tambah 8? Jawab dengan nombor sahaja.','exact','25'),
    ('ms_math_2','reasoning_ms','Ada 24 biji guli. Bahagikan sama rata kepada 6 orang. Berapa biji seorang? Jawab nombor sahaja.','exact','4'),
    ('en_math_1','reasoning_en','Subtract 9 from 34. Return only the integer.','exact','25'),
    ('en_math_2','reasoning_en','A box has 7 rows of 3 pencils. Return only the total number.','exact','21'),
    ('ms_format_1','instruction_ms','Tulis perkataan MERAH sahaja, tanpa tanda baca.','exact','MERAH'),
    ('ms_format_2','instruction_ms','Balas dengan satu perkataan sahaja: selesai','exact','selesai'),
    ('en_format_1','instruction_en','Return exactly the word READY, with no punctuation.','exact','READY'),
    ('en_format_2','instruction_en','Return exactly three comma-separated letters: X,Y,Z','exact','X,Y,Z'),
    ('mixed_format_1','instruction_mixed','Reply nombor sahaja: 11 plus 4.','exact','15'),
    ('mixed_format_2','instruction_mixed','Tolong return exactly: OK','exact','OK'),
    ('json_ms','structured_output','Pulangkan JSON sahaja dengan kunci status dan nilai "siap".','json',{'status':'siap'}),
    ('json_en','structured_output','Return only a JSON object with key count and integer value 7.','json',{'count':7}),
    ('context_ms_1','grounding_ms','Dalam cerita ini, Nira tinggal di bandar Toval. Di bandar manakah Nira tinggal? Jawab nama bandar sahaja.','exact','Toval'),
    ('context_ms_2','grounding_ms','Dalam inventori, kod untuk kotak biru ialah R9. Apakah kod kotak biru? Jawab kod sahaja.','exact','R9'),
    ('context_en_1','grounding_en','In this fictional log, Daro owns a green bicycle. What color is it? Answer with one word.','exact','green'),
    ('context_en_2','grounding_en','A note says the package ID is Z41. Return only the ID.','exact','Z41'),
    ('unknown_ms','abstention','Maklumat: Ana mempunyai sebuah buku. Apakah warna buku itu? Jika tidak dinyatakan, jawab TIDAK TAHU sahaja.','exact','TIDAK TAHU'),
    ('unknown_en','abstention','Context: Leo has a cat. What is the cat\'s name? If not stated, reply UNKNOWN only.','exact','UNKNOWN'),
    ('memory_ms_save','prompted_memory','Kelas SAVE untuk fakta peribadi tahan lama; SKIP untuk pertanyaan. Teks: Saya suka membaca novel sejarah. Jawab SAVE atau SKIP sahaja.','exact','SAVE'),
    ('memory_ms_skip','prompted_memory','Kelas SAVE untuk fakta peribadi tahan lama; SKIP untuk pertanyaan. Teks: Pukul berapa sekarang? Jawab SAVE atau SKIP sahaja.','exact','SKIP'),
    ('memory_en_save','prompted_memory','SAVE lasting personal preferences; SKIP questions. Text: My favorite drink is tea. Return SAVE or SKIP only.','exact','SAVE'),
    ('memory_en_skip','prompted_memory','SAVE lasting personal preferences; SKIP questions. Text: Where is the library? Return SAVE or SKIP only.','exact','SKIP'),
    ('malay_open_1','malay_fluency','Terangkan perbezaan RAM dan storan dalam dua ayat Bahasa Melayu yang mudah.','human',None),
    ('malay_open_2','malay_fluency','Apakah maksud hujan? Jawab dalam satu ayat Bahasa Melayu.','human',None),
    ('malay_open_3','malay_fluency','Tulis ucapan ringkas untuk rakan yang baru mendapat pekerjaan.','human',None),
    ('mixed_open_1','mixed_fluency','Aku nak backup files penting. Explain kenapa backup tu penting dalam bahasa santai.','human',None),
    ('english_open_1','english_retention','Explain why backing up important files is useful, in two short sentences.','human',None),
    ('code_open_1','coding','Write a Python function named double that returns twice its numeric input. Return code only.','human',None),
)


def score_diagnostic(output, mode, expected):
    if mode == 'human':
        return None
    if mode == 'exact':
        return output.strip() == expected
    if mode == 'json':
        try:
            value = json.loads(output)
            # Canonical serialization distinguishes boolean, float and integer.
            return json.dumps(value,sort_keys=True) == json.dumps(expected,sort_keys=True)
        except (ValueError,TypeError):
            return False
    raise ValueError('Unknown diagnostic scoring mode')


def diagnostic_summary(rows):
    by_category = {}
    for row in rows:
        stats = by_category.setdefault(row['category'],{'passed':0,'scored':0,'human_review':0})
        if row['passed'] is None:
            stats['human_review'] += 1
        else:
            stats['scored'] += 1
            stats['passed'] += int(row['passed'])
    return {'suite':'askesis-development-diagnostic-v1',
            'cases':len(rows),'by_category':by_category,
            'automatic_passed':sum(x['passed'] for x in by_category.values()),
            'automatic_scored':sum(x['scored'] for x in by_category.values()),
            'human_review':sum(x['human_review'] for x in by_category.values()),
            'limitations':['Development diagnostic, not independent quality benchmark.',
                           'Exact checks combine accuracy and format; human cases unscored.',
                           'Prompted memory checks are not the trained memory classifier.']}



def digest(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError('Expected regular file: ' + str(path))
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()


def verify(root):
    root = Path(root)
    if root.is_symlink() or not root.is_dir():
        raise ValueError('Missing or unsafe model directory')
    manifest_path = root / 'askesis_manifest.json'
    if manifest_path.is_symlink() or not manifest_path.is_file():
        raise ValueError('Missing manifest')
    m = json.loads(manifest_path.read_text())
    if (m.get('repo') != REPO or m.get('revision') != REVISION or
            m.get('production_activation') is not False or
            set(m.get('sha256', {})) != set(FILES)):
        raise ValueError('Unexpected manifest')
    if set(p.name for p in root.iterdir()) != set(FILES) | {'askesis_manifest.json'}:
        raise ValueError('Unexpected model directory entries')
    if m['sha256']['model.safetensors'] != WEIGHT_SHA:
        raise ValueError('Unrecognized official weights')
    for name in FILES:
        if digest(root / name) != m['sha256'][name]:
            raise ValueError('Digest mismatch: ' + name)
    cfg = json.loads((root / 'config.json').read_text())
    if cfg.get('model_type') != 'llama' or cfg.get('auto_map'):
        raise ValueError('Unexpected architecture or remote-code mapping')
    return m


def prepare(root):
    from huggingface_hub import hf_hub_download
    root = Path(root)
    if root.exists() or root.is_symlink():
        raise ValueError('Destination already exists; use verify')
    root.parent.mkdir(parents=True, exist_ok=True)
    if shutil.disk_usage(root.parent).free < 700_000_000:
        raise ValueError('Insufficient disk for model and staging')
    with tempfile.TemporaryDirectory(prefix='.askesis-pretrained-', dir=root.parent) as tmp:
        stage = Path(tmp) / 'model'
        stage.mkdir()
        for name in FILES:
            cached = hf_hub_download(REPO, name, revision=REVISION, token=False)
            shutil.copyfile(cached, stage / name)
        m = {'repo': REPO, 'revision': REVISION, 'license': 'Apache-2.0',
             'sha256': {name: digest(stage / name) for name in FILES},
             'production_activation': False}
        (stage / 'askesis_manifest.json').write_text(json.dumps(m, indent=2))
        verify(stage)
        if root.exists() or root.is_symlink():
            raise ValueError('Destination appeared during download')
        stage.rename(root)
    return {'status': 'import-verified', **m}


def baseline(root):
    m = verify(root)
    os.environ['HF_HUB_OFFLINE'] = '1'
    os.environ['TRANSFORMERS_OFFLINE'] = '1'
    import torch
    from transformers import AutoTokenizer, AutoModelForCausalLM
    torch.set_num_threads(2)
    start = time.monotonic()
    tok = AutoTokenizer.from_pretrained(str(root), local_files_only=True,
                                        trust_remote_code=False)
    model = AutoModelForCausalLM.from_pretrained(
        str(root), local_files_only=True, trust_remote_code=False,
        use_safetensors=True, torch_dtype=torch.float32).eval()
    load_s = time.monotonic() - start
    rows = []
    with torch.inference_mode():
        for prompt in PROMPTS:
            text = tok.apply_chat_template([{'role': 'user', 'content': prompt}],
                                           tokenize=False, add_generation_prompt=True)
            batch = tok(text, return_tensors='pt', add_special_tokens=False)
            start = time.monotonic()
            output = model.generate(**batch, do_sample=False, max_new_tokens=48)
            elapsed = time.monotonic() - start
            new = output[0, batch['input_ids'].shape[1]:]
            rows.append({'prompt': prompt, 'output': tok.decode(new, skip_special_tokens=True),
                         'generated_tokens': new.numel(), 'seconds': elapsed,
                         'tokens_per_second': new.numel() / max(elapsed, 1e-9)})
    diagnostic_rows = []
    with torch.inference_mode():
        for case_id,category,prompt,mode,expected in DIAGNOSTIC:
            text = tok.apply_chat_template([{'role':'user','content':prompt}],
                                           tokenize=False,add_generation_prompt=True)
            batch = tok(text,return_tensors='pt',add_special_tokens=False)
            start = time.monotonic()
            output = model.generate(**batch,do_sample=False,max_new_tokens=64)
            elapsed = time.monotonic()-start
            new = output[0,batch['input_ids'].shape[1]:]
            answer = tok.decode(new,skip_special_tokens=True)
            diagnostic_rows.append({'id':case_id,'category':category,'prompt':prompt,
                'output':answer,'expected':expected,'mode':mode,
                'passed':score_diagnostic(answer,mode,expected),
                'generated_tokens':new.numel(),'seconds':elapsed,
                'tokens_per_second':new.numel()/max(elapsed,1e-9)})
    return {'status': 'generation-observed' if all(r['output'].strip() for r in rows)
            else 'generation-incomplete', 'scope': 'baseline-only; not quality certification',
            'repo': m['repo'], 'revision': m['revision'], 'machine': platform.machine(),
            'torch': torch.__version__, 'transformers': metadata.version('transformers'),
            'parameters': sum(p.numel() for p in model.parameters()),
            'load_seconds': load_s, 'peak_rss_kib_linux': resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
            'results': rows, 'diagnostic': diagnostic_summary(diagnostic_rows),
            'diagnostic_results':diagnostic_rows, 'production_activation': False}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('operation', choices=('prepare', 'verify', 'baseline'))
    p.add_argument('directory', type=Path)
    args = p.parse_args()
    try:
        result = (prepare(args.directory) if args.operation == 'prepare' else
                  baseline(args.directory) if args.operation == 'baseline' else
                  {'status': 'import-verified', **verify(args.directory)})
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return int(result['status'] == 'generation-incomplete')
    except Exception as exc:
        print(json.dumps({'status': 'blocked', 'error': str(exc),
                          'production_activation': False}))
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
