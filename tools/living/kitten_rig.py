"""Blender 4.3. Run from repo root with blender -b -t 4 -P tools/living/kitten_rig.py
Append -- preview to render a six-second skeleton study in /tmp/kitten-frames.
Only the lossless response atlas is packaged. All coordinates are original artwork pixels.
"""
import bpy
import math
import numpy as np
from pathlib import Path
import subprocess
import sys

res = Path.cwd() / 'android-native/app/src/main/res/drawable-nodpi'
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
faces = [(898,373,-.4873),(901,766,-.4891),(862,1172,-.6294),(885,1658,-.5739),(875,2166,-.7587)]
tips = [(685,303,945,153),(680,688,965,518),(643,1130,893,970),(661,1598,906,1408),(659,2144,864,1944)]
names = ('Ginger','Tuxedo','Cream','Smoke','Tabby')
def smooth(x):
    x = np.clip(x,0,1)
    return x*x*(3-2*x)

# A relief grid at the resolution of the source depth. Use the original WebP as an emission texture.
depth = np.frombuffer(subprocess.check_output(['convert',str(res/'live_kittens_depth.webp'),'-depth','8','gray:-']),np.uint8).reshape(593,266)
rows, cols = 593,266
Y,X = np.mgrid[0:rows,0:cols]*4+2
skull = np.zeros_like(X,dtype=float)
layers = []
for (x,y,tilt),(lx,ly,rx,ry) in zip(faces,tips):
    c,s = math.cos(tilt),math.sin(tilt)
    u,v = c*(X-x)+s*(Y-y), -s*(X-x)+c*(Y-y)
    radius = np.hypot(u,v*1.09)
    mask = smooth((315-radius)/165)
    left,right = [np.exp(-((X-i)**2+(Y-j)**2)/7100) for i,j in [(lx,ly),(rx,ry)]]
    pad = np.exp(-((np.abs(u)-32)**2/1750+(v-54)**2/990))
    jaw = np.exp(-(u*u/4000+(v-88)**2/1300))
    chest = np.exp(-((u+14)**2/15300+(v-174)**2/9300))
    skull = np.maximum(skull, 114*smooth((265-radius)/225)+28*pad+27*np.exp(-((u/32)**2+((v-30)/34)**2)))
    layers.append([mask,left,right,pad,jaw,chest])
Z = skull + (depth.astype(float)/255)*24
mesh = bpy.data.meshes.new('Depth relief')
quads = [(i,i+cols,i+cols+1,i+1) for i in range(cols*(rows-1)) if (i+1)%cols]
mesh.from_pydata(np.stack((X,-Y,Z),-1).reshape(-1,3).tolist(),[],quads)
mesh.update()
obj = bpy.data.objects.new('Five kittens',mesh)
scene.collection.objects.link(obj)
uv = mesh.uv_layers.new()
indices = np.empty(len(mesh.loops),dtype=np.int32)
mesh.loops.foreach_get('vertex_index',indices)
uv.data.foreach_set('uv',np.stack((X/1064,1-Y/2370),-1).reshape(-1,2)[indices].astype('f').ravel())
arm = bpy.data.armatures.new('Kitten anatomy')
rig = bpy.data.objects.new('Kitten anatomy',arm)
scene.collection.objects.link(rig)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode='EDIT')
def bone(name,x,y,parent=None):
    b = arm.edit_bones.new(name)
    b.head = (x,-y,0)
    b.tail = (x,40-y,0)
    b.parent = parent
    return b

anchor = bone('Wall',0,0)
for i,(x,y,angle) in enumerate(faces):
    prefix = names[i]+'.'
    head = bone(prefix+'Head',x,y,anchor)
    for j,side in enumerate(['L','R']):
        tx,ty = tips[i][2*j:2*j+2]
        bone(prefix+side,tx*.58+x*.42,ty*.58+y*.42,head)
    bone(prefix+'Pads',x,y+44,head)
    bone(prefix+'Jaw',x,y+76,head)
    bone(prefix+'Chest',x+60,y+184,anchor)
bpy.ops.object.mode_set(mode='OBJECT')
# Partition the overlap between adjacent heads and pin the wall and right edge.
weights = {}
for name,(m,l,r,p,j,h) in zip(names,layers):
    weights[name+'.Head'] = m*np.maximum(0,1-l-r-.62*p-.6*j-.25*h)
    for part,w in zip(('L','R','Pads','Jaw','Chest'),(l,r,.62*p,.6*j,.70*h)):
        weights[name+'.'+part] = w
amount = sum(weights.values())
free = smooth((X-504)/102)*smooth((1064-X)/50)
for key in weights:
    weights[key] *= free / np.maximum(1,amount)
weights['Wall'] = 1-sum(weights.values())
for key,a in weights.items():
    group = obj.vertex_groups.new(name=key)
    quant = np.rint(a.ravel()*255).astype(np.int32)
    for v in np.unique(quant):
        if v>0:
            group.add(np.flatnonzero(quant==v).tolist(),float(v)/255,'REPLACE')
mod = obj.modifiers.new('Skin','ARMATURE')
mod.object = rig
bones = rig.pose.bones
for b in bones:
    b.rotation_mode = 'XYZ'

def evaluated():
    bpy.context.view_layer.update()
    data = obj.evaluated_get(bpy.context.evaluated_depsgraph_get()).data
    coords = np.empty(X.size*3,dtype='f')
    data.vertices.foreach_get('co', coords)
    return coords.reshape(rows,cols,3)[:,:,0].copy()

