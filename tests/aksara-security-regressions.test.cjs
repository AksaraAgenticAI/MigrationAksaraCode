"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");

test("A-02 provider credentials never enter the interactive Cortex shell",()=>{
 const vm=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewViewModel.kt");
 assert.doesNotMatch(vm,/credential\(\)\?\.applyTo\(shellEnv\)/);
 assert.match(vm,/never enter the interactive shell/);
 for(const name of ["OPENROUTER_API_KEY","OPENAI_API_KEY","ANTHROPIC_API_KEY","GOOGLE_GENERATIVE_AI_API_KEY","MISTRAL_API_KEY","AKSARA_NATIVE_PROVIDER_ENV"])
  assert.ok(vm.includes('"'+name+'"'),name);
 assert.match(vm,/forEach\(shellEnv::remove\)/);
 const profiles=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexProfiles.kt");
 assert.doesNotMatch(profiles,/Programs in that shell can access/);
});

test("A-06 synthetic probe and benchmark require a verified installation",()=>{
 const chat=read("gateway/netlify/functions/aksara-native-chat.js");
 assert.match(chat,/manualProbeAllowed\(Credentials\.env\(\)\)&&verified/);
 assert.match(chat,/purpose==="benchmark"&&!who\.installation/);
 const health=read("gateway/netlify/functions/lib/native-health.js");
 assert.match(health,/AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE==="true"/);
 assert.doesNotMatch(health,/AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE!=="false"/);
 assert.match(chat,/const forceProbe=false/);
 assert.match(chat,/throttle\(healthIdentity\.key,"health"\)/);
 assert.match(chat,/providerCatalog:verified\?providerCatalog:\[\]/);
 assert.match(health,/freshProbeRows\(now\)\.find\(row=>row\.id===target\)/);
});

test("removed Explore workspaces are not advertised by Brain or readers",()=>{
 const brain=read("contracts/aksara-brain.json");
 for(const id of ["explore-video","explore-office","explore-learning","explore-world"])
  assert.ok(!brain.includes('"id": "'+id+'"'),id);
 const readers=JSON.parse(read("gateway/netlify/functions/lib/explore-readers.json"));
 for(const id of ["video","office","learning","world"])assert.equal(readers[id],undefined,id);
 assert.equal(Object.keys(readers).length,22);
});
