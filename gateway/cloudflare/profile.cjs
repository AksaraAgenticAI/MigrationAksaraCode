/* Offline CPU profiling of the bundled production Worker with a controlled ILMU
 * fixture, real Workerd/NDJSON/DO and real native request shape. This is not
 * Cloudflare billed CPU time or a live provider benchmark. */
"use strict";
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const {randomUUID}=require("node:crypto");
const {Miniflare,convertV4MiniflareOptions}=require("miniflare");
const config=JSON.parse(fs.readFileSync(path.join(__dirname,"../wrangler.jsonc"),"utf8"));
const script=fs.readFileSync(process.argv[2],"utf8"),runs=Number(process.env.PROFILE_RUNS||8);
if(!Number.isInteger(runs)||runs<1||runs>(process.env.PROFILE_CONCURRENT==="1"?6:10))throw Error("Keep the fixture within the existing 12 request/minute admission policy.");
const origin="https://aksara-gateway.fixture.workers.dev",ip="192.0.2.21";
const pieces=n=>Array.from({length:n},(_,i)=>i===n-1?"tamat.":i%10===0?"cahaya ☀ ":"kata ");
const nearest=(values,p)=>[...values].sort((a,b)=>a-b)[Math.ceil(values.length*p)-1];
const summary=values=>Object.fromEntries([.5,.95,.99].map(p=>["p"+p*100,Math.round(nearest(values,p)*1000)/1000]));
let count=5,dispatches=0;
const worker=new Miniflare(convertV4MiniflareOptions({inspectorPort:0,cf:false,workers:[{
 name:"gateway",modules:true,scriptPath:"worker.js",script,compatibilityDate:config.compatibility_date,compatibilityFlags:config.compatibility_flags,
 bindings:{...config.vars,ALLOWED_ORIGIN:origin,AKSARA_PREVIEW_ALLOWED_IP:ip,ILMU_API_KEY:"fixture-key",AKSARA_WORKER_VERSION:{id:"11111111-1111-4111-8111-111111111111"}},
 durableObjects:{GATEWAY_LEDGER:{className:"GatewayLedger",useSQLite:true}},
 outboundService:async request=>{
  assert.equal(request.url,"https://api.ilmu.ai/v1/chat/completions");dispatches++;
  const {model,stream,tools}=await request.json();assert.equal(stream,true);assert.ok(tools?.length);
  const encoder=new TextEncoder(),values=pieces(count);
  let i=-1;
  const sse=(delta,finish=null,usage)=>"data: "+JSON.stringify({model,choices:[{index:0,delta,finish_reason:finish}],...(usage?{usage}:{})})+"\n\n";
  return new Response(new ReadableStream({pull(c){
   if(i===-1){c.enqueue(encoder.encode(sse({reasoning_content:"fixture-only-private"})));i++}
   else if(i<values.length)c.enqueue(encoder.encode(sse({content:values[i++]})));
   else {c.enqueue(encoder.encode(sse({},"stop",{prompt_tokens:30,completion_tokens:values.length,total_tokens:30+values.length})+"data: [DONE]\n\n"));c.close()}
  }}),{headers:{"content-type":"text/event-stream"}});
 }
}]}));
async function main(){
 const perform=async ()=>{
  const id=randomUUID(),start=performance.now(),expected=pieces(count).join("");
  const res=await worker.dispatchFetch(origin+"/.netlify/functions/aksara-native-stream",{method:"POST",headers:{"CF-Connecting-IP":ip,Origin:origin,"Content-Type":"application/json","X-Aksara-Request-Id":id},body:JSON.stringify({
   question:"Write a continuous fixture essay.",nativeProtocol:1,nativeIntentRouting:true,equalProviderPool:true,contextFallback:true,nativeReplyEnvelope:2,allowedNativeHandoffActions:["studio.generate","linux.probe"],history:process.env.PROFILE_HISTORY==="1"?[{role:"user",content:"Earlier fixture context. ".repeat(130)},{role:"assistant",content:"Synthetic answer only. ".repeat(130)}]:[],
   nativePlan:{purpose:"chat",task:"general",effort:"medium",providers:["ilmu"],equalProviderPool:true,contextFallback:true,outputBudgetMode:"provider"}
  })});
  assert.equal(res.status,200);assert.equal(res.headers.get("X-Aksara-Request-Id"),id);
  let tail="",text="",first=null,terminal=0;
  for await(const part of res.body.pipeThrough(new TextDecoderStream())){
   tail+=part;let i;
   while((i=tail.indexOf("\n"))>=0){
    const f=JSON.parse(tail.slice(0,i));tail=tail.slice(i+1);
    if(f.type==="delta"){first??=performance.now()-start;text+=f.text}
    if(f.type==="done"){terminal++;assert.equal(f.reply,expected);assert.equal(f.model,"ilmu-glm-5.3-flash");assert.equal(f.partial??false,false)}
    if(f.type==="error")throw Error(JSON.stringify(f));
   }
  }
  assert.equal(tail,"");assert.equal(text,expected);assert.equal(terminal,1);
  return {ttft:first,wall:performance.now()-start};
 };
 await perform(); // initialize runtime/ledger before warm measurement
 const inspector=await worker.getInspectorURL();
 const targets=await fetch("http://"+inspector.host+"/json/list").then(r=>r.json());
 const target=targets.find(t=>t.id==="core:user:gateway");
 assert.ok(target);
 const socket=new WebSocket(target.webSocketDebuggerUrl);
 await new Promise((resolve,reject)=>{socket.addEventListener("open",resolve,{once:true});socket.addEventListener("error",reject,{once:true})});
 let serial=0;const pending=new Map();
 socket.addEventListener("message",event=>{
  const response=JSON.parse(event.data);const handlers=pending.get(response.id);
  if(handlers){pending.delete(response.id);response.error?handlers[1](Error(JSON.stringify(response.error))):handlers[0](response.result)}
 });
 const rpc=(method,params={})=>new Promise((resolve,reject)=>{const id=++serial;pending.set(id,[resolve,reject]);socket.send(JSON.stringify({id,method,params}))});
 try{
  await rpc("Profiler.enable");
  await rpc("Profiler.setSamplingInterval",{interval:100});
  for(count of [Number(process.env.PROFILE_FRAMES||5550)]){
   await perform(); // warm this response size
   const rows=[],hot=new Map();
   for(let n=0;n<runs;n++){
    const before=await rpc("Runtime.getHeapUsage").catch(()=>null);
    await rpc("Profiler.start");
    const timing=await perform();
    const {profile}=await rpc("Profiler.stop");
    const after=await rpc("Runtime.getHeapUsage").catch(()=>null);
    const nodes=new Map(profile.nodes.map(x=>[x.id,x.callFrame.functionName]));
    let active=0,idle=0,js=0;
    for(let i=0;i<profile.samples.length;i++){
     const name=nodes.get(profile.samples[i])||"(anonymous)",ms=profile.timeDeltas[i]/1000;
     if(name==="(idle)"){idle+=ms;continue}
     active+=ms;if(name!=="(program)")js+=ms;hot.set(name,(hot.get(name)||0)+ms)
    }
    rows.push({...timing,active,idle,js,heapDelta:before&&after?after.usedSize-before.usedSize:null,heapUsed:after?.usedSize??null});
   }
   const heap=rows.map(x=>x.heapUsed).filter(x=>x!==null);
   const summaryRow={frames:count,runs,sampledNonIdleMs:summary(rows.map(x=>x.active)),sampledJsAndGcMs:summary(rows.map(x=>x.js)),ttftMs:summary(rows.map(x=>x.ttft)),wallMs:summary(rows.map(x=>x.wall)),heapUsedBytes:heap.length?summary(heap):null,
    hottest:[...hot].sort((a,b)=>b[1]-a[1]).slice(0,12).map(([key,ms])=>[key,Math.round(ms*1000)/1000])};
   console.log("PROFILE",JSON.stringify(summaryRow));
   if(process.env.PROFILE_JSON_ROWS==="1")console.log("PROFILE_ROWS",JSON.stringify(rows));
  }
  if(process.env.PROFILE_CONCURRENT!=="1")return;
  count=500;const before=dispatches,start=performance.now();
  const concurrent=await Promise.all(Array.from({length:4},()=>perform()));
  assert.equal(dispatches-before,4);
  console.log("CONCURRENT",JSON.stringify({requests:4,framesPerRequest:count,wallMs:performance.now()-start,ttftMs:summary(concurrent.map(x=>x.ttft)),completed:4}));
 }finally{socket.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>worker.dispose());
