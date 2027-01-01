"""Validate rendered RGBA clips and publish Android assets."""
from PIL import Image, ImageDraw
import json
import sys
from pathlib import Path
root=Path('out')
clips=json.loads((root/'clips.json').read_text())
assets=root/'bisik'
assets.mkdir(exist_ok=True)
aliases=dict(Planning='Thinking',Browsing='Searching',Analyzing='Thinking',Creating='Writing',Rendering='Working',Executing='Working',Observing='Searching',Verifying='Reading',Downloading='Working',Uploading='Working',Reconnecting='Waiting',Coding='Working',Learning='Reading')
states={k:k for k in list(clips)[:18]}
states.update(aliases)
assert len(states)==31
(assets/'states.json').write_text(json.dumps(states,indent=2))
board=Image.new('RGB',(6*144,3*174),'#171717')
draw=ImageDraw.Draw(board)
for idx,(name,(a,b)) in enumerate(clips.items()):
    if '--ready' in sys.argv and not all((root/f'frames/{n:04}.png').exists() for n in range(a,b+1)):
        continue
    frames=[]
    for n in range(a,b+1):
        im=Image.open(root/f'frames/{n:04}.png').convert('RGBA')
        assert im.getchannel('A').getextrema()==(0,255)
        frames.append(im)
    if idx<18:
        x,y=idx%6*144,idx//6*174
        im=frames[len(frames)//2-3].resize((144,144),Image.Resampling.LANCZOS)
        board.paste(im,(x,y),im)
        draw.text((x+72,y+149),name,fill='white',anchor='mt')
    if name=='Working':
        continue
    path=assets/(name+'.webp')
    frames[0].save(path,save_all=True,append_images=frames[1:],duration=[31,31,31,32]*(len(frames)//4),loop=0 if name in ('Typing','Idle','Sleeping','Dreaming','Waiting','Listening','Speaking','Reading','Writing','Searching','Thinking','Translating') else 1,quality=88)
    with Image.open(path) as test:
        assert test.n_frames>1
        elapsed=0
        for f in range(test.n_frames):
            test.seek(f)
            test.load()
            elapsed+=test.info['duration']
        assert elapsed==len(frames)*31.25,(name,elapsed)
    print(name,path.stat().st_size)
board.save(root/'Poses.png')
