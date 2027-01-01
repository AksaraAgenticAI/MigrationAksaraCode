"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {spawnSync}=require("node:child_process");
test("actual module capture gate requires every probe, screenshot and hierarchy, and rejects failed contrast receipts",()=>{
  // Parser-only fixture: these synthetic PNG headers never become product/device evidence.
  const code=`
import json, pathlib, runpy, struct, sys, tempfile
module=runpy.run_path(sys.argv[1]); manifest=module['manifest']
with tempfile.TemporaryDirectory() as tmp:
 root=pathlib.Path(tmp)
 def capture(name):
  (root/(name+'.png')).write_bytes(b'\\x89PNG\\r\\n\\x1a\\n'+struct.pack('>I',13)+b'IHDR'+struct.pack('>II',390,844))
  (root/(name+'.xml')).write_text('<hierarchy><node text="fixture"/></hierarchy>')
 for m,p in [(m,p) for m in module['MODULES'] for p in module['PHASES']]+[('sara','ivory')]:
  name=f'andromeda-{m}-{p}'; capture(name)
  meta=dict(module=m,phase=p,label='fixture',width=390,height=844,left=5,top=10,right=25,bottom=30,requiredPixels=5,darkGlyphPixels=35,lightGlyphPixels=20,warmBackgroundPixels=100,blueGlyphPixels=0 if p.startswith('automatic-ink-restart') else 30,expectedDarkInk=p not in ('dark','dark-cold'),expectedBlueInk=False,backgroundLuminance=.2,minimumContrast=3 if p.endswith('-icon') else 4.5,readablePixels=20,passed=True)
  if p in module['FLAT_LIGHT_PHASES']:
   # Real Stream failure: approved near-white backing counts as a light pixel
   # and has too little chromatic spread for the old warm threshold.
   meta.update(backgroundArgb=0xFFFFFCF8-(1<<32),approvedLightSurface=True,readableDarkGlyphPixels=15,lightGlyphPixels=300,warmBackgroundPixels=0,backgroundLuminance=.976581156)
  (root/(name+'.appearance.json')).write_text(json.dumps(meta))
 for n in ['open-'+m for m in module['MODULES']]+['page-'+m for m in module['HOST_ROUTES']]+['page-'+m+'-'+theme for m in module['HOST_ROUTES'] for theme in ('light','dark','default')]: capture(n)
 caption=root/'andromeda-editor-dark-caption.contrast.json'
 caption_meta=dict(label='Powered By Concat',left=5,top=35,right=25,bottom=55,backgroundArgb=-15724528,backgroundLuminance=.004,minimumContrast=4.5,readablePixels=35,requiredPixels=5,passed=True)
 caption.write_text(json.dumps(caption_meta))
 r=manifest(root)
 assert r['editorDarkCaption']['probe']==caption_meta
 caption.write_text(json.dumps(dict(caption_meta,readablePixels=1)))
 try: manifest(root)
 except ValueError as e: assert 'Editor dark caption contrast failed' in str(e)
 else: raise AssertionError('invalid caption accepted')
 caption.write_text(json.dumps(caption_meta))
 assert len(r['ordinaryForegroundProbes'])==46 and len(r['dashboardCaptures'])==33
 # Old custom-blue receipts must never substitute for automatic ink or bypass contrast.
 for phase in ('automatic-ink-restart','automatic-ink-restart-icon'):
  target=root/f'andromeda-music-{phase}.appearance.json'; valid=json.loads(target.read_text())
  for mutation in (dict(expectedBlueInk=True),dict(expectedDarkInk=False),dict(darkGlyphPixels=1,blueGlyphPixels=100),dict(blueGlyphPixels=5),dict(readablePixels=1)):
   target.write_text(json.dumps(dict(valid,**mutation)))
   try: manifest(root)
   except ValueError: pass
   else: raise AssertionError(f'legacy swatch or insufficient automatic ink accepted: {phase} {mutation}')
  target.write_text(json.dumps(valid))
  old=root/target.name.replace('automatic-ink-restart','swatch-restart')
  target.rename(old)
  try: manifest(root)
  except ValueError as e: assert 'Appearance receipt phase mismatch' in str(e)
  else: raise AssertionError('legacy receipt name accepted')
  old.rename(target)
 target=root/'andromeda-music-ivory.appearance.json'; valid=json.loads(target.read_text())
 broken=dict(valid,darkGlyphPixels=1)
 target.write_text(json.dumps(broken))
 try: manifest(root)
 except ValueError as e: assert 'defined rule' in str(e)
 else: raise AssertionError('invalid pixel receipt accepted')
 target.write_text(json.dumps(valid))
 # Verify each flat Light phase enforces independent signed palette membership
 # and independently contrasting dark glyphs, not merely the receipt's PASS.
 for phase in module['FLAT_LIGHT_PHASES']:
  target=root/f'andromeda-streaming-{phase}.appearance.json'; valid=json.loads(target.read_text())
  for mutation in (dict(backgroundArgb=-1),dict(backgroundArgb=0xFFFFFCF8),dict(approvedLightSurface=False),dict(readableDarkGlyphPixels=1),dict(readableDarkGlyphPixels=21),dict(readablePixels=1)):
   target.write_text(json.dumps(dict(valid,**mutation)))
   try: manifest(root)
   except ValueError as e: assert 'defined rule' in str(e)
   else: raise AssertionError(f'invalid flat light receipt accepted: {phase} {mutation}')
  target.write_text(json.dumps(valid))
 (root/'page-crypto.png').unlink()
 try: manifest(root)
 except FileNotFoundError: pass
 else: raise AssertionError('missing module capture accepted')
`;
  const r=spawnSync("python3",["-c",code,path.join(__dirname,"module-appearance-evidence.py")],{encoding:"utf8"});
  assert.equal(r.status,0,r.stderr);
});

