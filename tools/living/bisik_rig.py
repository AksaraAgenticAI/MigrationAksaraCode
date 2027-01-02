"""Bisik Anima: owner-approved rig ac47e17. Blender 4, Z up. The sculpt is his; bisik_acts.py says what he does.

blender -b --python-exit-code 1 -P tools/living/bisik_rig.py -- [clip ...]   frames go to out/frames/<clip>/
Without names every clip is drawn; --check only tries all poses; --step N draws every Nth frame and --draft draws it roughly.
--brand draws only the still for bisik_brand.py.
"""
import bpy as b
from math import radians as rad, sin, cos, pi
from mathutils import Vector
from pathlib import Path

out = Path.cwd() / 'out'
out.mkdir(exist_ok=True)
b.ops.wm.read_factory_settings(use_empty=True)
s = b.context.scene
s.render.engine = 'CYCLES'
# Ubuntu Blender ships without OpenImageDenoiser. Sample directly on CPU.
s.cycles.samples = 24
s.cycles.use_denoising = False
s.render.resolution_x = s.render.resolution_y = 256
s.render.resolution_percentage = 100
s.render.fps = 32
s.render.film_transparent = True
s.render.image_settings.color_mode = 'RGBA'
s.world = b.data.worlds.new('Fill')
s.world.color = (.45,.45,.45)
b.ops.object.armature_add(enter_editmode=True)
rig = b.context.object
rig.name = 'Bisik'
bones = rig.data.edit_bones
bones.remove(bones[0])
def joint(name, p, parent=None):
    j = bones.new(name)
    j.head = p
    j.tail = Vector(p) + Vector((0,.2,0))
    if parent:
        j.parent = bones[parent]
joint('root',(0,0,0))
joint('body',(0,0,.28),'root')
joint('head',(0,0,1.02),'body')
joint('tail',(-.28,.2,.35),'root')
from math import pi, sin
for n in range(1,6):
    t=n/6
    joint('brush'+str(n),(-.25-1.165*t+.085*sin(2*pi*t),.24-.27*t,.29-.26*sin(pi*t)+.95*t),'tail' if n==1 else 'brush'+str(n-1))
for i in (-1,1): joint(f'foot{i}',(.535*i,-.36,.229),'root')
joint('tool',(0,0,0),'root')
joint('desk',(0,-.77,.092),'root')
joint('lid',(0,-1.13,.15),'desk')
for i in (-1,1):
    joint(f'ear{i}',(.52*i,0,1.97),'head')
    # Rest silhouette stays identical; the extra controls deform the same sculpt.
    center = Vector((-.78,0,2.32) if i < 0 else (.86,-.24,1.85))
    angle = rad(-26 if i < 0 else -33)
    axis = Vector((sin(angle),0,cos(angle))) * (1 if i < 0 else -1)
    length = .68 if i < 0 else .59
    joint(f'earMid{i}',center,f'ear{i}')
    joint(f'earTip{i}',center+axis*length*.55,f'earMid{i}')
    joint(f'arm{i}',(.37*i,-.19,.81),'body')
    joint(f'wrist{i}',(.43*i,-.46,.41),f'arm{i}')
    for parent,x,y,z,r in [(f'wrist{i}',.43*i,-.46,.41,.167),(f'foot{i}',.535*i,-.36,.229,.226)]:
        for digit in (-1,0,1):
            joint(f'{parent}_toe{digit}',(x+digit*.52*r,y-.36*r,z+.2*r),parent)
    joint(f'reach{i}',(.37*i,-.19,.81),'body')
    bones[f'reach{i}'].tail = (.43*i,-.46,.41)
b.ops.object.mode_set(mode='OBJECT')
for i in (-1,1):
    reach = rig.pose.bones[f'reach{i}']
    stretch = reach.constraints.new('STRETCH_TO')
    stretch.target = rig
    stretch.subtarget = f'wrist{i}'
    stretch.rest_length = reach.bone.length
    stretch.volume = 'NO_VOLUME'
