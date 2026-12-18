"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const M=require("../netlify/functions/aksara-adaptive-mesh");
const R=require("../netlify/functions/aksara-native-model-registry-v5");
const Router=require("../netlify/functions/aksara-native-provider-router");
test("NaraRouter fixed free catalogue and capability selection",()=>{
 assert.deepEqual(M.NARA_MODELS,["mistral-medium-free","glm-5.3-flash-free","muse-ember-1.1-free","subq-savant-1.4"]);
 assert.ok(!M.CHAT_PROVIDERS.includes("kilo"));assert.ok(!M.CHAT_PROVIDERS.includes("ai_horde"));
 assert.ok(M.NARA_MODELS.includes(R.selectNaraModel("high")));
 assert.equal(new Set(Array.from({length:4},(_,i)=>R.selectNaraModel("high",true,false,false,1000+i))).size,4);
 assert.equal(R.selectNaraModel("low",false,true),"mistral-medium-free");
 assert.equal(R.selectNaraModel("low",false,false,true),"glm-5.3-flash-free");
});
test("NaraRouter follows the shared fallback policy and requires only its server key",()=>{
 const keys=["AKSARA_FREE_FALLBACKS","NARA_API_KEY"],old=keys.map(k=>process.env[k]);
 try{process.env.AKSARA_FREE_FALLBACKS="true";delete process.env.NARA_API_KEY;
 assert.ok(!Router.configured().some(p=>p.id==="nararouter"));process.env.NARA_API_KEY="fixture";
 const p=Router.configured().find(p=>p.id==="nararouter");assert.equal(p.url,"https://router.bynara.id/v1/chat/completions");assert.equal(p.key,"NARA_API_KEY");assert.equal(p.allow,null);
 const Potential=require("../netlify/functions/aksara-native-provider-potential");
 assert.equal(Potential.imageProvider("nararouter",{}),false);
 assert.equal(Potential.imageProvider("nararouter",{AKSARA_FREE_FALLBACKS:"true",NARA_API_KEY:"fixture"}),true);
 process.env.AKSARA_FREE_FALLBACKS="false";assert.ok(!Router.configured().some(p=>p.id==="nararouter"));
 }finally{keys.forEach((k,i)=>{if(old[i]===undefined)delete process.env[k];else process.env[k]=old[i];});}
});


test("native chat owns provider statistics while adapter observes real Nara model attempts",async()=>{
 const Runtime=require("../netlify/functions/aksara-native-runtime-v5").sharedRuntime;
 const keys=["AKSARA_FREE_FALLBACKS","NARA_API_KEY"],old=keys.map(k=>process.env[k]),original=global.fetch;
 try{
  process.env.AKSARA_FREE_FALLBACKS="true";process.env.NARA_API_KEY="fixture";
  const before={...Runtime.get("nararouter")};let model="";
  global.fetch=async(url,opts)=>{assert.equal(url,"https://router.bynara.id/v1/chat/completions");model=JSON.parse(opts.body).model;return Response.json({model,choices:[{message:{content:"OK"},finish_reason:"stop"}]});};
  const options={system:"Fixture",history:[],question:"Fixture",only:["nararouter"],maxTokens:512,reasoningLevel:"low",observeRuntime:false};
  const probe=await Router.complete({...options,synthetic:true});assert.equal(probe.reply,"OK");assert.equal(probe.modelReported,true);
  assert.equal(Runtime.get("nararouter:"+model).ok,0);
  const answer=await Router.complete(options);assert.equal(answer.reply,"OK");assert.equal(answer.modelReported,true);assert.equal(Runtime.get("nararouter:"+model).ok,1);assert.deepEqual(Runtime.get("nararouter"),before);
  global.fetch=async()=>Response.json({choices:[{message:{content:"OK"},finish_reason:"stop"}]});
  const unnamed=await Router.complete({...options,synthetic:true});
  assert.equal(unnamed.reply,"OK");assert.equal(unnamed.modelReported,false);
  const counts=new Map(M.NARA_MODELS.map(id=>[id,Runtime.get("nararouter:"+id).fail]));
  global.fetch=async(url,opts)=>{model=JSON.parse(opts.body).model;return new Response("unavailable",{status:503,headers:{"retry-after":"15"}});};
  const failed=await Router.complete(options);assert.equal(failed.attempts[0].provider,"nararouter");
  const row=Runtime.get("nararouter:"+model);assert.equal(row.fail,counts.get(model)+1);assert.ok(row.until>Date.now());
  assert.deepEqual(Runtime.get("nararouter"),before);
 }finally{global.fetch=original;keys.forEach((k,i)=>{if(old[i]===undefined)delete process.env[k];else process.env[k]=old[i];});}
});


