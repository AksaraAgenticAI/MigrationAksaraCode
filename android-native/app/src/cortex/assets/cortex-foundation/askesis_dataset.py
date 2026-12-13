import json, random
from pathlib import Path
from collections import Counter

rng = random.Random(20261213)
domains = [
    ('nama projek', 'project name', 'Embun|Kaca|Senja|Lentera|Orbit|Cedar|Teratai|Damar|Bayu|Rimba|Nila|Awan'),
    ('editor kod', 'code editor', 'Vim|Helix|Zed|Emacs|Neovim|Kate|Geany|Nano|VS Code|Sublime Text|Micro|Lapce'),
    ('warna kegemaran', 'favourite colour', 'biru|merah|hijau|ungu|hitam|putih|cyan|navy|teal|olive|maroon|indigo'),
    ('bahasa pengaturcaraan pilihan', 'preferred programming language', 'Python|Kotlin|Rust|Go|Swift|Java|C++|Ruby|Lua|TypeScript|Dart|Zig'),
    ('alat muzik kegemaran', 'favourite instrument', 'piano|gitar|violin|cello|ukulele|flute|saxophone|drum|harp|bass|tabla|organ'),
    ('genre buku pilihan', 'preferred book genre', 'sejarah|fantasi|misteri|biografi|sains fiksyen|puisi|thriller|romance|horror|memoir|satire|adventure'),
    ('aplikasi nota pilihan', 'preferred notes app', 'Obsidian|Joplin|Notion|Logseq|Keep|OneNote|Standard Notes|Simplenote|Notesnook|Tana|Evernote|UpNote'),
    ('minuman kegemaran', 'favourite drink', 'kopi|teh|matcha|cocoa|jus oren|susu|latte|espresso|oolong|air kelapa|chamomile|mocha'),
    ('sistem operasi pilihan', 'preferred operating system', 'Ubuntu|Debian|Fedora|Arch|Mint|Windows|macOS|FreeBSD|NixOS|Gentoo|openSUSE|Alpine'),
    ('aktiviti kegemaran', 'favourite activity', 'membaca|menulis|melukis|berenang|berkebun|memasak|hiking|cycling|photography|chess|origami|camping'),
]
# Each paired pattern shares a topic and value but changes intent.
patterns = {
    'ms': [
        ('{m} aku {v}', 'apa {m} aku'),
        ('{m} saya ialah {v}', 'adakah {m} saya {v}'),
        ('kalau nak tahu, {m} aku {v}', 'kalau {m} aku {v}, macam mana'),
        ('sebenarnya {m} aku {v}', 'mungkin {m} aku {v} nanti'),
        ('{m} aku memang {v}', 'kawan aku kata {m} dia {v}'),
        ('{m} saya adalah {v}', 'contoh: {m} saya adalah {v}'),
        ('untuk makluman, {m} aku {v}', 'boleh teka {m} aku {v} atau yang lain'),
        ('aku sahkan {m} aku {v}', 'tolong buat ayat {m} aku {v}'),
    ],
    'en': [
        ('my {e} is {v}', 'is my {e} {v}'),
        ('actually my {e} is {v}', 'maybe my {e} will be {v}'),
        ('for context my {e} is {v}', 'suppose my {e} is {v}'),
        ('my {e}: {v}', 'example: my {e}: {v}'),
        ('to clarify my {e} is {v}', 'my friend says their {e} is {v}'),
        ('I can confirm my {e} is {v}', 'can you confirm whether my {e} is {v}'),
        ('just so you know my {e} is {v}', 'write a sentence saying my {e} is {v}'),
        ('as a fact my {e} is {v}', 'pretend my {e} is {v}'),
    ],
    'mixed': [
        ('{e} aku {v}', '{e} aku {v} ke'),
        ('my {m} ialah {v}', 'maybe my {m} {v}'),
        ('actually {e} aku {v}', 'kalau {e} aku {v} what do you think'),
        ('{m} aku memang {v}', 'my friend punya {m} {v}'),
        ('just FYI {m} aku {v}', 'contoh ayat: my {m} is {v}'),
        ('aku confirm {e} aku {v}', 'can you guess {e} aku {v} atau lain'),
        ('my {m}: {v}', 'pretend my {m}: {v}'),
        ('untuk context {e} aku {v}', 'tolong tulis my {e} is {v}'),
    ],
}
prefixes = {
    'ms': ['', 'btw, ', 'hmm, ', 'ok, ', 'satu lagi, '],
    'en': ['', 'hey, ', 'also, ', 'okay, ', 'by the way, '],
    'mixed': ['', 'btw, ', 'ok, ', 'hmm, ', 'one more thing, '],
}
counts = {'ms':400, 'en':300, 'mixed':300}
rows, seen = [], set()
for d, (m,e,values) in enumerate(domains):
    for lang, n in counts.items():
        pool=[]
        for v in values.split('|'):
            for k,(pos,neg) in enumerate(patterns[lang]):
                for p in prefixes[lang]:
                    a=p+pos.format(m=m,e=e,v=v)
                    b=p+neg.format(m=m,e=e,v=v)
                    if a.casefold() not in seen and b.casefold() not in seen and a.casefold()!=b.casefold():
                        seen.update((a.casefold(), b.casefold()))
                        pool.append((a,b,k,v))
        assert len(pool)>=n, (d,lang,len(pool),n)
        for a,b,k,v in rng.sample(pool,n):
            for text,label in [(a,1),(b,0)]:
                rows.append({'text':text,'label':label,'language':lang,'domain':d,'family':f'{lang}-{k}'})
rng.shuffle(rows)
assert len(rows)==20000
assert len({r['text'].casefold() for r in rows})==20000
assert Counter(r['label'] for r in rows)=={0:10000,1:10000}
Path('datasets').mkdir(exist_ok=True)
with open('datasets/train_20k.jsonl','w',encoding='utf-8') as f:
    for r in rows:
        f.write(json.dumps(r,ensure_ascii=False)+'\n')
print('Samples:',len(rows))
print('Labels:',dict(Counter(r['label'] for r in rows)))
print('Languages:',dict(Counter(r['language'] for r in rows)))
print('ASKESIS DATASET PASS')
