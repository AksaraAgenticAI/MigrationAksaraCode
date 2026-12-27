"use strict";
// ILMU AI: the paid main provider of the owner's trial. Every response here is a fixture; nothing reaches the network.
const test=require("node:test"),assert=require("node:assert/strict");
const Ilmu=require("../netlify/functions/lib/aksara-ilmu");
const Credentials=require("../netlify/functions/lib/adaptive-credentials");
const Router=require("../netlify/functions/aksara-native-provider-router");
const Intent=require("../netlify/functions/aksara-native-intent");
const Main=require("../netlify/functions/aksara-native-chat");

const KEY="fixture-ilmu-api-key-0001",TOKEN="fixture-owner-token-shared-by-three-phones";
const API="https://api.ilmu.ai/v1/chat/completions",GROQ="https://api.groq.com/openai/v1/chat/completions";
const ENV={ILMU_API_KEY:KEY,ILMU_OWNER_TOKEN:TOKEN,AKSARA_FREE_FALLBACKS:"true",GROQ_API_KEY:"fixture-groq",GROQ_FREE_CONFIRMED:"true",
 ILMU_MONTHLY_LIMIT_MYR:undefined,ILMU_MAX_CONCURRENT:undefined,AKSARA_UNIFIED_INTENT_ENABLED:undefined,AKSARA_DISABLE_AI:undefined,
 AKSARA_DISABLE_TOOLS:undefined,AKSARA_V5_GLOBAL_GUARD:undefined,AKSARA_IMAGE_FALLBACK_ENABLED:undefined,GEMINI_API_KEY:undefined};
/** The compare-and-swap store that Netlify provides, in memory. */
function memoryStore(){
 const rows=new Map();let tag=0;
 return {rows,
  async getWithMetadata(key){const row=rows.get(key);return row?{data:structuredClone(row.data),etag:row.etag}:null;},
  async setJSON(key,data,{onlyIfMatch,onlyIfNew}={}){
   await new Promise(setImmediate);
   const row=rows.get(key);
   if(onlyIfNew&&row||onlyIfMatch&&row?.etag!==onlyIfMatch)return {modified:false};
   rows.set(key,{data:structuredClone(data),etag:"e"+(++tag)});return {modified:true};
  }};
}
const only=store=>[...store.rows.values()][0].data;
async function using({env={},fetch:fetchFn},block){
 const all={...ENV,...env},old=Object.fromEntries(Object.keys(all).map(k=>[k,process.env[k]])),originalFetch=global.fetch,originalStore=Ilmu.ledger.store,store=memoryStore();
 const set=values=>{for(const [k,v] of Object.entries(values))if(v===undefined)delete process.env[k];else process.env[k]=v;};
 set(all);global.fetch=fetchFn;Ilmu.ledger.store=()=>store;
 try{return await block(store);}finally{set(old);global.fetch=originalFetch;Ilmu.ledger.store=originalStore;}
}
const revision=n=>"00000000-0000-4000-8000-"+String(n).padStart(12,"0");
let device=0;
function body(more={},token=TOKEN,plan={}){
 const n=++device;
 return JSON.stringify({nativeProtocol:1,question:"Terangkan lubang hitam",history:[],...more,
  ...(token?{adaptiveCredentials:{ilmu:{key:token,revision:revision(n)}}}:{}),
  nativePlan:{purpose:"chat",task:"general",effort:"low",format:"default",providers:["groq","ilmu"],...plan}});
}
const post=(json,more={})=>Main.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"10.9."+(device>>8)+"."+(device&255)},body:json,...more})
 .then(r=>({status:r.statusCode,text:r.body,...JSON.parse(r.body)}));
const usage={prompt_tokens:1000,completion_tokens:100,total_tokens:1100,prompt_tokens_details:{cached_tokens:400}};
const reply=(model,content="Jawapan ILMU",more={})=>Response.json({model,usage,choices:[{index:0,message:{content},finish_reason:"stop"}],...more});
const sse=(frames,done=true)=>new Response(frames.map(f=>"data: "+JSON.stringify(f)+"\n\n").join("")+(done?"data: [DONE]\n\n":""),{headers:{"content-type":"text/event-stream"}});
const chunk=(model,delta,finish_reason=null)=>({model,choices:[{index:0,delta,finish_reason}],...(finish_reason?{usage}:{})});
const refused=(status,code,headers={})=>Response.json({error:{message:"refused",code}},{status,headers:{"x-ilmu-error-code":code,...headers}});

