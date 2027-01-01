#!/usr/bin/env node
"use strict";
// Aksara Shared Brain: one canonical contract, generated runtime copies.
//   node scripts/sync-aksara-brain.cjs          write copies
//   node scripts/sync-aksara-brain.cjs --check  fail if a copy is stale (CI)
// Deployed gateway and Android assets cannot read contracts/ at runtime, so they
// receive a generated, byte-identical artifact. Never edit the copies by hand.
const fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,"..");
const source=path.join(root,"contracts/aksara-brain.json");
const targets=[
 "gateway/netlify/functions/lib/aksara-brain.generated.json",
 "android-native/app/src/main/assets/aksara-brain.json",
].map(p=>path.join(root,p));
function load(){
 const raw=JSON.parse(fs.readFileSync(source,"utf8"));
 const fail=m=>{throw new Error("aksara-brain contract: "+m);};
 if(!Number.isInteger(raw.revision)||typeof raw.productIdentity!=="string")fail("revision/productIdentity missing");
 if(!Array.isArray(raw.core)||raw.core[0]?.text!==raw.productIdentity)fail("core[0] must equal productIdentity");
 if(!raw.core.some(s=>s.text.includes("AKSARA SHARED BRAIN V"+raw.revision)))fail("core must carry the current revision marker");
 const ids=new Set();
 for(const s of raw.knowledge){
  if(!/^[a-z0-9-]{3,48}$/.test(s.id)||ids.has(s.id)||!s.title||!s.gist||!s.domain||!s.text)fail("invalid or duplicate section "+s.id);
  ids.add(s.id);
 }
 // One leading overview keeps broad questions from collapsing into a single module.
 if(raw.knowledge[0]?.domain!=="overview")fail("the first knowledge section must be the product overview");
 // Historical implementation records must never re-enter inference prompts.
 const text=JSON.stringify(raw);
 const history=text.match(/REKONSILIASI|merged #\d+|\(merged|main selepas #\d+|#\d{3}(?!\d)|lulus \d+\/\d+/);
 if(history)fail("changelog or test-history text is not allowed: "+history[0]);
 return JSON.stringify(raw,null,1)+"\n";
}
// The gateway ranking of each fixture question. Android must reproduce it exactly (AksaraBrainTest).
const fixturePath=path.join(root,"contracts/aksara-brain-retrieval.json");
function retrievalFixture(){
 const {rank}=require(path.join(root,"gateway/netlify/functions/aksara-shared-brain.js"));
 const raw=JSON.parse(fs.readFileSync(fixturePath,"utf8"));
 for(const row of raw.cases)row.ranked=rank(row.question);
 return JSON.stringify(raw,null,1)+"\n";
}
const body=load();
if(process.argv.includes("--check")){
 const stale=[source,...targets].filter(t=>!fs.existsSync(t)||fs.readFileSync(t,"utf8")!==body);
 if(stale.length){console.error("Noncanonical Shared Brain source or copies:\n"+stale.map(t=>" - "+path.relative(root,t)).join("\n")+"\nRun: node scripts/sync-aksara-brain.cjs");process.exit(1);}
 const fixture=retrievalFixture();
 if(fs.readFileSync(fixturePath,"utf8")!==fixture){console.error("Stale retrieval fixture: "+path.relative(root,fixturePath)+"\nRun: node scripts/sync-aksara-brain.cjs");process.exit(1);}
 console.log("Shared Brain copies are in sync (revision "+JSON.parse(body).revision+").");
}else{
 // Canonicalize formatting too: CI and runtime copies must agree byte-for-byte.
 if(fs.readFileSync(source,"utf8")!==body)fs.writeFileSync(source,body);
 for(const t of targets){fs.mkdirSync(path.dirname(t),{recursive:true});fs.writeFileSync(t,body);console.log("wrote "+path.relative(root,t));}
 fs.writeFileSync(fixturePath,retrievalFixture());console.log("wrote "+path.relative(root,fixturePath));
}
