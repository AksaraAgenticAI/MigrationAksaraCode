"""Bisik Anima: owner-approved rig ac47e17, articulated ears. Blender 4, Z up."""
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
s.render.resolution_x = s.render.resolution_y = 192
s.render.resolution_percentage = 100
s.render.fps = 16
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
joint('lid',(0,-1.13,.15),'root')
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
    def surface(pt, opened):
        x,y,z = pt
        u = abs(x)
        lip = 1.421 - .035*sin(pi*u) + .008*u
        if tongue:
            xx = .061*x
            zz = 1.386 + opened*(-.061 + .024*z)
        else:
            xx = .148*x
            zz = lip + .016*z - opened*.139*max(0,1-2.4*x*x)*(1-z)/2
        depth = sqrt(max(0,1-(xx/.49)**2-((zz-1.43)/.215)**2))
        yy = -.59-.17*depth + .006*y
        yy += (.045-.073*opened) if tongue else -.013
        return xx,yy,zz
    for v,p in zip(ob.data.vertices,sphere):
        v.co = surface(p,0)
    ob.shape_key_add(name='Basis')
    key = ob.shape_key_add(name='Open smile')
    for v,p in zip(key.data,sphere):
        v.co = surface(p,1)
    mouth_controls.append(key)
    for frame,value in [(1,.83),(52,.83),(60,0),(64,1),(67,.14),(70,.92),(75,.46),(81,0),(141,0),(145,.83)]:
        key.value = value
        key.keyframe_insert('value',frame=frame)

mouth_controls, lights, lids = [], [], []
expression('Smile',(.082,.015,.016))
expression('Tongue',(1,.19,.23),True)
eyes = []
for i in (-1,1):
    x = i*.36
    eyes.append(mesh('Eye','head',(x,-.646,1.64),(.152,.086,.172),(.034,.011,.006)))
    shine = mesh('Catchlight','head',(x-.044,-.727,1.695),(.035,.014,.034),(1,1,1))
    lights.append(shine)
    for frame in (27,66,113):
        if frame == 66 and i < 0:
            continue
        for offset,factor in [(-2,1),(-1,0),(1,0),(2,1)]:
            shine.scale = (.035*factor,.014*factor,.034*factor)
            shine.keyframe_insert('scale',frame=frame+offset)
    mesh('Cheek','head',(i*.55,-.566,1.43),(.125,.04,.055),pink)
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
props = [mesh('Base','root',(0,-.77,.092),(.69,.39,.06),metal,box=True),
         mesh('Display','lid',(0,-.76,.18),(.69,.37,.032),metal,box=True)]
def pose(name,frame,x=0,y=0,z=0):
    j = rig.pose.bones[name]
    j.rotation_mode = 'XYZ'
    j.rotation_euler = tuple(map(rad,(x,y,z)))
    j.keyframe_insert('rotation_euler',frame=frame)