test("only the shared owner token admits ILMU, and a weak or missing server token admits nobody",()=>{
 assert.equal(Ilmu.ownerToken(TOKEN,{ILMU_OWNER_TOKEN:TOKEN}),true);
 for(const [token,expected] of [[TOKEN+"x",TOKEN],["",TOKEN],[undefined,TOKEN],["short","short"],["",""],[TOKEN,undefined]])
  assert.equal(Ilmu.ownerToken(token,{ILMU_OWNER_TOKEN:expected}),false);
});

test("an owner request asks ILMU first with the documented private request, and the key never comes back",async()=>{
 const sent=[];
 await using({fetch:async(url,options)=>{
  sent.push({url,options});const model=JSON.parse(options.body).model;
  // Even a provider that echoes the key cannot pass it on.
  return reply(model,"Jawapan "+KEY+" "+TOKEN);
 }},async store=>{
  const out=await post(body());
  assert.equal(out.status,200,out.text);assert.equal(out.provider,"ilmu");assert.equal(out.model,Ilmu.FAST);
  assert.deepEqual(sent.map(x=>x.url),[API]);
  const {headers}=sent[0].options,request=JSON.parse(sent[0].options.body);
  assert.equal(headers.Authorization,"Bearer "+KEY);assert.equal(headers["X-ILMU-No-Capture"],"true");
  assert.ok(request.max_tokens<=32768);assert.equal(request.reasoning_effort,undefined);
  assert.ok(!sent[0].options.body.includes(TOKEN),"the owner token stays on Aksara's own gateway");
  assert.ok(!out.text.includes(KEY)&&!out.text.includes(TOKEN));
  // 600 new and 400 cached input tokens and 100 output tokens of the fast model.
  assert.deepEqual(only(store),{spent:600*.2+400*.02+100*1.2,held:{}});
 });
});

test("a request without the token, or with a wrong one, keeps the free providers and cannot spend",async()=>{
 const urls=[];
 await using({fetch:async(url,options)=>{urls.push(url);return reply(JSON.parse(options.body).model,"Jawapan percuma");}},async store=>{
  for(const token of ["","another-token-that-is-long-enough-000000"]){
   const out=await post(body({},token));
   assert.equal(out.status,200,out.text);assert.equal(out.provider,"groq");
  }
  assert.ok(urls.length===2&&urls.every(url=>url===GROQ));assert.equal(store.rows.size,0);
 });
});

test("thinking depth selects the model by its documented abilities",async()=>{
 const sent=[];
 await using({fetch:async(url,options)=>{sent.push(JSON.parse(options.body));return reply(sent.at(-1).model);}},async()=>{
  for(const effort of ["low","high"])await Credentials.run({body:body(),headers:{}},async()=>{
   await Router.complete({system:"s",history:[],question:"q",maxTokens:1000,only:["ilmu"],reasoningLevel:effort,attachIdentity:false});return {body:"{}"};
  });
  assert.deepEqual(sent.map(b=>[b.model,b.reasoning_effort,b.max_tokens]),[[Ilmu.FAST,undefined,1000],[Ilmu.REASONING,"high",8192]]);
 });
});

test("streaming answers arrive in parts, end once, and record the reported cost",async()=>{
 await using({fetch:async(url,options)=>{
  const {model,stream}=JSON.parse(options.body);assert.equal(stream,true);
  return sse([chunk(model,{role:"assistant",reasoning_content:"tersembunyi"}),chunk(model,{content:"Hai "}),chunk(model,{content:"dunia"},"stop")]);
 }},async store=>{
  const parts=[],out=await post(body(),{onDelta:t=>parts.push(t),streamDeadline:Date.now()+40000});
  assert.equal(out.reply,"Hai dunia");assert.equal(parts.join(""),"Hai dunia");assert.equal(out.provider,"ilmu");
  assert.ok(only(store).spent>0);assert.deepEqual(only(store).held,{});
 });
});

