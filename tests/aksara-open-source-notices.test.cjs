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
 assert.ok(files.length>=4);
 for(const file of files)assert.ok(fs.statSync(path.join(root,"android-native/app/src/main/assets/licenses",file)).size>500,file);
 assert.match(page,/GNU AGPL 3\.0/);assert.match(page,/no warranty/);
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraAboutContent.kt"),/OpenSourceNotices\(\)/);
});