test("signed flat Light parser palette mirrors canonical Aksara roles",()=>{
  const host=fs.readFileSync(path.join(__dirname,"../android-native/integrations/look/src/main/java/my/aksara/look/AksaraLook.kt"),"utf8");
  const roles=["lightBackground","lightSurface","lightSecondarySurface","lightSelectedSurface"];
  const expected=roles.map(role=>Number.parseInt(host.match(new RegExp("val "+role+" = Color\\(0x([0-9A-Fa-f]{8})\\)"))[1],16)|0).sort((a,b)=>a-b);
  const r=spawnSync("python3",["-c","import json,runpy,sys; print(json.dumps(sorted(runpy.run_path(sys.argv[1])['LIGHT_SURFACE_ARGB'])))",path.join(__dirname,"module-appearance-evidence.py")],{encoding:"utf8"});
  assert.equal(r.status,0,r.stderr);
  assert.deepEqual(JSON.parse(r.stdout),expected);
});

// Derive the phase set independently from the actual Android screenshot producer.
test("manifest consumes exactly the current Android automatic-ink evidence phases",()=>{
  const producer=fs.readFileSync(path.join(__dirname,"../android-native/app/src/androidTest/java/my/aksara/nativeapp/AndromedaAppearanceDeviceTest.kt"),"utf8");
  const expected=[...producer.matchAll(/modules\.forEach\{openModule\(app,it,"([^"$]+)"\)\}/g)].map(m=>m[1]);
  assert.match(producer,/modules\.forEach\{openModule\(app,it,"\$theme-cold"\)\}/);
  expected.push(...[...producer.matchAll(/=verifyColdFlatTheme\("([^"$]+)"\)/g)].map(m=>m[1]+"-cold"));
  expected.push(...[...producer.matchAll(/capture\(app,module\.id,"([^"$]+)"/g)].map(m=>m[1]));
  assert.equal(expected.length,9);
  assert.equal(new Set(expected).size,9);
  assert.match(producer,/\.put\("expectedBlueInk",false\)/);
  assert.doesNotMatch(producer, /if\(expectedBlueInk\)|"swatch-restart(?:-icon)?"/);
  const r=spawnSync("python3",["-c","import json,runpy,sys; print(json.dumps(sorted(runpy.run_path(sys.argv[1])['PHASES'])))",path.join(__dirname,"module-appearance-evidence.py")],{encoding:"utf8"});
  assert.equal(r.status,0,r.stderr);
  assert.deepEqual(JSON.parse(r.stdout),expected.sort());
});