const chatting={equalProviderPool:true,nativeIntentRouting:true,contextFallback:true,allowedNativeHandoffActions:["studio.generate","linux.probe"]};
test("structured tool calls keep their ids, and unusable arguments run nothing",async()=>{
 const name=Intent.unifiedDeclaration().name;let args='{"action":"studio.generate","prompt":"A cat"}',urls=[],offered=0;
 await using({fetch:async(url,options)=>{
  urls.push(url);const request=JSON.parse(options.body);
  if(!request.tools)return reply(request.model,"Jawapan biasa");
  offered++;assert.equal(request.tool_choice,"auto");
  const half=Math.floor(args.length/2);
  return sse([chunk(request.model,{tool_calls:[{index:0,id:"call-ilmu-1",type:"function",function:{name,arguments:args.slice(0,half)}}]}),
   chunk(request.model,{tool_calls:[{index:0,function:{arguments:args.slice(half)}}]}),chunk(request.model,{},"tool_calls")]);
 }},async()=>{
  const ask=()=>post(body(chatting,TOKEN,{equalProviderPool:true,contextFallback:true}),{onDelta(){},streamDeadline:Date.now()+45000});
  const good=await ask();
  assert.equal(good.status,200,good.text);assert.equal(good.nativeAction?.action,"studio.generate",good.text);
  assert.ok(good.text.includes("call-ilmu-1"));assert.deepEqual(urls,[API]);
  args='{"action":"studio.generate","prompt":""}';offered=0;
  const bad=await ask();
  assert.equal(bad.status,200,bad.text);assert.equal(bad.nativeAction,undefined);assert.equal(bad.nativeCalls,undefined);assert.equal(bad.reply,"Jawapan biasa");
  assert.equal(offered,1,"the tool is not offered again after a broken proposal");
 });
});

test("a refusal before the answer falls back once; an interrupted answer is never repeated or doubled",async()=>{
 for(const [response,label] of [[()=>refused(402,"billing.no_allocation"),"balance"],[()=>refused(429,"billing.token_quota_exhausted"),"quota"],
  [()=>refused(429,"rate_limit.exceeded",{"retry-after":"7"}),"rate"],[()=>refused(401,"auth.invalid_key"),"auth"],[()=>refused(503,"upstream.unavailable"),"outage"]]){
  const urls=[];
  await using({fetch:async(url,options)=>{urls.push(url);return url===API?response():reply(JSON.parse(options.body).model,"Jawapan percuma");}},async store=>{
   const out=await post(body());
   assert.equal(out.provider,"groq",label+": "+out.text);assert.deepEqual(urls,[API,GROQ],label);
   assert.deepEqual(only(store),{spent:0,held:{}},label+": a refused request costs nothing");
  });
 }
 const urls=[],parts=[];
 await using({fetch:async(url,options)=>{
  urls.push(url);const {model}=JSON.parse(options.body);
  return sse([chunk(model,{content:"Separuh"}),{error:{message:"model unavailable",ilmu_status:503}}]);
 }},async store=>{
  const out=await post(body(),{onDelta:t=>parts.push(t),streamDeadline:Date.now()+40000});
  assert.equal(out.code,"STREAM_INTERRUPTED");assert.deepEqual(urls,[API]);assert.equal(parts.join(""),"Separuh");
  assert.ok(only(store).spent>0,"an interrupted answer may have been charged");
 });
});

test("spent credit rests ILMU without repeated requests, and it leads again by itself once the credit is back",async t=>{
 // One phone: the same credential revision each time, and the route memory the app keeps between requests.
 const phone=revision(900);
 for(const [response,rest,label] of [[()=>refused(402,"billing.no_allocation"),15*60000,"no credit"],[()=>refused(429,"billing.token_quota_exhausted"),15*60000,"used-up quota"],
  [()=>refused(429,"rate_limit.exceeded",{"retry-after":"60"}),60000,"rate limit"],[()=>refused(503,"upstream.unavailable"),15000,"outage"]]){
  t.mock.timers.enable({apis:["Date"],now:Date.now()+3600000});
  let working=false,urls=[],memory=[],kept=0;
  await using({fetch:async(url,options)=>{urls.push(url);return url===API&&!working?response():reply(JSON.parse(options.body).model);}},async()=>{
   const ask=async()=>{
    // The app sends how long ago each number was observed and what is left of a wait, as GatewayRouteMemory does.
    const since=Date.now()-kept,aged=memory.map(({wait,...row})=>({...row,...(row.age>=0?{age:row.age+since}:{}),...(row.askedAge>=0?{askedAge:row.askedAge+since}:{}),...(wait>since?{wait:wait-since}:{})}));
    urls=[];const json=JSON.parse(body({adaptiveRouteMemory:aged}));json.adaptiveCredentials.ilmu.revision=phone;
    const out=await post(JSON.stringify(json));assert.ok(out.routing.memory.length,label);memory=out.routing.memory;kept=Date.now();return out.provider;
   };
   assert.equal(await ask(),"groq",label);assert.deepEqual(urls,[API,GROQ],label);
   for(let i=0;i<3;i++){t.mock.timers.tick(1000);assert.equal(await ask(),"groq",label);assert.deepEqual(urls,[GROQ],label+": not asked while it rests");}
   working=true;t.mock.timers.tick(rest);
   assert.equal(await ask(),"ilmu",label+": main again without any action");assert.deepEqual(urls,[API],label);
  });
  t.mock.timers.reset();
 }
});