rig.show_in_front = True
orange,cream,pink,dark,metal = (1,.45,.14),(1,.84,.6),(1,.33,.27),(.04,.016,.012),(.13,.16,.2)
def mesh(name, bone, p, size, color, tilt=0, box=False):
    if box:
        b.ops.mesh.primitive_cube_add(location=p)
    else:
        b.ops.mesh.primitive_uv_sphere_add(location=p)
    ob = b.context.object
    ob.name = name
    if name in ('Upright','Inner','Flop'):
        for v in ob.data.vertices:
            t = v.co.z * (-1 if name=='Flop' else 1)
            v.co.x *= 1-.32*t
            v.co.y *= 1-.24*t
    if name == 'Face':
        for v in ob.data.vertices:
            v.co.x *= 1-.14*v.co.z
    ob.scale = size
    ob.rotation_euler.y = rad(tilt)
    if box:
        b.ops.object.transform_apply(location=False,rotation=False,scale=True)
        bevel = ob.modifiers.new('Soft edges','BEVEL')
        bevel.width, bevel.segments = .024, 3
    else:
        b.ops.object.shade_smooth()
    m = b.data.materials.new(name)
    m.diffuse_color = (*color,1)
    m.use_nodes = True
    bsdf = m.node_tree.nodes.get("Principled BSDF")
    bsdf.inputs['Base Color'].default_value = (*color,1)
    if name in ('Eye','Nose'):
        bsdf.inputs['Roughness'].default_value = .19
    elif not box:
        bsdf.inputs['Roughness'].default_value = .78
        bsdf.inputs['Sheen Weight'].default_value = .32
        noise = m.node_tree.nodes.new('ShaderNodeTexNoise')
        noise.inputs['Scale'].default_value = 88
        bump = m.node_tree.nodes.new('ShaderNodeBump')
        bump.inputs['Strength'].default_value = .18
        bump.inputs['Distance'].default_value = .012
        m.node_tree.links.new(noise.outputs['Fac'],bump.inputs['Height'])
        m.node_tree.links.new(bump.outputs['Normal'],bsdf.inputs['Normal'])
    ob.data.materials.append(m)
    def skin_weights(target):
        if name not in ('Upright','Inner','Flop'):
            target.vertex_groups.new(name=bone).add(list(range(len(target.data.vertices))),1,'REPLACE')
            return
        side = 1 if name=='Flop' else -1
        base,mid,tip = [target.vertex_groups.new(name=n) for n in (bone,f'earMid{side}',f'earTip{side}')]
        for v in target.data.vertices:
            # Same weights on the coat and underlying surface; smooth across both hinges.
            z = v.co.z * (-1 if side > 0 else 1)
            def smooth(x):
                x = min(1,max(0,x))
                return x*x*(3-2*x)
            m = smooth((z+.4)/.8)
            t = smooth((z-.25)/.65)
            for g,w in ((base,1-m),(mid,m*(1-t)),(tip,m*t)):
                if w>0: g.add([v.index],w,'REPLACE')
    skin_weights(ob)
    ob.modifiers.new('Skin','ARMATURE').object = rig
    if name in ('Face','Upright','Flop','Brush','Tip','Torso'):
        # Tapered guard hairs sampled on the sculpt, with fixed seed across frames.
        import random
        rng = random.Random(name)
        surface = ob.data
        surface.update()
        verts, faces = [], []
        for poly in surface.polygons:
            if len(poly.vertices) != 4:
                continue
            a,c,d,e = [surface.vertices[k].co for k in poly.vertices]
            for _ in range(36 if name == 'Face' else 14):
                u,v = rng.random(), rng.random()
                pt = a.lerp(c,u).lerp(e.lerp(d,u),v)
                normal = pt.normalized()
                side = normal.orthogonal().normalized()*.006
                end = pt + normal*rng.uniform(.017,.049)
                end.z -= .018
                k = len(verts)
                verts.extend([pt-side,pt+side,end])
                faces.append((k,k+1,k+2))
        fur = b.data.meshes.new(name+' pile')
        fur.from_pydata(verts,[],faces)
        coat = b.data.objects.new(fur.name,fur)
        s.collection.objects.link(coat)
        coat.location,coat.scale,coat.rotation_euler = ob.location,ob.scale,ob.rotation_euler
        coat.visible_diffuse = False
        coat.visible_shadow = False
        fur.materials.append(m)
        skin_weights(coat)
        coat.modifiers.new('Follow skin','ARMATURE').object = rig
    return ob

