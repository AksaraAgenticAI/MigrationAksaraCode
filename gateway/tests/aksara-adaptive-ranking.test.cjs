"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const {createRuntime}=require("../netlify/functions/aksara-native-runtime-v5");

// Behavioural ranking properties: evidence decides, no vendor priority, no permanent lock-in.
test("ranking has no vendor-name priority: unmeasured routes are neutral",()=>{
  const rt=createRuntime(),now=1_000_000;
  const a=rt.order(["sealion","gemini","groq"],"low",now);
  assert.deepEqual([...a].sort(),["gemini","groq","sealion"]);
  // Rotating tie-break changes with time instead of always favouring one name.
  const firsts=new Set(Array.from({length:6},(_,i)=>rt.order(["sealion","gemini","groq"],"low",now+i)[0]));
  assert.ok(firsts.size>1);
});

test("a single early winner does not starve unmeasured providers",()=>{
  const rt=createRuntime();let now=2_000_000;
  rt.observe("groq",true,400,200,now);
  const firsts=[];
  for(let i=0;i<16;i++)firsts.push(rt.order(["groq","sealion","crowllm"],"low",now+i)[0]);
  assert.ok(firsts.some(id=>id!=="groq"),"exploration must reach unmeasured routes on ordinary requests");
});

// Assumed waits for the simulation, not measurements of these providers.
function answered(waits,questions,{restartEvery=0,remember=false,quality={}}={}){
  const {readMemory}=require("../netlify/functions/aksara-native-runtime-v5"),real=Date.now,ids=Object.keys(waits),served=[];
  let now=1_800_000_000_000,runtime=createRuntime(),memory=[];Date.now=()=>now;
  try{
    for(let i=0;i<questions;i++){
      now+=60_007;
      if(restartEvery&&i%restartEvery===0)runtime=createRuntime();
      const kept=remember?memory:Object.entries(quality).map(([provider,value])=>({provider,quality:value}));
      const routes=runtime.turn(ids,readMemory(kept.map(row=>({...row,...(quality[row.provider]?{quality:quality[row.provider]}:{})})),ids,now));
      const id=routes.order(ids,"low")[0];
      routes.asked(id);now+=waits[id];
      routes.observe(id,true,waits[id],200,now,0,{effort:"low",task:"general",model:id,firstTokenMs:waits[id]});
      memory=routes.snapshot(ids);served.push(id);
    }
  }finally{Date.now=real;}
  return served;
}
const count=(served,id)=>served.filter(x=>x===id).length;

test("every provider is measured once before anybody leads",()=>{
  const served=answered({groq:400,gemini:1200,openrouter:1500},30);
  assert.equal(new Set(served.slice(0,3)).size,3);
  for(const id of ["groq","gemini","openrouter"])assert.ok(count(served,id)>=6,"routes about as good share the work: "+served.join(" "));
});

test("a clearly better provider still wins and no turn is given for its own sake",()=>{
  const served=answered({groq:400,gemini:9000},40);
  assert.ok(count(served,"groq")>=38,served.join(" "));
});

test("what the owner thinks of the answers outweighs a small lead in speed",()=>{
  const served=answered({groq:400,gemini:1200},40,{quality:{groq:.5}});
  assert.ok(count(served,"gemini")>=38,served.join(" "));
});

test("measurements survive an instance that starts again only when the app brings them back",()=>{
  const waits={groq:400,gemini:9000};
  assert.ok(count(answered(waits,40,{restartEvery:2}),"gemini")>=10,"a forgetful instance measures the slow one again and again");
  assert.ok(count(answered(waits,40,{restartEvery:2,remember:true}),"gemini")<=2);
});

test("a remembered pause holds, and what one caller claims never reaches another",()=>{
  const {readMemory}=require("../netlify/functions/aksara-native-runtime-v5"),runtime=createRuntime(),ids=["groq","gemini"];
  const mine=runtime.turn(ids,readMemory([{provider:"groq",ok:0,fail:9,ms:0,age:1000,wait:600000}],ids));
  assert.deepEqual(mine.order(ids,"low"),["gemini"]);
  assert.deepEqual(runtime.turn(ids).order(ids,"low").sort(),["gemini","groq"]);
  assert.deepEqual(runtime.diagnostics(),[]);
  // A newer measurement of this instance is believed over an older memory.
  runtime.observe("groq",true,300,200);
  assert.ok(runtime.turn(ids,readMemory([{provider:"groq",fail:9,age:60000,wait:600000}],ids)).order(ids,"low").includes("groq"));
});

test("malformed memory is ignored and numbers are bounded",()=>{
  const {readMemory}=require("../netlify/functions/aksara-native-runtime-v5"),ids=["groq"];
  for(const bad of [null,"x",{},[null],[{provider:"secret"}],Array(33).fill({provider:"groq"})])assert.deepEqual(readMemory(bad,ids),[]);
  const [row]=readMemory([{provider:"groq",ok:1e9,fail:-3,ms:"fast",age:5,wait:1e12,quality:7,note:"private"}],ids,10_000_000);
  assert.deepEqual(row,{provider:"groq",ok:40,fail:0,ms:0,firstMs:undefined,refused:false,at:9_999_995,asked:0,until:13_600_000});
});

test("first-token latency, not answer length, ranks streaming providers",()=>{
  const rt=createRuntime(),now=3_000_000;
  // Long answer (20 s total) but fast first token vs short answer with slow first token.
  rt.observe("long_writer",true,20000,200,now,0,{effort:"low",task:"general",firstTokenMs:300});
  rt.observe("slow_start",true,6000,200,now,0,{effort:"low",task:"general",firstTokenMs:5000});
  assert.equal(rt.order(["slow_start","long_writer"],"low",now+1)[0],"long_writer");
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
  assert.match(src,/if\(intentDecision&&!unifiedAnswer&&!control\.signal\.aborted&&r\.purpose==="chat"\)\s*routes\.observe\(provider,true/);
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