test("the single question that Cortex and selected text send falls back the same way, once",async()=>{
 // The shape of OneQuestion.payload in the app: no history, no context sharing, no web, no stream.
 const single=()=>body({nativeSynthesis:true,contextFallback:false,webSearchEnabled:false});
 for(const [response,expected] of [[()=>reply(Ilmu.FAST),"ilmu"],[()=>refused(402,"billing.no_allocation"),"groq"],[()=>refused(429,"rate_limit.exceeded"),"groq"],
  [()=>refused(503,"upstream.unavailable"),"groq"],[()=>{throw Error("connect refused");},"groq"]]){
  const urls=[];
  await using({fetch:async(url,options)=>{urls.push(url);return url===API?response():reply(JSON.parse(options.body).model);}},async()=>{
   const out=await post(single());assert.equal(out.provider,expected,out.text);
   assert.deepEqual(urls,expected==="ilmu"?[API]:[API,GROQ]);
  });
 }
});

// What the app sends for an ordinary chat question: history, the memory shared with it, tools, a stream and the open pool.
const app={...chatting,webSearchEnabled:false,memoryNotes:"Nama kucing aku Tompok",memoryEnabled:true,
 history:[{role:"user",content:"Kucing aku sakit"},{role:"assistant",content:"Semoga cepat sembuh"}],question:"Apa patut aku buat?"};
const wide={equalProviderPool:true,contextFallback:true};
/** The cold start of another gateway instance: it knows nothing except what the phone tells it. */
const cold=more=>body({...more},TOKEN,wide);
test("a streamed chat question of the app goes on with its history, identity and tools, and shows one answer",async()=>{
 const ask=async(json,answer,env={})=>{
  const sent=[],parts=[];let out,store;
  await using({env,fetch:async(url,options)=>{
   const request=JSON.parse(options.body);sent.push({url,request});
   return url===API?answer():sse([chunk(request.model,{content:"Bawa "}),chunk(request.model,{content:"ke klinik."},"stop")]);
  }},async s=>{store=s;if(env.ledger)Ilmu.ledger.store=()=>{throw Error("offline");};out=await post(json,{onDelta:t=>parts.push(t),streamDeadline:Date.now()+45000});});
  return {sent,parts,out,store};
 };
 const never=()=>{throw Error("ILMU must not be asked");};
 // The experience before ILMU: the same question where ILMU does not exist at all.
 const before=await ask(body(app,"",wide),never,{ILMU_API_KEY:undefined,ILMU_OWNER_TOKEN:undefined});
 const same=(run,label,asked)=>{
  assert.deepEqual(run.sent.map(x=>x.url),[...Array(asked).fill(API),GROQ],label);
  assert.equal(run.out.provider,"groq",label);assert.equal(run.out.reply,"Bawa ke klinik.",label);assert.equal(run.parts.join(""),"Bawa ke klinik.",label);
  const clean=x=>JSON.stringify(x.request).replace(/\d{1,2}[:.]\d{2}(?:[:.]\d{2})?/g,"");
  assert.equal(clean(run.sent.at(-1)),clean(before.sent[0]),label+": the free provider receives exactly what it received before ILMU");
 };
 same(before,"before ILMU",0);
 const request=JSON.stringify(before.sent[0].request);
 for(const part of ["Tompok","Kucing aku sakit","Semoga cepat sembuh","Aksara"])assert.ok(request.includes(part),part);
 assert.ok(before.sent[0].request.tools?.length);
 same(await ask(body(app,"",wide),never),"no token",0);
 same(await ask(body(app,"another-token-that-is-long-enough-000000",wide),never),"wrong token",0);
 same(await ask(body(app,TOKEN,wide),never,{ledger:"offline"}),"no ledger",0);
 same(await ask(body(app,TOKEN,wide),never,{ILMU_MONTHLY_LIMIT_MYR:"0"}),"own monthly limit reached",0);
 for(const [response,label] of [[()=>refused(402,"billing.no_allocation"),"no credit"],[()=>refused(429,"billing.token_quota_exhausted"),"used-up quota"],[()=>refused(429,"rate_limit.exceeded"),"rate limit"]]){
  const run=await ask(body(app,TOKEN,wide),response);same(run,label,1);
  // Another instance of the gateway, told by the phone that ILMU rests, does not ask it.
  same(await ask(cold({...app,adaptiveRouteMemory:run.out.routing.memory}),never),label+", cold gateway",0);
 }
 const single={nativeSynthesis:true,contextFallback:false,webSearchEnabled:false};
 const first=await ask(body(single),()=>refused(402,"billing.no_allocation"));
 assert.equal(first.out.provider,"groq");
 const second=await ask(body({...single,adaptiveRouteMemory:first.out.routing.memory}),never);
 assert.deepEqual(second.sent.map(x=>x.url),[GROQ],"the Cortex question on a cold gateway");
});

