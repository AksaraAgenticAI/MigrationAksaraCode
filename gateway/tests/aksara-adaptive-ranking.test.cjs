"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {createRuntime}=require("../netlify/functions/aksara-native-runtime-v5");

// Behavioural ranking properties: evidence decides, no vendor priority, no permanent lock-in.
test("ranking has no vendor-name priority: unmeasured routes are neutral",()=>{
  const rt=createRuntime(),now=1_000_000;
  const a=rt.order(["sealion","gemini","groq"],"low",now,"","general",{modelSelection:true});
  assert.deepEqual([...a].sort(),["gemini","groq","sealion"]);
  // Rotating tie-break changes with time instead of always favouring one name.
  const firsts=new Set(Array.from({length:6},(_,i)=>rt.order(["sealion","gemini","groq"],"low",now+i,"","general",{modelSelection:true})[0]));
  assert.ok(firsts.size>1);
});

test("a single early winner does not starve unmeasured providers",()=>{
  const rt=createRuntime();let now=2_000_000;
  rt.observe("groq",true,400,200,now);
  const firsts=[];
  for(let i=0;i<16;i++)firsts.push(rt.order(["groq","sealion","crowllm"],"low",now+i)[0]);
  assert.ok(firsts.some(id=>id!=="groq"),"exploration must reach unmeasured routes on ordinary requests");
});

test("first-token latency, not answer length, ranks streaming providers",()=>{
  const rt=createRuntime(),now=3_000_000;
  // Long answer (20 s total) but fast first token vs short answer with slow first token.
  rt.observe("long_writer",true,20000,200,now,0,{effort:"low",task:"general",firstTokenMs:300});
  rt.observe("slow_start",true,6000,200,now,0,{effort:"low",task:"general",firstTokenMs:5000});
  assert.equal(rt.order(["slow_start","long_writer"],"low",now+1,"","general",{modelSelection:true})[0],"long_writer");
});

test("failures cool a provider down by status class without stacking past the hint",()=>{
  const rt=createRuntime(),now=4_000_000;
  rt.observe("p429",false,100,429,now,0);
  rt.observe("p500",false,100,500,now,0);
  assert.equal(rt.get("p429",now).until-now,60000);
  assert.equal(rt.get("p500",now).until-now,15000);
  assert.deepEqual(rt.order(["p429","p500","fresh"],"low",now+1),["fresh"]);
  assert.ok(rt.order(["p500"],"low",now+15001).includes("p500"),"cooldown expires; no permanent exclusion");
  rt.observe("p500",true,500,200,now+20000);
  assert.equal(rt.get("p500",now+20000).until,0,"a real success clears the cooldown");
});

test("a typed-action handoff earns ranking evidence for the provider that produced it",()=>{
  const src=fs.readFileSync(path.join(__dirname,"../netlify/functions/aksara-native-chat.js"),"utf8");
  assert.match(src,/if\(intentDecision&&!unifiedAnswer&&!control\.signal\.aborted&&r\.purpose==="chat"\)\s*Runtime\.observe\(provider,true/);
});

test("one refused question does not close a provider to everybody; a repeated refusal does",()=>{
  const rt=createRuntime(),now=5_000_000;
  rt.observe("p",false,100,400,now,15);
  assert.equal(rt.get("p",now).until-now,15000);
  rt.observe("p",true,500,200,now+20000);
  rt.observe("p",false,100,400,now+30000,15);
  assert.equal(rt.get("p",now+30000).until-now-30000,15000,"an answer in between clears the suspicion");
  rt.observe("p",false,100,400,now+50000,15);
  assert.equal(rt.get("p",now+50000).until-now-50000,300000);
  rt.observe("key",false,100,401,now,0);
  assert.equal(rt.get("key",now).until-now,300000);
});