mesh('Torso','body',(0,0,.65),(.52,.4,.63),orange)
mesh('Bib','body',(0,-.29,.65),(.34,.16,.43),cream)
# A continuous swept brush, with a broad middle and tapered cream flag.
def spine(t):
    return Vector((-.25-1.165*t+.085*sin(2*pi*t),.24-.27*t,.29-.26*sin(pi*t)+.95*t))
def brush():
    verts,faces,parts=[],[],[]
    for j in range(49):
        u=j/48
        axis=(spine(u+.001)-spine(u-.001)).normalized()
        across=axis.cross(Vector((0,1,0))).normalized()
        deep=across.cross(axis)
        radius=.009+.125*(1-u)**4+.32*sin(pi*u)**.78*(1-.42*u**4)
        for k in range(32):
            theta=k*pi/16
            point=spine(u)+radius*(cos(theta)*across+sin(theta)*deep)
            verts.append(point)
            if j:
                a=(j-1)*32+k
                c=(j-1)*32+(k+1)%32
                faces.append((a,a+32,c+32,c))
                parts.append(int(u>.69+.032*sin(5*theta)))
    data=b.data.meshes.new('Brush')
    data.from_pydata(verts,[],faces)
    ob=b.data.objects.new('Brush',data)
    s.collection.objects.link(ob)
    for label,col in [('Copper',orange),('Flag',cream)]:
        mat=b.data.materials['Torso'].copy()
        mat.name=label
        mat.node_tree.nodes.get('Principled BSDF').inputs['Base Color'].default_value=(*col,1)
        data.materials.append(mat)
    for poly,part in zip(data.polygons,parts):
        poly.material_index=part
        poly.use_smooth=True
    groups=[ob.vertex_groups.new(name='tail' if i==0 else 'brush'+str(i)) for i in range(6)]
    for v in data.vertices:
        q=min(5,v.index//32/8)
        lo=int(q)
        groups[lo].add([v.index],1-(q-lo),'REPLACE')
        if lo<5: groups[lo+1].add([v.index],q-lo,'REPLACE')
    ob.modifiers.new('Brush joints','ARMATURE').object=rig
brush()
def paw(i,foot):
    bone=f'foot{i}' if foot else f'wrist{i}'
    x,y,z=(i*.535,-.36,.229) if foot else (i*.43,-.46,.41)
    r=.226 if foot else .167
    mesh('Sole' if foot else 'Palm',bone,(x,y,z),(r,.94*r,1.04*r),cream)
    for d in (-1,0,1):
        h=.58-.14*abs(d)
        mesh('Toe',f'{bone}_toe{d}',(x+d*.52*r,y-.44*r,z+h*r),(.356*r,.52*r,.52*r),cream)
        mesh('Toe pad',f'{bone}_toe{d}',(x+d*.51*r,y-.934*r,z+h*r),(.172*r,.09*r,.184*r),(.78,.30,.22))
    mesh('Central pad',bone,(x,y-.91*r,z-.17*r),(.46*r,.103*r,.343*r),(.82,.35,.26))
mesh('Face','head',(0,0,1.58),(1.0,.687,.76),orange)
mesh('Muzzle','head',(0,-.59,1.43),(.49,.17,.215),cream)
nose = mesh('Nose','head',(0,-.762,1.534),(.081,.05,.049),dark)
for v in nose.data.vertices:
    v.co.x *= 1 + .40*v.co.z

# Pin the upper lip to the muzzle. Only the lower jaw opens.
from math import sqrt, sin, pi
def expression(name, color, tongue=False):
    ob = mesh(name,'head',(0,0,0),(1,1,1),color)
    sphere = [v.co.copy() for v in ob.data.vertices]
    def surface(pt, opened=0, frown=0, rounded=0, side=0):
        x,y,z = pt
        u = abs(x)
        # A frown turns the curve of the lip over; a round mouth draws the corners in.
        lip = 1.421 - .035*sin(pi*u) + .008*u + frown*(-.030 + .056*sin(pi*u) - .050*u)
        if tongue:
            xx = .061*x*(1-.3*rounded)
            zz = 1.386 + opened*(-.061 + .024*z)
        else:
            xx = .148*x*(1-.52*rounded)
            zz = lip + .016*z - opened*.139*max(0,1-2.4*x*x)*(1-z)/2 + rounded*(.012-.028*(1-z)/2*max(0,1-x*x))
            xx += .034*side; zz += .030*side*x
        depth = sqrt(max(0,1-(xx/.49)**2-((zz-1.43)/.215)**2))
        yy = -.59-.17*depth + .006*y
        yy += (.045-.073*opened) if tongue else -.013
        return xx,yy,zz
    for v,p in zip(ob.data.vertices,sphere):
        v.co = surface(p)
    ob.shape_key_add(name='Basis')
    for name_,shape in dict(open=dict(opened=1),frown=dict(frown=1),round=dict(rounded=1),side=dict(side=1)).items():
        key = ob.shape_key_add(name=name_)
        key.slider_min = -1
        for v,p in zip(key.data,sphere):
            v.co = surface(p,**shape)
        mouth_controls.append((name_,key))

mouth_controls, lights = [], []
expression('Smile',(.082,.015,.016))
expression('Tongue',(1,.19,.23),True)
eyes, cheeks = [], []
for i in (-1,1):
    x = i*.36
    eyes.append(mesh('Eye','head',(x,-.646,1.64),(.152,.086,.172),(.034,.011,.006)))
    shine = mesh('Catchlight','head',(x-.044,-.727,1.695),(.035,.014,.034),(1,1,1))
    lights.append(shine)
    cheeks.append(mesh('Cheek','head',(i*.55,-.566,1.43),(.125,.04,.055),pink))
    paw(i,True)
    link = rig.data.bones[f'reach{i}']
    sleeve = mesh('Sleeve',link.name,link.center_local if hasattr(link,'center_local') else (link.head_local+link.tail_local)/2,
                  (.158,link.length*.63,.155),orange)
    sleeve.rotation_mode = 'QUATERNION'
    sleeve.rotation_quaternion = link.matrix_local.to_quaternion()
    paw(i,False)
mesh('Upright','ear-1',(-.78,0,2.32),(.34,.21,.68),orange,-26)
mesh('Inner','ear-1',(-.79,-.151,2.36),(.22,.083,.48),pink,-26)
mesh('Flop','ear1',(.86,-.24,1.85),(.28,.22,.59),orange,-33)
props = [mesh('Base','desk',(0,-.77,.092),(.69,.39,.06),metal,box=True),
         mesh('Display','lid',(0,-.76,.18),(.69,.37,.032),metal,box=True)]
# What the lids can do. The eye is one dark bead, so a look moves the bead and, further, the light in it.
SHAPES = dict(
    happy=lambda x,z,o: (x,.09*z+.31*(1-x*x)), shut=lambda x,z,o: (x,.085*z-.30*(1-x*x)+.06), half=lambda x,z,o: (x,min(z,.12+.1*z)),
    low=lambda x,z,o: (x,max(z,-.38+.15*z)), wide=lambda x,z,o: (1.07*x,1.13*z), sad=lambda x,z,o: (x,z-max(0,z)*.55*max(0,min(1,(x*o+.75)/1.5))))
lids = []
for eye,o in zip(eyes,(-1,1)):
    eye.shape_key_add(name='Basis')
    keys = {}
    for name,bend in SHAPES.items():
        keys[name] = eye.shape_key_add(name=name)
        for point in keys[name].data:
            point.co.x,point.co.z = bend(point.co.x,point.co.z,o)
    lids.append(keys)
tear = mesh('Tear','head',(.43,-.735,1.50),(.030,.022,.042),(.55,.78,1))
tear.data.materials[0].node_tree.nodes['Principled BSDF'].inputs['Roughness'].default_value = .12
glows = [c.data.materials[0].node_tree.nodes['Principled BSDF'].inputs['Base Color'] for c in cheeks]

# Tools.
teal, ink, paper = (.07,.38,.35), (.04,.08,.14), (1,.95,.8)
def block(name, pos, size, color, angle=0):
    return mesh(name,'tool',pos,size,color,angle,True)
book, pad, glass, cards = [], [], [], []
for i in (-1,1):
    book.extend([block('Cover',(.29*i,-.85,.61),(.31,.037,.34),teal,-10*i),
                 block('Pages',(.29*i,-.80,.65),(.29,.044,.33),paper,-10*i)])
    cards.append(block('Card',(i*.37,-.84,.78),(.29,.045,.31),teal if i<0 else ink,-8*i))
    for z in (.69,.8,.91):
        cards.append(block('Text',(i*.37,-.896,z),(.15,.01,.018),paper))
book.append(block('Spine',(0,-.89,.61),(.035,.04,.31),ink))
pad.extend([block('Pad',(0,-.75,.22),(.55,.35,.07),teal),
            block('Paper',(0,-.75,.3),(.51,.31,.02),paper)])
pen = block('Pen',(.21,-.78,.6),(.034,.034,.31),ink,23)
for j in range(36):
    t = j*pi/18
    glass.append(mesh('Rim','tool',(-.36+.277*cos(t),-.89,1.64+.277*sin(t)),(.04,.038,.04),ink))
glass.append(block('Handle',(-.56,-.89,1.18),(.055,.052,.24),teal,21))
TOOLS = dict(Reading=book,Writing=pad+[pen],Searching=glass,Splash=glass,Translating=cards,Typing=props,Open=props,Close=props)

# Bones that breathe do not blow up what hangs on them.
b.context.view_layer.objects.active = rig
b.ops.object.mode_set(mode='EDIT')
for name in ('head','arm-1','arm1','reach-1','reach1'):
    rig.data.edit_bones[name].inherit_scale = 'NONE'
b.ops.object.mode_set(mode='OBJECT')
for j in rig.pose.bones:
    j.rotation_mode = 'XYZ'

def turn(name,x=0,y=0,z=0):
    rig.pose.bones[name].rotation_euler = (rad(x),rad(y),rad(z))
def carried(name,p):
    """Where a point of the rest pose is now that this bone has moved."""
    j = rig.pose.bones[name]
    return j.matrix @ j.bone.matrix_local.inverted() @ p
HOME = {i: Vector((.43*i,-.46,.41)) for i in (-1,1)}
BODIES = [('body',Vector((0,0,.65)),Vector((.52,.4,.63)),.125),('head',Vector((0,0,1.58)),Vector((1.0,.687,.76)),.10)]
def outside(p):
    """A paw rests on fur and never goes into it: pushed out of head and belly, mostly towards the viewer."""
    for name,centre,size,room in BODIES:
        j = rig.pose.bones[name]
        back = j.matrix @ j.bone.matrix_local.inverted()
        q = back.inverted() @ p - centre
        r = Vector([a+room for a in size])
        d = sqrt(sum((a/c)**2 for a,c in zip(q,r)))
        if d < 1:
            side = sum((q[k]/r[k])**2 for k in (0,2))
            front = -r.y*sqrt(max(0,1-side))
            q = q/d if d > .9 else q.lerp(Vector((q.x,front,q.z)),.75) if q.y > front else q
            d = sqrt(sum((a/c)**2 for a,c in zip(q,r)))
            p = back @ ((q/d if d < 1 else q)+centre)
    return p

FLAT = {-1:-58,1:22}

def stand(name,c):
    """Put him into one moment of an act."""
    body = rig.pose.bones['body']
    body.location = (c['hipx'],0,c['hipz'])
    turn('body',c['bp'],c['br'],c['bt'])
    air = c['breath']*c['air']
    lift = c['hipz']
    give = c['squash']
    body.scale = (1+.008*air-.35*lift+.10*give,1+.016*air-.35*lift+.06*give,1+.012*air+.7*lift-.13*give)
    rig.pose.bones['head'].scale = (1+.045*give,1,1-.065*give)
    turn('head',c['hp']-.5*air,c['hr'],c['ht'])
    tool = rig.pose.bones['tool']
    turn('tool',0,c['toolr'],0)
    rig.pose.bones['desk'].location = (0,0,c['desk'])
    turn('lid',c['lid'])
    for i,k in ((-1,'L'),(1,'R')):
        base,mid,tip = c['ear'+k]*-i,c['mid'+k],c['tip'+k]
        base *= .55 if i < 0 else 1
        # Laid flat, the upright ear goes down to its side and the floppy one comes close to the cheek.
        base += FLAT[i]*c['fold'+k]
        turn(f'ear{i}',c['flap'+k]*1.2,base,c['swivel'+k])
        turn(f'earMid{i}',c['flap'+k]*1.4,.55*mid+.5*(mid-base),0)
        turn(f'earTip{i}',c['flap'+k]*1.6,.35*mid+.9*(tip-mid),0)
        f = c['foot'+k]
        turn(f'foot{i}',-f,-i*(4+.3*f),i*.2*f)
        for d in (-1,0,1):
            turn(f'foot{i}_toe{d}',-c['toes'+k]-.25*f,d*(2+.35*abs(c['toes'+k])),0)
            turn(f'wrist{i}_toe{d}',c['curl'+k]*(1-.12*abs(d))+c[f'd{d+1}{k}'],d*(1+9*c['spread'+k]),0)
        turn(f'wrist{i}',c['wrist'+k],0,i*5*c['spread'+k])
    turn('tail',0,.45*c['tail0']+c['tailup'],0)
    for n in range(1,6):
        turn(f'brush{n}',2.5*sin(rad(c[f'tail{n}']*9)),.30*c[f'tail{n}']+.55*(c[f'tail{n}']-c[f'tail{n-1}']),.35*c[f'tail{n}'])
    rig.pose.bones['tail'].location = (.5*c['hipx'],0,0)
    b.context.view_layer.update()
    # The glass keeps to the eye that looks through it.
    lens = carried('head',Vector((-.36,-.73,1.64)))-Vector((-.36,-.73,1.64))
    tool.location = lens*c['lens']+Vector((c['toolx'],c['tooly'],c['tool']))
    pen.location.x = .21+c['penx']
    pen.location.z = .6+c['penz']
    b.context.view_layer.update()
    for i,k in ((-1,'L'),(1,'R')):
        p = Vector([c[f'p{k}{a}'] for a in 'xyz'])
        fix,head = c['fix'+k],c['head'+k]
        # On a tool it moves with the tool, on the face with the head, and else with the body.
        goal = carried('body',p).lerp(carried('head',p),head)
        reach = p if name in ('Typing','Open','Close') else carried('tool',p)
        goal = goal.lerp(reach,min(1,fix))
        if name.startswith('Writing') and k=='R':
            goal = goal.lerp(carried('tool',pen.location+Vector((.03,-.05,.02))),min(1,max(0,1+c['tool']/.4)))
        if c['rim'+k] > 0:
            goal = goal.lerp(carried('lid',Vector((-.43,-.39,.18)))+Vector((0,.04,.13)),c['rim'+k])
        goal = outside(goal)
        arm = rig.pose.bones[f'arm{i}']
        arm.location = (0,0,0)
        b.context.view_layer.update()
        arm.location = arm.parent.matrix.to_3x3().inverted() @ (goal-carried(arm.name,HOME[i]))
        # Scale of a breathing parent is not part of a distance in the room.
        b.context.view_layer.update()
        miss = goal-carried(arm.name,HOME[i])
        arm.location += arm.parent.matrix.to_3x3().inverted() @ miss
    for key,shape in mouth_controls:
        shape.value = c[key]
    for k,keys,glint,x in zip('LR',lids,lights,(-.36,.36)):
        shut = min(1,max(0,c['shut'+k]))
        happy = min(1,max(0,c['happy']))*(1-shut)
        open_ = 1-max(shut,happy)
        for key,v in dict(shut=shut,happy=happy,half=c['half']*open_,low=c['low']*open_,wide=c['wide']*open_,sad=c['sad']*open_).items():
            keys[key].value = v
        lx,lz = c['lookx'],c['lookz']
        eyes[0 if k=='L' else 1].location = (x+.036*lx,-.646+.010*abs(lx),1.64+.026*lz)
        size = 1+(.16 if c['bead']>0 else .34)*c['bead']
        eyes[0 if k=='L' else 1].scale = (.152*size,.086,.172*size)
        glint.location = (x-.044+.088*lx,-.727+.018*abs(lx)+.010*abs(lz),1.695+.058*lz-.05*c['half']*open_)
        bright = max(0,1-2*max(shut,happy))*(1+.22*c['wide']+.3*c['sad'])*(1+(.3 if c['bead']>0 else .25)*c['bead'])
        glint.scale = Vector((.035,.014,.034))*max(1e-4,bright)
    for cheek,glow in zip(cheeks,glows):
        w = min(1,max(0,c['blush']))
        cheek.scale = (.125*(1+.22*w),.04,.055*(1+.35*w))
        cheek.location.z = 1.43+.022*max(c['happy'],c['low'])
        glow.default_value = (1,.33-.17*w,.27-.10*w,1)
    w = max(0,c['tear'])
    tear.scale = Vector((.030,.022,.042))*max(1e-4,w)
    tear.location.z = 1.50-.05*w
    s.camera.data.shift_x = -.060*c['cam']

b.ops.object.camera_add(location=(1,-10,2.95))
s.camera = b.context.object
s.camera.data.type = 'ORTHO'
s.camera.data.ortho_scale = 3.55
s.camera.rotation_euler = (Vector((0,0,1.45))-s.camera.location).to_track_quat('-Z','Y').to_euler()
# The same light for every clip, so that he does not change colour between them.
for p,power in [((-3,-4,6),550),((3,1,4),350),((3,-3,2),95)]:
    b.ops.object.light_add(type='AREA',location=p)
    light = b.context.object
    light.data.energy, light.data.size = power, 4
    light.rotation_euler = (Vector((0,0,1))-light.location).to_track_quat('-Z','Y').to_euler()

import sys, json
sys.path.insert(0,str(Path(__file__).resolve().parent))
import bisik_acts
args = sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []
only = '--check' in args
step = int(args[args.index('--step')+1]) if '--step' in args else 1
if '--draft' in args: s.cycles.samples = 5
names = [a for a in args if not a.startswith('--') and not a.isdigit()]
# Ears: the coat and the skin below it share their weights.
for name in ('Upright','Inner','Flop'):
    for ob in (b.data.objects[name],b.data.objects.get(name+' pile')):
        if ob is None: continue
        assert len(ob.vertex_groups)==3, ob.name
        assert all(abs(sum(g.weight for g in v.groups)-1)<1e-5 for v in ob.data.vertices), ob.name
made = bisik_acts.clips()
bisik_acts.check(made)
(out/'clips.json').write_text(json.dumps({k:len(v) for k,v in made.items()},indent=2))
every = [o for o in book+pad+glass+cards+[pen]+props]
if '--brand' in args:
    # The still of the icon, the splash and About is the first picture of his rest, so the app and its icon show one Bisik.
    for ob in every: ob.hide_render = True
    s.render.resolution_x = s.render.resolution_y = 1024
    s.cycles.samples = 128
    stand('Idle',made['Idle'][0])
    s.render.filepath = str(out/'brand.png')
    b.ops.render.render(write_still=True)
    sys.exit()
if '--web' in args:
    # The moments of Graph, for bisik_web.py.
    for ob in every: ob.hide_render = True
    state = bisik_acts.still(); bisik_acts.simulate(bisik_acts.WEB,state,bisik_acts.WEB.seconds*2)
    frames = bisik_acts.simulate(bisik_acts.WEB,state,bisik_acts.WEB.seconds)
    (out/'web').mkdir(parents=True,exist_ok=True)
    for n,at in enumerate(bisik_acts.WEB_MOMENTS):
        stand('Idle',frames[at])
        s.render.filepath = str(out/f'web/{n:02}.png')
        b.ops.render.render(write_still=True)
    sys.exit()
for name,frames in made.items():
    if names and name not in names: continue
    act = name[:-2] if name.endswith('In') else name
    for ob in every:
        ob.hide_render = ob not in TOOLS.get(act,[])
    folder = out/'frames'/name
    folder.mkdir(parents=True,exist_ok=True)
    for n in range(0,len(frames),8 if only else step):
        stand(act,frames[n])
        if only:
            pose = rig.evaluated_get(b.context.evaluated_depsgraph_get()).pose.bones
            for i in (-1,1):
                assert (pose[f'reach{i}'].tail-pose[f'wrist{i}'].head).length < .002, (name,n,i)
            continue
        s.render.filepath = str(folder/f'{n:04}.png')
        b.ops.render.render(write_still=True)
print('Verified',len(rig.data.bones),'bones and every paw anchor' if only else 'bones')
