"""Make the icon, splash and brand pictures from the same Bisik that moves in the app.

blender -b --python-exit-code 1 -P tools/living/bisik_rig.py -- --brand
python tools/living/bisik_brand.py [folder]   folder: where out/ is, default here
"""
from PIL import Image
from math import hypot
import sys
from pathlib import Path
still=Image.open(Path(sys.argv[1] if len(sys.argv)>1 else '.')/'out/brand.png').convert('RGBA')
res=Path(__file__).resolve().parents[2]/'android-native/app/src/main/res/drawable-nodpi'
W=still.width
# Nothing that can be seen is left out of the measure; the faintest edge of the fur is.
box=still.getchannel('A').point(lambda v:255 if v>=8 else 0).getbbox()


def placed(size,scale,x,y):
    """The whole still, [scale] of its size, with its point (x, y) in the middle of a square picture."""
    # Colour is carried by its own alpha while it is made smaller, or a dark edge would grow into the fur.
    step=1/scale; im=still.convert('RGBa').transform((size*2,size*2),Image.AFFINE,(step/2,0,x-step*size/2,0,step/2,y-step*size/2),Image.BICUBIC)
    return im.resize((size,size),Image.LANCZOS).convert('RGBA')


def silhouette(im):
    white=Image.new('RGBA',im.size,(255,255,255,0)); white.putalpha(im.getchannel('A')); return white


# Full mark: 480 of 512, as high as before.
mark=placed(512,480/max(box[2]-box[0],box[3]-box[1]),(box[0]+box[2])/2,(box[1]+box[3])/2)
mark.save(res/'bisik_brand.webp',lossless=True,method=6); silhouette(mark).save(res/'bisik_brand_monochrome.png',optimize=True)

# Android may cut an icon to the circle of 66 dp in its 108 dp: the smallest circle around him goes into it with a little air.
alpha=still.getchannel('A').load()
edge=[(x,y) for y in range(W) for xs in [[x for x in range(box[0],box[2]) if alpha[x,y]>=8]] if xs for x in (xs[0],xs[-1]+1)]
cx,cy=(box[0]+box[2])/2,(box[1]+box[3])/2; far=.5
for _ in range(4000):
    px,py=max(edge,key=lambda p:hypot(p[0]-cx,p[1]-cy)); cx+=(px-cx)*far; cy+=(py-cy)*far; far*=.995
r=max(hypot(x-cx,y-cy) for x,y in edge); scale=194/r
icon=placed(648,scale,cx,cy)
icon.save(res/'bisik_launcher_foreground.webp',lossless=True,method=6); silhouette(icon).save(res/'bisik_launcher_monochrome.png',optimize=True)
a=icon.getchannel('A').load(); reach=max(hypot(x+.5-324,y+.5-324) for y in range(648) for x in range(648) if a[x,y]>=8)
assert reach<=198,reach
# LaunchWelcome draws the icon 288 dp wide and the moving clip over it: one picture at one place.
k=288/648*scale; print('reach %.2f dp of 33'%(reach/6),'| LaunchWelcome CLIP_DP=%.1ff CLIP_X_DP=%.1ff CLIP_Y_DP=%.1ff'%(W*k,(W/2-cx)*k,(W/2-cy)*k))
