"""Put the moments of Bisik on the web of Graph into one picture.

blender -b --python-exit-code 1 -P tools/living/bisik_rig.py -- --web
python tools/living/bisik_web.py [folder]   folder: where out/ is, default here
"""
from PIL import Image
import sys
from pathlib import Path
CELL,ROW=224,5
frames=[Image.open(p).convert('RGBA') for p in sorted((Path(sys.argv[1] if len(sys.argv)>1 else '.')/'out/web').glob('*.png'))]
assert len(frames)==20,len(frames)
sheet=Image.new('RGBA',(CELL*ROW,CELL*(len(frames)//ROW)))
for n,im in enumerate(frames):
    w,h=im.size; alpha=im.getchannel('A')
    for edge in ((0,0,1,h),(w-1,0,w,h),(0,0,w,1),(0,h-1,w,h)): assert alpha.crop(edge).getextrema()[1]<48,(n,edge)
    # Colour is carried by its own alpha while it is made smaller, or a dark edge would grow into the fur.
    sheet.paste(im.convert('RGBa').resize((CELL,CELL),Image.LANCZOS).convert('RGBA'),(n%ROW*CELL,n//ROW*CELL))
sheet.save(Path(__file__).resolve().parents[2]/'android-native/app/src/main/res/drawable-nodpi/bisik_web.webp',quality=90,method=6)
