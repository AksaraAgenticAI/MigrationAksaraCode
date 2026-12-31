"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const page=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/OpenSourceNotices.kt");
const registry=read("docs/integrations/UPSTREAM_REGISTRY.md"),notices=read("THIRD_PARTY_NOTICES.md");

test("every application built from open source links the exact source it was built from",()=>{
 const upstreams=JSON.parse(read("android-native/integrations/upstreams.json"));
 const commits=[...JSON.stringify(upstreams).matchAll(/"([0-9a-f]{40})"/g)].map(m=>m[1]);
 assert.ok(commits.length>=4);
 for(const commit of commits){assert.ok(page.includes(commit),commit);assert.ok(registry.includes(commit),commit);}
 for(const [,name] of page.matchAll(/OpenSourceApplication\("([^"]+)"/g))assert.ok(notices.includes(name),name);
});

test("the licence texts the page opens are packaged, and the combined work is stated as AGPL",()=>{
 const files=[...page.matchAll(/to "([^"]+\.txt)"/g)].map(m=>m[1]);
 assert.ok(files.length>=3);
 for(const file of files)assert.ok(fs.statSync(path.join(root,"android-native/app/src/main/assets/licenses",file)).size>500,file);
 assert.match(page,/GNU AGPL 3\.0/);assert.match(page,/no warranty/);
 // About opens the page of licences, and the page shows them.
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraAboutContent.kt"),/uiLabel\("Open source licences"[^\n]*onLicences/);
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt"),/"Licences" -> [^\n]*OpenSourceNotices\(\)/);
 // Cortex has an About of its own, and it leads to the same page and back.
 const cortex=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexDialogs.kt");
 assert.match(cortex,/uiLabel\("Open source licences"[^\n]*onLicences/);
 assert.match(cortex,/"Licences" -> [^\n]*OpenSourceNotices\(\)/);
 assert.match(cortex,/dialog=="Settings:Licences" -> "Settings:About Cortex"/);
});

test("every packaged asset and font has an owner in the licence inventory",()=>{
 const rules=JSON.parse(read("android-native/ci/license-rules.json"));
 const match=name=>rules.apk.find(r=>new RegExp(r.path).test(name));
 const files=require("node:child_process").execFileSync("git",["ls-files","android-native/app/src"],{cwd:root,encoding:"utf8"}).split("\n");
 const names=files.flatMap(f=>{
  const asset=f.match(/^android-native\/app\/src\/(?:main|cortex)\/(assets\/.+)$/),font=f.match(/\/res\/(font\/[^.]+)\.ttf$/);
  return asset?[asset[1]]:font?["res:"+font[1]]:[];
 });
 assert.ok(names.length>50);
 assert.deepEqual(names.filter(n=>!match(n)),[]);
 assert.equal(match("assets/new-model/weights.bin"),undefined);
 for(const r of [...rules.apk,...rules.workstation])assert.ok(rules.components[r.component],r.component);
 for(const [key,c] of Object.entries(rules.components))assert.ok(c.name&&c.licence&&c.source,key);
 const listed=read("docs/licenses/components.tsv");
 for(const c of Object.values(rules.components))assert.ok(listed.includes(`\t${c.name}\t`),c.name);
});

test("World land asset has exact independent public-domain attribution and packaged source notices",()=>{
 const rules=JSON.parse(read("android-native/ci/license-rules.json"));
 const asset="assets/world/ne_110m_land.geojson";
 const entry=rules.apk.find(r=>new RegExp(r.path).test(asset));
 assert.equal(entry.component,"natural-earth-world");
 assert.equal(rules.components[entry.component].licence,"public domain");
 assert.equal(rules.apk.find(r=>new RegExp(r.path).test("assets/world/unverified.geojson")),undefined);
 const bytes=fs.readFileSync(path.join(root,"android-native/app/src/main",asset));
 assert.equal(require("node:crypto").createHash("sha256").update(bytes).digest("hex"),"9e0729ee253ca7d7a5c4ae9395fb1902264c5377c52e224d13dd85010e2835d9");
 assert.ok(page.includes("https://www.naturalearthdata.com/about/terms-of-use/"));
 assert.ok(page.includes('to "EXPLORE-PORTS.txt"'));
 for(const pin of ["ed150e8900a6b75713d4fd57418ea132e1a0a888","3f26e99824ef9054ede620b407bff3f946551d61","88d1dd039e64e31dc0c211a7acf291a6c055eb1c","28debdaf2fba6f00ca866d9ebac1ea18cbed5c73"]){
  assert.ok(page.includes(pin),pin);
  assert.ok(notices.includes(pin),pin);
  assert.ok(read("android-native/app/src/main/assets/licenses/EXPLORE-PORTS.txt").includes(pin),pin);
 }
});

test("World offline populated places pin and exact public-domain inventory rule",()=>{
 const asset="assets/world/populated_places.json";
 const rules=JSON.parse(read("android-native/ci/license-rules.json"));
 const entry=rules.apk.find(r=>new RegExp(r.path).test(asset));
 assert.equal(entry.component,"natural-earth-world-places");
 assert.equal(rules.components[entry.component].licence,"public domain");
 assert.equal(rules.apk.find(r=>new RegExp(r.path).test("assets/world/foreign_places.json")),undefined);
 const bytes=fs.readFileSync(path.join(root,"android-native/app/src/main",asset));
 assert.equal(bytes.length,229461);
 assert.equal(require("node:crypto").createHash("sha256").update(bytes).digest("hex"),"05c33420af47d44f9ff736393b327e3c2ca04a0aed44dc9033348187f1efc667");
 const data=JSON.parse(bytes);
 assert.equal(data.places.length,7342);
 assert.equal(data.meta.commit,"ca96624a56bd078437bca8184e78163e5039ad19");
 assert.match(data.meta.license,/Public domain/);
});