for f in range(1,146,16):
    wave = (f//16)%2
    pose('body',f,3*wave)
    pose('tail',f,0,12*wave)
    pose('ear-1',f,0,7*wave)
    pose('ear1',f+2,0,-9*wave)
for f,a,t in [(1,0,0),(24,-5,4),(49,0,0),(64,6,10),(73,5,9),(81,0,0),(96,10,0),(132,10,0),(145,0,0)]:
    pose('head',f,a,t)
for f,a in [(55,0),(61,-10),(66,6),(72,-4),(79,0),(103,0),(107,8),(112,0)]:
    pose('ear1',f,0,a)
for eye in eyes:
    eye.shape_key_add(name='Basis')
    arc = eye.shape_key_add(name='Happy lid')
    for point in arc.data:
        point.co.z = .09*point.co.z + .31*(1-point.co.x**2)
    lids.append(arc)
    for f in (27,66,113):
        if f==66 and eye.location.x<0:
            continue
        for delta in (-2,0,2):
            arc.value = float(delta == 0)
            arc.keyframe_insert('value',frame=f+delta)

for f,a in [(49,0),(56,-45),(63,-112),(70,-112),(81,0)]:
    pose('arm1',f,a)
for f,a in [(81,0),(85,0),(98,104),(130,104),(143,0),(145,0)]:
    pose('lid',f,a)
for i in (-1,1):
    for f in range(98,131,4):
        pose(f'arm{i}',f,-8+9*i*(-1)**((f-98)//4))
    for f in (81,145):
        pose(f'arm{i}',f)
    if i==-1:
        for f,a in [(85,13),(94,-54),(98,-8),(130,-8),(134,-54),(143,13)]:
            pose('arm-1',f,a)
# Sample the actual hinge in world space. Keep the paw on its rim
# during opening and closing, blending to alternating keyboard contacts.
from math import sin, cos, pi
for f in range(49,146):
    s.frame_set(f)
    lid = rig.pose.bones['lid']
    rim = lid.matrix @ lid.bone.matrix_local.inverted() @ Vector((-.43,-.39,.18))
    for i in (-1,1):
        arm = rig.pose.bones[f'arm{i}']
        home = Vector((.43*i,-.46,.41))
        key = Vector((.43*i,-.54,.32 + .055*((f+2*i)%8)/8))
        w = max(0,min(1,(f-81)/4,(145-f)/4))
        rest = Vector((.342*i,-.57,.628))
        goal = rest.lerp(key,w)
        if 98 <= f <= 130:
            phase = (f-98)*pi/4
            goal = Vector((i*(.36+.04*sin(phase/2)), -.56+.055*cos(phase/2), .32+.046*(1+i*cos(phase))))
        if f < 81 and i == 1:
            u = min(1,(f-49)/14,(81-f)/11)
            u = u*u*(3-2*u)
            goal = rest.lerp(Vector((.36,-.84,1.20)),u)
            goal.x += .25*sin(pi*u)
            goal.y -= .19*sin(pi*u)
        if i == -1:
            contact = max(0,min(1,(f-81)/4,(98-f)/4)) + max(0,min(1,(f-130)/4,(145-f)/4))
            goal = goal.lerp(rim + Vector((0,.04,.13)),contact)
        arm.location = (0,0,0)
        b.context.view_layer.update()
        current = arm.matrix @ arm.bone.matrix_local.inverted() @ home
        arm.location = arm.parent.matrix.to_3x3().inverted() @ (goal-current)
        arm.keyframe_insert('location',frame=f)
# Validate sleeve anchors against the evaluated animated skeleton.
for frame in (1,64,84,94,103,112,136,144):
    s.frame_set(frame)
    evaluated = rig.evaluated_get(b.context.evaluated_depsgraph_get()).pose.bones
    for i in (-1,1):
        gap = (evaluated[f'reach{i}'].tail-evaluated[f'wrist{i}'].head).length
        assert gap < .002, (frame,i,gap)
print('Shoulder reach validated')
for ob in props:
    for f,hidden in [(1,True),(81,False)]:
        ob.hide_render = ob.hide_viewport = hidden
        for k in ('hide_render','hide_viewport'):
            ob.keyframe_insert(k,frame=f)
# Independent clips with common rest pose and eased tool entry.
import json
names = 'Greeting Thinking Waiting Reading Writing Searching Listening Speaking Translating Dreaming Sleeping Remembering Completed Error Cancelled'.split()
clips = dict(Idle=[1,48], Ambient=[49,80], Working=[81,144])
end = 144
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
def visible(ob,frame,on):
    ob.hide_render = ob.hide_viewport = not on
    for prop in ('hide_render','hide_viewport'):
        ob.keyframe_insert(prop,frame=frame)
for ob in props:
    visible(ob,145,False)
all_tools = book+pad+glass+cards+[pen]
for ob in all_tools:
    visible(ob,1,False)
def ease(x):
    x=min(1,max(0,x))
    return x*x*(3-2*x)
for name in names:
    start=end+1
    end+=32 if name not in ('Sleeping','Dreaming','Waiting') else 48
    clips[name]=[start,end]
    s.timeline_markers.new(name,frame=start)
    tools={'Reading':book,'Writing':pad+[pen],'Searching':glass,'Translating':cards}.get(name,[])
    for ob in all_tools:
        visible(ob,start,ob in tools)
    for f in range(start,end+1):
        s.frame_set(f)
        t=(f-start)/(end-start)
        phase=2*pi*t
        u=ease(min(t,1-t)*4)
        wave,beat=sin(phase),sin(phase*3)
        nod,tilt,turn=0,0,0
        smile=.83
        left,right=[Vector((i*.43,-.46,.41)) for i in (-1,1)]
        # The magnifying glass is the tallest prop and needs a deeper rest to leave the frame.
        shift=Vector((0,0,-(2.65 if name=='Searching' else 1.98)*(1-u)))
        if name=='Greeting':
            right=Vector((.96+.14*beat,-.65,1.25+.08*cos(phase*3)))
            tilt=-7
        elif name=='Thinking':
            right=Vector((.22,-.79,1.16))
            nod,tilt,smile=-8,10+3*wave,0
        elif name=='Waiting':
            turn,smile=19*wave,.04
            right.z+=.12*(1+beat)
        elif name=='Reading':
            nod,turn,smile=13,10*beat,.08
            left,right=[Vector((i*.58,-.9,.58)) for i in (-1,1)]
        elif name=='Writing':
            nod,smile=14,.04
            pen.location.x=.2+.19*wave
            pen.location.z=.625+.026*beat
            pen.keyframe_insert('location',frame=f)
            right=pen.location.copy()
            left=Vector((-.41,-.66,.47))
        elif name=='Searching':
            smile=.1
            shift.x=.12*beat*u
            left=Vector((-.56+shift.x,-.89,1.13))
            turn=4*beat
        elif name=='Listening':
            tilt,turn,smile=13+3*wave,-9,.1
            left=Vector((-.89,-.46,1.39))
        elif name=='Speaking':
            smile=.51+.46*sin(5*phase)
            nod=4*beat
            right=Vector((.72,-.63,.87+.16*wave))
        elif name=='Translating':
            turn,smile=17*wave,.5+.46*beat
            shift.z+=.06*beat*u
            left,right=[Vector((i*.44,-.94,.52+.06*beat)) for i in (-1,1)]
        elif name in ('Dreaming','Sleeping'):
            nod,tilt,smile=12+2*wave,(-18 if name=='Sleeping' else 9*wave),(.04 if name=='Sleeping' else .62)
            left,right=[Vector((i*.19,-.71,.87)) for i in (-1,1)]
        elif name=='Remembering':
            nod,turn=-11,12*wave
            left=Vector((-.79,-.53,1.52))
        elif name=='Completed':
            left,right=[Vector((i*.95,-.48,1.39+.13*beat)) for i in (-1,1)]
            nod,smile=-7,1
        elif name=='Error':
            tilt,smile=-17+4*beat,0
            right=Vector((.93,-.4,1.54+.09*beat))
        elif name=='Cancelled':
            turn,smile=16*beat,0
            left,right=[Vector((-.12*i,-.75+.15*i,.79)) for i in (-1,1)]
        tool=rig.pose.bones['tool']
        tool.location=shift
        tool.keyframe_insert('location',frame=f)
        pose('body',f,2*u*(1+wave))
        pose('head',f,nod*u,tilt*u,turn*u)
        pose('tail',f,0,16*u*sin(phase*2-.45))
        for i in (-1,1):
            pose(f'ear{i}',f,0,u*(7*sin(phase*2-.34*i)-tilt*.32))
        for key in mouth_controls:
            key.value=.83+(smile-.83)*u
            key.keyframe_insert('value',frame=f)
        closure=u if name in ('Sleeping','Dreaming','Completed') else ease(1-abs(f-start-11-names.index(name)%8)/2)
        for lid,glint in zip(lids,lights):
            lid.value=closure
            lid.keyframe_insert('value',frame=f)
            glint.scale=Vector((.035,.014,.034))*max(0,1-2*closure)
            glint.keyframe_insert('scale',frame=f)
        for i,target in [(-1,left),(1,right)]:
            arm=rig.pose.bones[f'arm{i}']
            pose(arm.name,f)
            arm.location=(0,0,0)
            b.context.view_layer.update()
            home=Vector((.43*i,-.46,.41))
            current=arm.matrix @ arm.bone.matrix_local.inverted() @ home
            arm.location=arm.parent.matrix.to_3x3().inverted() @ (Vector((.342*i,-.57,.628)).lerp(target if (target-home).length>.001 else Vector((.342*i,-.57,.628)),u)-current)
            arm.keyframe_insert('location',frame=f)
# Build expressive, independently phased ear poses for every clip. Each clip
# has a common neutral boundary, except a few breathing loops whose phase closes.
# Root rotates first, mid follows, tip overshoots and settles like soft cartilage.
EAR_STYLE = {
    'Idle':(4,8,5), 'Ambient':(12,21,10), 'Working':(5,14,8),
    'Greeting':(13,25,10), 'Thinking':(-9,23,15), 'Waiting':(10,20,17),
    'Reading':(-8,15,7), 'Writing':(-7,17,6), 'Searching':(17,28,8),
    'Listening':(16,38,15), 'Speaking':(8,18,12), 'Translating':(9,20,12),
    'Dreaming':(-14,-20,5), 'Sleeping':(-19,-26,3), 'Remembering':(12,25,9),
    'Completed':(15,35,15), 'Error':(-18,-25,19), 'Cancelled':(-13,-18,12)
}
def ear_motion(name,start,end):
    a,b,energy=EAR_STYLE[name]
    for f in range(start,end+1):
        t=(f-start)/(end-start)
        envelope=ease(min(t,1-t)*5)
        phase=2*pi*t
        for side,attitude in ((-1,a),(1,b)):
            # Floppy ear can perk up as well as droop; asymmetric neutral is untouched.
            twitch=sin(phase*2.0+side*.8)
            follow=sin(phase*2.0+side*.8-.72)
            trail=sin(phase*2.0+side*.8-1.35)
            pose(f'ear{side}',f,envelope*energy*.4*twitch,envelope*(-side*attitude+side*energy*.42*twitch),envelope*energy*.22*sin(phase+side))
            pose(f'earMid{side}',f,envelope*energy*.45*follow,envelope*(-side*attitude*.75+side*energy*.45*follow),envelope*energy*.2*follow)
            pose(f'earTip{side}',f,envelope*energy*.5*trail,envelope*(-side*attitude*.42+side*energy*.65*trail),envelope*energy*.25*trail)
for name,(start,finish) in clips.items():
    ear_motion(name,start,finish)
# Verify all deform bones and weight sums, not just the root rotation.
for name in ('Upright','Inner','Flop'):
    for ob in (b.data.objects[name],b.data.objects.get(name+' pile')):
        if ob is None: continue
        assert len(ob.vertex_groups)==3, ob.name
        assert all(abs(sum(g.weight for g in v.groups)-1)<1e-5 for v in ob.data.vertices), ob.name

clips.update(Open=[81,98],Typing=[99,130],Close=[131,144])
# 32 fps retains original wall-clock clip lengths and gives smoother articulation.
for action in b.data.actions:
    for curve in action.fcurves:
        for key in curve.keyframe_points:
            key.co.x=2*(key.co.x-1)+1
            key.handle_left.x=2*(key.handle_left.x-1)+1
            key.handle_right.x=2*(key.handle_right.x-1)+1
        curve.update()
for marker in s.timeline_markers:
    marker.frame=2*(marker.frame-1)+1
clips={name:[2*(start-1)+1,2*finish] for name,(start,finish) in clips.items()}
s.render.fps=32
end*=2
# Listen to a distant sound, investigate, settle, then rub a sleepy cheek.
start=end+1
end+=384
clips['Idle']=[start,end]
for ob in all_tools+props:
    visible(ob,start,False)
for f in range(start,end+1):
    s.frame_set(f)
    t=(f-start)/32
    def beat(at,width):
        return ease(1-abs(t-at)/width)
    def cue(a,b,c,d):
        return ease((t-a)/(b-a))*ease((d-t)/(d-c))
    breath=sin(2*pi*t/4)+.17*sin(2*pi*t/3)
    hear=cue(.85,1.28,2.35,3.2)
    peek=cue(4.25,5.1,5.65,6.8)
    rub=cue(7.55,8.35,9.45,10.4)
    settle=beat(10.5,.78)
    pose('body',f,1.65*breath+3*peek,2*hear-3*rub,3*peek)
    pose('head',f,-5*hear+7*peek+5*rub+2*settle,8*hear-8*peek+10*rub,13*hear-16*peek)
    pose('tail',f,0,5*breath+14*beat(2.6,.7)+11*beat(6.3,.8)-5*rub,6*peek)
    for i in (-1,1):
        for k,bone in enumerate(('ear','earMid','earTip')):
            lag=.074*k
            twitch=beat(.95+lag,.22)-.42*beat(1.25+lag,.19)+beat(5.75+lag,.19)
            bend=(11 if i<0 else -39)*cue(.84+lag,1.31+lag,2.14+lag,3.10+lag)
            bend+=(-17 if i<0 else -15)*peek+(-19 if i<0 else 12)*rub
            bend+=i*(3*breath-12*twitch+7*beat(10.38+lag,.35))
            pose(f'{bone}{i}',f,3*breath+4*twitch,bend*(1,.67,.39)[k],i*4*hear)
        arm=rig.pose.bones[f'arm{i}']
        lift=rub if i==1 else 0
        pose(arm.name,f,-64*lift)
        # Rotate about shoulder, then translate the paw to its cheek contact.
        home=Vector((.43*i,-.46,.41))
        target=home.lerp(Vector((.65,-.63,1.29+.048*sin(13*t))),lift)
        target.x+=.22*sin(pi*lift)*i
        target.z+=.025*breath+.218*(1-lift)
        target.x-=.088*i*(1-lift)
        target.y-=.11*(1-lift)
        arm.location=(0,0,0)
        b.context.view_layer.update()
        current=arm.matrix @ arm.bone.matrix_local.inverted() @ home
        arm.location=arm.parent.matrix.to_3x3().inverted() @ (target-current)
        arm.keyframe_insert('location',frame=f)
    close=max(beat(2.96,.15),beat(6.0,.14),beat(6.31,.13),cue(8.2,8.45,9.37,9.71),beat(11.22,.18))
    for lid,glint in zip(lids,lights):
        lid.value=close
        lid.keyframe_insert('value',frame=f)
        glint.scale=Vector((.035,.014,.034))*max(0,1-2*close)
        glint.keyframe_insert('scale',frame=f)
    for key in mouth_controls:
        key.value=.83-.74*hear-.54*peek+.15*rub
        key.keyframe_insert('value',frame=f)
# Delay the outer joints behind the root. Keep the typing loop independent.
for action,(a,z) in clips.items():
    if action=='Working': continue
    for frame in range(a,z+1,2):
        u=(frame-a)/(z-a-1)
        window=sin(pi*u)**2
        cycle=2*pi*u*(4 if action=='Idle' else 1)
        soft=.38 if action in ('Sleeping','Dreaming') else 1
        for n in range(1,6):
            wave=sin(cycle-.46*n)
            pose('brush'+str(n),frame,2*window*wave,soft*window*(4.5*wave+2*sin(cycle*2-.6*n)),4*window*cos(cycle-.37*n))
        for i in (-1,1):
            stretch=soft*window*(.5+.5*sin(cycle+i*1.4))
            pose(f'foot{i}',frame,10*stretch,-i*(9+8*stretch),i*6*stretch)
            grip=action in ('Writing','Reading','Searching','Translating','Open','Close')
            wave=action in ('Greeting','Completed','Ambient')
            press=(1+i*cos(8*pi*u))*.5 if action=='Typing' else 0
            flex=window*(35 if grip else -17 if wave else 0)
            pose(f'wrist{i}',frame,22+9*stretch+flex+12*press,i*8*stretch,i*(5*stretch+window*(18 if wave else 5)*sin(cycle*3)))
            for d in (-1,0,1):
                lag=sin(cycle*2+i*.65-d*.5)
                curl=soft*window*((26 if grip else 7)+lag*(9 if wave else 5))
                pose(f'wrist{i}_toe{d}',frame,curl+press*15,d*stretch*6,0)
                pose(f'foot{i}_toe{d}',frame,soft*window*(5+8*lag),d*stretch*5,0)
# Validate joint ownership and the entire evaluated shoulder-to-paw chain.
for i in (-1,1):
    for parent in (f'foot{i}',f'wrist{i}'):
        for digit in (-1,0,1):
            assert rig.data.bones[f'{parent}_toe{digit}'].parent.name==parent
for frame in range(97,end+1,8):
    s.frame_set(frame)
    evaluated=rig.evaluated_get(b.context.evaluated_depsgraph_get()).pose.bones
    for i in (-1,1):
        assert (evaluated[f'reach{i}'].tail-evaluated[f'wrist{i}'].head).length<.002
print('Verified',len(rig.data.bones),'bones and all sampled paw anchors')

(out/'clips.json').write_text(json.dumps(clips,indent=2))

b.ops.object.camera_add(location=(1,-10,2.95))
s.camera = b.context.object
s.camera.data.type = 'ORTHO'
s.camera.data.ortho_scale = 3.55
s.camera.rotation_euler = (Vector((0,0,1.45))-s.camera.location).to_track_quat('-Z','Y').to_euler()
for p,power in [((-3,-4,6),550),((3,1,4),350),((3,-3,2),95)]:
    b.ops.object.light_add(type='AREA',location=p)
    light = b.context.object
    light.data.energy, light.data.size = power, 4
    if power == 95:
        light.data.energy=0
        light.data.keyframe_insert("energy",frame=start-1)
        light.data.energy=95
        light.data.keyframe_insert("energy",frame=start)
    light.rotation_euler = (Vector((0,0,1))-light.location).to_track_quat('-Z','Y').to_euler()
s.frame_end = end
# Follow the head lean in two poses so the upright ear stays inside the camera.
for action in ('Sleeping','Error'):
    a,z=clips[action]
    for frame in range(a,z+1):
        t=(frame-a)/(z-a)
        s.camera.data.shift_x=-.070*ease(min(t,1-t)*4)
        s.camera.data.keyframe_insert('shift_x',frame=frame)
for label,f in [('Idle',start),('Ambient',97),('Working',161)]:
    s.timeline_markers.new(label,frame=f)
s.frame_set(start)
s.render.filepath = '//frames/'
s.frame_start=97
b.ops.wm.save_as_mainfile(filepath=str(out/'Bisik.blend'))
# Optional still/rig validation keeps full animation rendering the default.
import os
if os.environ.get('BISIK_RIG_ONLY') != '1':
    b.ops.render.render(animation=True)