# Measure actual skin displacement per head. Symmetric poses cancel foreshortening.
# RGB = yaw lever for head, ear root influence, whisker pad influence.
atlas = np.zeros((5,200,148,3),dtype='f')
for k,(name,(_,cy,_)) in enumerate(zip(names,faces)):
    head = bones[name+'.Head']
    head.rotation_euler.y = .18
    pos = evaluated()
    head.rotation_euler.y = -.18
    lever = (pos-evaluated())/(2*math.sin(.18))
    head.rotation_euler.y = 0
    source = np.stack((lever/180,weights[name+'.L']+weights[name+'.R'],weights[name+'.Pads']),-1)
    start = cy//4-100
    lo,hi = max(start,0),min(start+200,rows)
    atlas[k,lo-start:hi-start] = source[lo:hi,118:266]
assert all(.45 < a[:,:,0].max() < 1 for a in atlas)
subprocess.run(['convert','-size','148x1000','-depth','8','rgb:-','-define','webp:lossless=true',
                str(res/'live_kittens_rig.webp')],input=np.clip(np.rint(atlas*255),0,255).astype('uint8').tobytes(),check=True)
print('BAKED',len(bones),'bones',len(mesh.vertices),'vertices',atlas.max(axis=(1,2)))
if 'preview' in sys.argv:
    mat = bpy.data.materials.new('Original coat')
    mat.use_nodes = True
    nodes = mat.node_tree.nodes
    tex = nodes.new('ShaderNodeTexImage')
    tex.image = bpy.data.images.load(str(res/'a_parliament_of_kittens.webp'))
    emission = nodes.new('ShaderNodeEmission')
    # eye texture inputs
    # Closed-eye art is a 5-tile strip. Feather it only over the original eyelids for the proof render.
    strip = bpy.data.images.load(str(res/'live_kittens_asleep.webp'))
    original = tex.outputs[0]
    uvnode = nodes.new('ShaderNodeTexCoord').outputs['UV']
    link = mat.node_tree.links.new
    def vector(socket,op,value):
        node = nodes.new('ShaderNodeVectorMath')
        node.operation = op
        link(socket,node.inputs[0])
        node.inputs[1].default_value = value
        return node.outputs[0]
    for i,(left,top) in enumerate([(746,191),(749,584),(712,989),(735,1475),(727,1984)]):
        coord = vector(vector(uvnode,'MULTIPLY',(1064/1600,2370/320,0)),'ADD',((320*i-left)/1600,1+(top-2370)/320,0))
        shut = nodes.new('ShaderNodeTexImage')
        shut.image = strip
        link(coord,shut.inputs[0])
        local = vector(vector(coord,'SUBTRACT',((i+.5)/5,.5,0)),'MULTIPLY',(10,2,0))
        length = nodes.new('ShaderNodeVectorMath')
        length.operation = 'LENGTH'
        link(local,length.inputs[0])
        rim = nodes.new('ShaderNodeMapRange')
        link(length.outputs['Value'],rim.inputs[0])
        rim.inputs[1].default_value = .66
        rim.inputs[2].default_value = .97
        rim.inputs[3].default_value = 1
        rim.inputs[4].default_value = 0
        factor = nodes.new('ShaderNodeMath')
        factor.operation = 'MULTIPLY'
        link(rim.outputs[0],factor.inputs[0])
        start = [20,87,49,110,66][i]
        for offset,value in [(-16,0),(0,0),(5,1),(8 if i!=2 else 42,1),(19 if i!=2 else 64,0)]:
            factor.inputs[1].default_value = value
            factor.inputs[1].keyframe_insert('default_value',frame=start+offset)
        mix = nodes.new('ShaderNodeMixRGB')
        link(factor.outputs[0],mix.inputs[0])
        link(original,mix.inputs[1])
        link(shut.outputs[0],mix.inputs[2])
        original = mix.outputs[0]
    link(original,emission.inputs[0])
    mat.node_tree.links.new(emission.outputs[0],nodes['Material Output'].inputs['Surface'])
    mesh.materials.append(mat)
    bpy.ops.object.camera_add(location=(532,-1185,2000))
    cam = bpy.context.object
    scene.camera = cam
    cam.data.type = 'ORTHO'
    cam.data.ortho_scale = 2362
    cam.data.clip_end = 4000
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = 1
    scene.cycles.use_denoising = False
    scene.cycles.max_bounces = 0
    scene.view_settings.view_transform = 'Standard'
    scene.render.resolution_x,scene.render.resolution_y = 480,1068
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = False
    scene.render.use_persistent_data = True
    scene.frame_start,scene.frame_end,scene.render.fps = 1,144,24
    scene.render.filepath = '/tmp/kitten-frames/'
    for frame in range(1,145):
        t = (frame-1)/24
        for i,name in enumerate(names):
            p = name+'.'
            catch = math.exp(-((t-1.35-i*.31)/.64)**2)
            rest = math.exp(-((t-4.4+i*.18)/.8)**2)
            head = bones[p+'Head']
            head.rotation_euler = (.06*rest-.052*catch,-.165*catch+.051*rest,.057*catch-.032*rest)
            head.keyframe_insert('rotation_euler',frame=frame)
            for side,sign in [('L',1),('R',-1)]:
                ear = bones[p+side]
                f = t-.7-i*.78-.15*sign
                ear.rotation_euler.z = sign*(.20*math.exp(-(f/.109)**2)-.05*math.exp(-((f-.15)/.12)**2))
                ear.keyframe_insert('rotation_euler',frame=frame)
            for part,dy in [('Chest',5*math.sin(t*2+i)),('Jaw',-2*catch),('Pads',2*rest)]:
                b = bones[p+part]
                b.location.y = dy
                b.keyframe_insert('location',frame=frame)
    bpy.ops.render.render(animation=True)