test("All registered Nara aliases request SSE, and only an explicit unsupported-stream rejection permits same-alias buffering",async()=>{
 const Credentials=require("../netlify/functions/lib/adaptive-credentials"),original=global.fetch;
 const runtime=require("../netlify/functions/aksara-native-runtime-v5").sharedRuntime;
 const event={body:JSON.stringify({adaptiveCredentials:{nararouter:{key:"synthetic-nara-stream-key",revision:"12345678-1234-1234-1234-123456789abc",accountId:""}}})};
 try{for(const model of M.NARA_MODELS){await Credentials.run(event,async()=>{
  for(const id of M.NARA_MODELS.filter(id=>id!==model))runtime.observe("nararouter:"+id,false,1,429);
  const sent=[],deltas=[];
  global.fetch=async(_,opts)=>{const body=JSON.parse(opts.body);sent.push(body);assert.equal(body.model,model);assert.equal(body.stream,true);
   const frame=(content,finish_reason)=>"data: "+JSON.stringify({model,choices:[{index:0,delta:{content},finish_reason}]})+"\n\n";
   return new Response(frame("Hello",null)+frame("","stop")+"data: [DONE]\n\n",{headers:{"content-type":"text/event-stream"}});
  };
  const options={system:"Fixture",history:[],question:"Fixture",only:["nararouter"],maxTokens:512,deadline:Date.now()+10000,onDelta:x=>deltas.push(x)};
  const answer=await Router.complete(options);assert.equal(answer.reply,"Hello");assert.equal(deltas.join(""),"Hello");assert.equal(sent.length,1);
  assert.equal(require("../netlify/functions/aksara-native-provider-potential").evidence("nararouter","streaming",true,Date.now(),model).verified,true);
  sent.length=0;global.fetch=async(_,opts)=>{const body=JSON.parse(opts.body);sent.push(body);assert.equal(body.model,model);return body.stream?Response.json({error:{message:"streaming not supported"}},{status:400}):Response.json({model,choices:[{message:{content:"Buffered"},finish_reason:"stop"}]});};
  const buffered=await Router.complete(options);assert.equal(buffered.reply,"Buffered");assert.equal(sent.length,2);assert.equal(sent[0].stream,true);assert.equal(sent[1].stream,undefined);
  return {statusCode:200,body:"{}"};
 });}}finally{global.fetch=original;}
});


test("Nara model refusal does not open provider-wide cooldown, and a different alias may answer",async()=>{
 const Credentials=require("../netlify/functions/lib/adaptive-credentials"),original=global.fetch;
 const runtime=require("../netlify/functions/aksara-native-runtime-v5").sharedRuntime;
 const event={body:JSON.stringify({adaptiveCredentials:{nararouter:{key:"synthetic-nara-model-key",revision:"12345678-1234-1234-1234-123456789abc",accountId:""}}})};
 try{await Credentials.run(event,async()=>{
  const sent=[];global.fetch=async(_,opts)=>{const body=JSON.parse(opts.body);sent.push(body.model);return sent.length===1?Response.json({error:{message:"model not found"}},{status:404}):Response.json({model:body.model,choices:[{message:{content:"Recovered"},finish_reason:"stop"}]});};
  const answer=await Router.complete({system:"Fixture",history:[],question:"Fixture",only:["nararouter"],deadline:Date.now()+10000});
  assert.equal(answer.reply,"Recovered");assert.equal(sent.length,2);assert.notEqual(sent[0],sent[1]);assert.equal(runtime.get("nararouter").until,0);assert.ok(runtime.get("nararouter:"+sent[0]).until>Date.now());
  return {statusCode:200,body:"{}"};
 });}finally{global.fetch=original;}
});