test("a request that costs more than was held is recorded in full, and nothing is sent after the limit",async()=>{
 const urls=[],dear={prompt_tokens:4000000,completion_tokens:1000,total_tokens:4001000};
 await using({env:{ILMU_MONTHLY_LIMIT_MYR:"0.5"},fetch:async(url,options)=>{
  urls.push(url);const {model}=JSON.parse(options.body);return url===API?reply(model,"Jawapan ILMU",{usage:dear}):reply(model);
 }},async store=>{
  assert.equal((await post(body())).provider,"ilmu");
  assert.equal(only(store).spent,4000000*.2+1000*1.2,"RM0.80 is recorded although less was held");
  for(let i=0;i<3;i++)assert.equal((await post(body())).provider,"groq");
  assert.equal(urls.filter(url=>url===API).length,1);
 });
 // Room for one reservation only: of three questions at the same moment, one is sent.
 urls.length=0;let held=0;
 await using({fetch:async(url,options)=>{urls.push(url);return reply(JSON.parse(options.body).model);}},async store=>{
  const reserve=store.setJSON;store.setJSON=(key,row,...more)=>{held=Math.max(held,...Object.values(row.held).map(x=>x.amount),0);return reserve(key,row,...more);};
  await post(body());
 });
 urls.length=0;
 await using({env:{ILMU_MONTHLY_LIMIT_MYR:String(held*1.5/1e6)},fetch:async(url,options)=>{urls.push(url);await new Promise(r=>setTimeout(r,40));return reply(JSON.parse(options.body).model);}},async()=>{
  const out=await Promise.all([1,2,3].map(()=>post(body())));
  assert.deepEqual(out.map(o=>o.provider).sort(),["groq","groq","ilmu"]);assert.equal(urls.filter(url=>url===API).length,1);
 });
});

test("an exhausted balance and a rate limit are told apart",()=>{
 const read=(status,code)=>{const e=Object.assign(Error(),{status});return Ilmu.refusal(e,refused(status,code));};
 assert.equal(read(429,"billing.token_quota_exhausted").reason,"paid_quota_exhausted");
 assert.equal(read(402,"billing.no_allocation").status,402);
 assert.equal(read(429,"rate_limit.exceeded").status,429);assert.equal(read(429,"rate_limit.exceeded").reason,undefined);
});

test("Stop ends the request, asks nobody else and keeps the possible cost",async()=>{
 const urls=[],stop=new AbortController();
 await using({fetch:async(url,options)=>{
  urls.push(url);const {model}=JSON.parse(options.body);
  return new Response(new ReadableStream({start(c){c.enqueue(new TextEncoder().encode("data: "+JSON.stringify(chunk(model,{content:"Mula"}))+"\n\n"));}}),{headers:{"content-type":"text/event-stream"}});
 }},async store=>{
  const out=await post(body(),{signal:stop.signal,onDelta:()=>setTimeout(()=>stop.abort(),5),streamDeadline:Date.now()+40000});
  assert.ok(out.status>=400);assert.deepEqual(urls,[API]);
  assert.deepEqual(only(store).held,{});assert.ok(only(store).spent>0);
 });
});

