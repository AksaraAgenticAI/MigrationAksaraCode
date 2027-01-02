"""Check the drawn frames of bisik_rig.py and publish them as Android assets.

python tools/living/bisik_pack.py [folder]   folder: where out/ is, default here
Nothing is written to the app before every clip has passed. A clip that was not drawn again stays as it is in the app;
it must be there already and as long as the performance still is.
"""
from PIL import Image
import json
import sys
from multiprocessing import Pool
from pathlib import Path
root=Path(sys.argv[1] if len(sys.argv)>1 else '.')/'out'
assets=Path(__file__).resolve().parents[2]/'android-native/app/src/main/assets/bisik'
clips=json.loads((root/'clips.json').read_text())
LOOPS={'Typing'}|{name[:-2] for name in clips if name.endswith('In')}


def pack(item):
    name,count=item
    frames=[Image.open(root/f'frames/{name}/{n:04}.png').convert('RGBA') for n in range(count)]
    for n,im in enumerate(frames):
        alpha=im.getchannel('A')
        assert alpha.getextrema()==(0,255),(name,n)
        # Ears and paws stay in the picture; only a tool may come from below.
        for edge in ((0,0,1,256),(255,0,256,256),(0,0,256,1)):
            assert alpha.crop(edge).getextrema()[1]<48,(name,n,edge)
    path=root/(name+'.webp')
    frames[0].save(path,save_all=True,append_images=frames[1:],duration=[31,31,31,32]*(count//4)+[31]*(count%4),loop=0 if name in LOOPS else 1,quality=84,method=6)
    return path


if __name__=='__main__':
    drawn={name:count for name,count in clips.items() if (root/'frames'/name).is_dir()}
    for name in clips.keys()-drawn.keys():
        with Image.open(assets/(name+'.webp')) as kept: assert kept.n_frames==clips[name],(name,kept.n_frames,clips[name])
    with Pool(4) as pool: ready=pool.map(pack,drawn.items(),chunksize=1)
    for path in ready:
        (assets/path.name).write_bytes(path.read_bytes())
        print(path.name,path.stat().st_size)
    (assets/'clips.json').write_text(json.dumps(clips,indent=1)+'\n')
