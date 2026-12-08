"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const {validate,plan,parseTree,inventory,safePath}=require("./forge.cjs");
const registry=require("./registry.json");
test("repository references and all routed skills are valid",()=>assert.deepEqual(validate(),[]));
test("rejects missing references and unknown route skills",()=>{
 const r=structuredClone(registry);r.skills[0].refs.push("not-present");r.routes[0].skills.push("unknown");
 const errors=validate(r);assert.ok(errors.some(x=>x.includes("missing reference")));assert.ok(errors.some(x=>x.includes("invalid route")));
});
test("rejects duplicate domains and unsafe paths",()=>{
 const r=structuredClone(registry);r.skills[0].domains.push(r.skills[1].domains[0]);r.skills[0].path="../escape";
 const errors=validate(r);assert.ok(errors.some(x=>x.includes("duplicate domain")));assert.ok(errors.some(x=>x.includes("missing skill")));
 for(const p of ["../x","/x","a/../b","a\\b","a//b",""])assert.equal(safePath(p),false);
});
test("nested routes accumulate skills and unknown scope fails safe",()=>{
 const ids=plan(["android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt","gateway/index.js"]).skills.map(s=>s.id);
 for(const id of ["root-audit","ui-device","intelligence","runtime-security","validation"])assert.ok(ids.includes(id));
 assert.deepEqual(plan(["unmapped/new.file"]).unmatched,["unmapped/new.file"]);assert.throws(()=>plan(["../secret"]));
});
test("tree parser preserves spaces and excludes gitlinks",()=>{
 const entries=parseTree("100644 blob abcdef 32\ta file.kt\0"+"160000 commit abcdef -\tsubmodule\0");
 assert.deepEqual(entries,[{mode:"100644",type:"blob",sha:"abcdef",size:32,path:"a file.kt"}]);
 assert.throws(()=>parseTree("invalid\0"));
});
test("inventory reports candidates, ignores empty and vendor blobs",()=>{
 const entries=[{path:"a/A.kt",sha:"aa",size:40000},{path:"b/B.kt",sha:"aa",size:40000},{path:"vendor/B.kt",sha:"aa",size:40000},{path:"x.kt",sha:"bb",size:0},{path:"y.kt",sha:"bb",size:0}];
 const r=inventory(entries);assert.equal(r.trackedBlobs,5);assert.equal(r.largeSourceCandidates.length,2);assert.deepEqual(r.identicalSourceBlobCandidates,[["a/A.kt","b/B.kt"]]);
});