test("three phones with one token work at the same time; the limit on requests at once and the budget hold",async()=>{
 let live=0,peak=0;const urls=[];
 const slow=async(url,options)=>{urls.push(url);live++;peak=Math.max(peak,live);await new Promise(r=>setTimeout(r,60));live--;return reply(JSON.parse(options.body).model);};
 await using({fetch:slow},async store=>{
  const out=await Promise.all([1,2,3].map(()=>post(body())));
  assert.deepEqual(out.map(o=>o.provider),["ilmu","ilmu","ilmu"]);assert.equal(peak,3);
  assert.deepEqual(only(store).held,{});assert.equal(only(store).spent,3*(600*.2+400*.02+100*1.2));
 });
 urls.length=0;
 await using({env:{ILMU_MAX_CONCURRENT:"1"},fetch:slow},async()=>{
  const out=await Promise.all([1,2,3].map(()=>post(body())));
  assert.equal(urls.filter(u=>u===API).length,1);assert.deepEqual(out.map(o=>o.provider).sort(),["groq","groq","ilmu"]);
 });
 urls.length=0;
 await using({env:{ILMU_MONTHLY_LIMIT_MYR:"0"},fetch:slow},async()=>{
  assert.equal((await post(body())).provider,"groq");assert.ok(!urls.includes(API),"nothing is sent once the budget is used");
 });
});

test("without a working ledger nothing is spent",async()=>{
 const urls=[];
 await using({fetch:async(url,options)=>{urls.push(url);return reply(JSON.parse(options.body).model);}},async()=>{
  Ilmu.ledger.store=()=>{throw Error("offline");};
  assert.equal((await post(body())).provider,"groq");assert.ok(!urls.includes(API));
 });
});

test("a hold that was never settled counts as spent when it expires",async()=>{
 await using({fetch:async()=>assert.fail()},async store=>{
  const request={model:Ilmu.FAST,messages:[{role:"user",content:"x".repeat(2000)}],max_tokens:1000},now=Date.UTC(2026,11,10);
  const lost=await Ilmu.reserve(request,now);
  await Ilmu.settle(await Ilmu.reserve(request,now+121000));
  assert.equal(only(store).spent,lost.amount*2);
  await Ilmu.settle(lost);assert.equal(only(store).spent,lost.amount*2,"counted once");
 });
});

test("pictures and PDFs use the documented content part, and long conversations stay whole",async()=>{
 let sent;
 await using({fetch:async(url,options)=>{assert.equal(url,API);sent=JSON.parse(options.body);return reply(sent.model);}},async()=>{
  const png=Buffer.from("fixture-picture").toString("base64"),pdf=Buffer.from("fixture-pdf!").toString("base64");
  const history=Array.from({length:24},(_,i)=>({role:i%2?"assistant":"user",content:i+" "+"panjang ".repeat(600)}));
  await Credentials.run({body:body(),headers:{}},async()=>{
   const out=await Router.complete({system:"s",history,question:"Baca",maxTokens:1000,only:["ilmu"],reasoningLevel:"low",attachIdentity:false,
    mediaInputs:[{mimeType:"image/png",data:png},{mimeType:"application/pdf",data:pdf}]});
   assert.equal(out.mediaAccepted,2);return {body:"{}"};
  });
  assert.deepEqual(sent.messages.at(-1).content.slice(1).map(p=>[p.type,p.image_url.url.slice(0,21)]),[["image_url","data:image/png;base64"],["image_url","data:application/pdf;"]]);
  assert.equal(sent.messages.length,26);assert.equal(sent.messages[1].content,history[0].content);
 });
});

test("a connection check costs nothing and only the owner sees the budget",async()=>{
 const urls=[];
 const health=token=>post(body({providerStatus:true,probe:true,probeProvider:"ilmu",question:""},token,{purpose:"health",task:"health"}));
 await using({fetch:async url=>{urls.push(url);return url.endsWith("/models")?Response.json({data:[{id:Ilmu.FAST}]}):assert.fail(url);}},async()=>{
  const owner=await health(TOKEN);
  assert.deepEqual(owner.ilmu,{state:"ready",spentMyr:0,limitMyr:10});assert.ok(!owner.text.includes(KEY)&&!owner.text.includes(TOKEN));
  assert.equal(owner.providers.find(p=>p.id==="ilmu").status,"ready");
  assert.ok(urls.every(url=>url.endsWith("/models")));
  assert.deepEqual((await health("")).ilmu,{state:"owner_token_required"});
  assert.deepEqual((await health("another-token-that-is-long-enough-000000")).ilmu,{state:"owner_token_rejected"});
 });
 await using({env:{ILMU_API_KEY:undefined},fetch:async()=>Response.json({data:[]})},async()=>
  assert.deepEqual((await health(TOKEN)).ilmu,{state:"server_not_configured"}));
});
