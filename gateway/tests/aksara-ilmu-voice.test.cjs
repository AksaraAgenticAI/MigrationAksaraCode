"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict");
const {EventEmitter}=require("node:events");
const Auth=require("../netlify/functions/lib/aksara-auth");
const Credentials=require("../netlify/functions/lib/adaptive-credentials");
const Illegal=require("../netlify/functions/lib/aksara-ilmu");
const env={ILMU_API_KEY:"fixture-key-never-to-client",AKSARA_AUTH_MODE:"enforce",AKSARA_AUTH_SECRET:"fixture-installation-secret-at-least-32-bytes",AKSARA_V5_GLOBAL_GUARD:"false"};
const token=Auth.mint(env).token;
const origin="https://aksara-native-gateway.netlify.app";
function context(deploy={context:"production",published:true,branch:"main"},ip="203.0.113.42"){
 const pending=[];return {deploy,ip,pending,waitUntil(work){pending.push(work);}};
}
const DEFAULT_ASR="/api/aksara-voice-asr?language=ms&mode=manual",TTS="/api/aksara-voice-tts";
const asrReq=(path=DEFAULT_ASR,headers={})=>new Request(origin+path,{headers:{upgrade:"websocket","X-Aksara-Installation":token,"x-nf-client-connection-ip":"198.51.100.99",...headers}});
const ttsReq=(body={text:"Hello",voice:"voice_1"},headers={},signal)=>new Request(origin+TTS,{method:"POST",headers:{"Content-Type":"application/json","X-Aksara-Installation":token,...headers},body:JSON.stringify(body),signal});
const settleSoon=async ctx=>{await Promise.all(ctx.pending);};
class Socket extends EventEmitter{
 constructor(open=false){super();this.readyState=open?1:0;this.bufferedAmount=0;this.sent=[];}
 addEventListener(name,callback){this.on(name,callback);}
 send(text){assert.equal(this.readyState,1);this.sent.push(JSON.parse(text));}
 open(){this.readyState=1;this.emit("open",{});}
 frame(data){this.emit("message",{data:typeof data==="object"&&!Buffer.isBuffer(data)?JSON.stringify(data):data});}
 close(code=1000,reason=""){if(this.readyState>=2)return;this.readyState=3;this.closeCode=code;this.emit("close",{code,reason});}
}
async function fixture(extra={}){
 const {createServerHandler}=await import("../netlify/server/index.mjs"),client=new Socket(true),provider=new Socket();
 const reserved=[],settled=[],connected=[];
 let time=0;
 const deps={env,now:()=>time,throttle:()=>false,
  reserve:async(model,units,deadline)=>{
   reserved.push({model,units,deadline,event:Credentials.event()});return {model,amount:Illegal.speechCost(model,units),charged:true,usage:null};
  },
  settle:async hold=>{settled.push(structuredClone(hold));},
  connect:key=>{connected.push(key);return provider;},
  upgrade:()=>({socket:client,response:new Response("fixture upgrade")}),
  ...extra};
 const server=createServerHandler(deps);
 return {server,client,provider,reserved,settled,connected,tick:ms=>time+=ms};
}
function complete(provider,id,text="hai",seconds=.2){
 provider.frame({type:"input_audio_buffer.committed",item_id:id,previous_item_id:null});
 provider.frame({type:"conversation.item.input_audio_transcription.completed",item_id:id,transcript:text,usage:{seconds},unsafe:env.ILMU_API_KEY});
}

test("voice routes use exact published production, trusted IP and existing installation auth; never connect before quota",async()=>{
 const f=await fixture();
 for(const ctx of [
  context({context:"deploy-preview",published:false,branch:"fix/provider-led-long-document-quality"}),
  context({context:"production",published:false,branch:"main"}),
  context({context:"production",published:true,branch:"other"}),context(undefined,"spoofed")
 ]){
  assert.equal((await f.server(asrReq(),ctx)).status,403);assert.equal((await f.server(ttsReq(),ctx)).status,403);
 }
 assert.equal((await f.server(asrReq(DEFAULT_ASR,{"X-Aksara-Installation":"wrong"}),context())).status,401);
 assert.equal((await f.server(asrReq(DEFAULT_ASR+"&key=not-allowed"),context())).status,400);
 assert.equal((await f.server(new Request(origin+"/api/aksara-voice-asr"),context())).status,426);
 assert.equal((await f.server(asrReq(DEFAULT_ASR,{origin:"https://foreign.example"}),context())).status,403);
 assert.equal(f.connected.length,0);assert.equal(f.reserved.length,0);
 const denied=await fixture({reserve:async()=>{throw Object.assign(Error("limit"),{status:402,reason:"daily_limit"});}});
 assert.equal((await denied.server(asrReq(),context())).status,402);assert.equal(denied.connected.length,0);
});
test("manual ASR uses 16kHz PCM, no paid partial, typed controls, deduplicated final receipt and exact metering",async()=>{
 const f=await fixture(),ctx=context();
 assert.equal((await f.server(asrReq(),ctx)).status,200);
 assert.equal(f.reserved.length,1);assert.equal(f.reserved[0].model,"ilmu-asr-v4.2");assert.equal(f.reserved[0].units,1790);
 assert.equal(f.reserved[0].event.headers["x-nf-client-connection-ip"],ctx.ip);
 assert.deepEqual(f.connected,[env.ILMU_API_KEY]);
 f.provider.open();
 assert.deepEqual(f.provider.sent[0].session.audio.input,{format:{type:"audio/pcm",rate:16000},transcription:{model:"ilmu-asr-v4.2",language:"ms"},turn_detection:null});
 assert.equal(f.client.sent.length,0);
 f.provider.frame({type:"session.updated",session:{secret:env.ILMU_API_KEY}});
 assert.deepEqual(f.client.sent,[{type:"ready",sampleRate:16000,setupMs:0,admissionMs:0}]);
 const pcm=Buffer.alloc(3200,65);f.client.frame(pcm);f.client.frame(pcm);
 f.client.frame({type:"commit"});
 assert.deepEqual(f.provider.sent.slice(1),[{type:"input_audio_buffer.append",audio:pcm.toString("base64")},{type:"input_audio_buffer.append",audio:pcm.toString("base64")},{type:"input_audio_buffer.commit"}]);
 complete(f.provider,"item-1","salam",.2);
 f.provider.frame({type:"conversation.item.input_audio_transcription.completed",item_id:"item-1",transcript:"duplicate",usage:{seconds:.2}});
 f.client.frame(pcm);f.client.frame({type:"clear"});
 assert.equal(f.provider.sent.at(-1).type,"input_audio_buffer.clear");
 f.client.close();await settleSoon(ctx);
 assert.deepEqual(f.settled[0].usage,{seconds:.2});assert.equal(f.settled.length,1);assert.equal(f.provider.readyState,3);
 assert.equal(f.client.sent.filter(x=>x.type==="conversation.item.input_audio_transcription.completed").length,1);
 assert.equal(f.client.sent.find(x=>x.type==="input_audio_buffer.committed").previous_item_id,null);
 assert.ok(!JSON.stringify(f.client.sent).includes(env.ILMU_API_KEY));
});
test("VAD auto language, malformed PCM/control rejection and conservative receipt-less shutdown",async()=>{
 const f=await fixture(),ctx=context();
 await f.server(asrReq("/api/aksara-voice-asr"),ctx);
 f.provider.open();assert.equal(f.provider.sent[0].session.audio.input.turn_detection.type,"server_vad");
 assert.equal(f.provider.sent[0].session.audio.input.transcription.language,undefined);
 f.provider.frame({type:"session.updated"});
 f.client.frame(Buffer.alloc(3200));f.client.frame({type:"session.update"});
 await settleSoon(ctx);
 assert.equal(f.client.closeCode,1008);assert.equal(f.client.sent.at(-1).code,"invalid_voice_control");
 assert.deepEqual(f.settled[0].usage,{seconds:.1});
 const g=await fixture(),other=context();await g.server(asrReq(),other);g.provider.open();g.provider.frame({type:"session.updated"});g.client.frame(Buffer.alloc(3201));
 await settleSoon(other);assert.equal(g.client.closeCode,1008);assert.equal(g.settled[0].charged,false);
});
test("real-time PCM rate limiter is bounded and provider key is never accepted from the client",async()=>{
 const f=await fixture(),ctx=context();await f.server(asrReq(),ctx);
 f.provider.open();f.provider.frame({type:"session.updated"});
 for(let n=0;n<42;n++)f.client.frame(Buffer.alloc(3200));
 await settleSoon(ctx);assert.equal(f.client.closeCode,1008);assert.equal(f.client.sent.at(-1).code,"audio_rate_exceeded");
 assert.equal(f.provider.sent.filter(x=>x.type==="input_audio_buffer.append").length,40);
});
const sse=(frames)=>new Response(frames.map(frame=>"data: "+JSON.stringify(frame)+"\n\n").join(""),{headers:{"Content-Type":"text/event-stream"}});
const frames=async response=>(await response.text()).trim().split("\n").filter(Boolean).map(JSON.parse);
test("five ILMU catalogue voices stream PCM with exact terminal receipt and no captured content",async()=>{
 for(let n=1;n<=5;n++){
  const requests=[],f=await fixture({fetchImpl:async(url,init)=>{
   requests.push({url,init});
   // Split a sample across two provider deltas; output must remain sample aligned.
   return sse([{type:"speech.audio.delta",audio:Buffer.from([1]).toString("base64")},{type:"speech.audio.delta",audio:Buffer.from([2,3,4]).toString("base64")},{type:"speech.audio.done",usage:{input_characters:5}}]);
  }}),ctx=context();
  const response=await f.server(ttsReq({text:"Hello",voice:"voice_"+n,language:"ms",speed:1.2}),ctx);
  assert.equal(response.status,200);assert.match(response.headers.get("content-type"),/ndjson/);
  const result=await frames(response);await settleSoon(ctx);
  assert.deepEqual(result,[{type:"start",sampleRate:48000,channels:1,admissionMs:0,requestedCharacters:5},{type:"audio",audio:"AQIDBA==",upstreamHeaderMs:0,upstreamFirstPcmMs:0},{type:"done",characters:5,completionMs:0}]);
  assert.equal(requests[0].url,"https://api.ilmu.ai/v1/audio/speech");assert.equal(requests[0].init.redirect,"error");
  assert.equal(requests[0].init.headers.Authorization,"Bearer "+env.ILMU_API_KEY);assert.equal(requests[0].init.headers["X-ILMU-No-Capture"],"true");
  assert.deepEqual(JSON.parse(requests[0].init.body),{model:"ilmu-tts-v2.1",input:"Hello",voice:"voice_"+n,language:"ms",speed:1.2,sample_rate:48000,stream_format:"sse",response_format:"pcm"});
  assert.deepEqual(f.settled[0].usage,{input_characters:5});assert.equal(f.reserved[0].units,5);
 }
});
test("TTS invalid input, failed or interrupted upstream, and cancel preserve spend semantics",async()=>{
 const f=await fixture();
 for(const body of [{text:"x",voice:"gemini"},{text:"x",voice:"voice_1",speed:9},{text:"x",ref_audio:"forbidden"},{text:""}]){
  assert.equal((await f.server(ttsReq(body),context())).status,400);
 }
 assert.equal((await f.server(ttsReq({text:"x".repeat(10001)}),context())).status,413);
 assert.equal(f.reserved.length,0);
 const denied=await fixture({fetchImpl:async()=>Response.json({error:{code:"billing.token_quota_exhausted"}},{status:402})}),dctx=context();
 assert.equal((await frames(await denied.server(ttsReq(),dctx))).at(-1).type,"error");await settleSoon(dctx);
 assert.equal(denied.settled[0].charged,false);
 const partial=await fixture({fetchImpl:async()=>sse([{type:"speech.audio.delta",audio:"AQI="}])}),pctx=context();
 const received=await frames(await partial.server(ttsReq(),pctx));await settleSoon(pctx);
 assert.equal(received.at(-1).code,"tts_incomplete");assert.equal(partial.settled[0].charged,true);assert.equal(partial.settled[0].usage,null);
 let called=0;const cancelled=await fixture({fetchImpl:async()=>{called++;return sse([]);}}),cctx=context();
 const res=await cancelled.server(ttsReq(),cctx);await res.body.cancel();await settleSoon(cctx);
 assert.equal(called,0);assert.equal(cancelled.settled[0].charged,false);
});
test("voice chat directive is typed and cannot create a different provider or inference purpose",()=>{
 const G=require("../netlify/functions/aksara-native-chat");
 const base={nativeProtocol:1,question:"Apa khabar?",nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["ilmu","groq"]},history:[]};
 const ordinary=G.validate(base),voice=G.validate({...base,voiceTurn:true,voiceLanguage:"ms"});
 assert.deepEqual(voice.providers,ordinary.providers);assert.equal(voice.q,ordinary.q);assert.equal(voice.voiceLanguage,"ms");
 assert.match(G.systemFor(voice),/VOICE ADAPTIVE/);assert.doesNotMatch(G.systemFor(ordinary),/VOICE ADAPTIVE:/);
 for(const [language,label] of Object.entries({ms:"Bahasa Malaysia",en:"English",id:"Indonesian",zh:"Mandarin",yue:"Cantonese"})){
  const typed=G.validate({...base,voiceTurn:true,voiceLanguage:language});
  assert.ok(G.systemFor(typed).includes("Deliver spoken replies in "+label));
  assert.deepEqual(typed.providers,ordinary.providers);
 }

 assert.throws(()=>G.validate({...base,voiceTurn:"true"}));assert.throws(()=>G.validate({...base,voiceLanguage:"ms"}));
 assert.throws(()=>G.validate({...base,voiceTurn:true,voiceLanguage:"arbitrary prompt"}));
 assert.throws(()=>G.validate({...base,voiceTurn:true,nativeSynthesis:true}));
});

test("ASR partial quota reservation caps accepted PCM; an aborted opening releases its reservation",async()=>{
 const f=await fixture({reserve:async model=>({model,amount:20,charged:true,usage:null})}),ctx=context();
 await f.server(asrReq(),ctx);f.provider.open();f.provider.frame({type:"session.updated"});
 f.client.frame(Buffer.alloc(3200));f.client.frame({type:"commit"});
 f.client.frame(Buffer.alloc(2));await settleSoon(ctx);
 assert.equal(f.client.sent.at(-1).code,"paid_quota_exhausted");assert.equal(f.provider.sent.filter(x=>x.type==="input_audio_buffer.append").length,1);
 assert.equal(f.settled[0].estimated,true);assert.equal(f.settled[0].usage.seconds,.1);
 const ctrl=new AbortController(),g=await fixture({reserve:async model=>{ctrl.abort();return {model,amount:200,charged:true};}});
 const req=new Request(origin+DEFAULT_ASR,{headers:{upgrade:"websocket","X-Aksara-Installation":token},signal:ctrl.signal});
 assert.equal((await g.server(req,context())).status,499);assert.equal(g.connected.length,0);assert.equal(g.settled[0].charged,false);
});
test("cancel while TTS upstream is open aborts the paid request and settles once",async()=>{
 let aborted=false;
 const f=await fixture({fetchImpl:async(url,init)=>new Response(new ReadableStream({start(ctrl){
  ctrl.enqueue(new TextEncoder().encode("data: "+JSON.stringify({type:"speech.audio.delta",audio:"AQI="})+"\n\n"));
  init.signal.addEventListener("abort",()=>{aborted=true;try{ctrl.error(new Error("cancelled"));}catch(_){}},{once:true});
 }}),{headers:{"Content-Type":"text/event-stream"}})}),ctx=context();
 const response=await f.server(ttsReq(),ctx),reader=response.body.getReader();
 assert.match(new TextDecoder().decode((await reader.read()).value),/"type":"start"/);
 assert.match(new TextDecoder().decode((await reader.read()).value),/"type":"audio"/);
 await reader.cancel();await settleSoon(ctx);
 assert.equal(aborted,true);assert.equal(f.settled.length,1);assert.equal(f.settled[0].charged,true);
});

test("voice ingress lane cannot starve ordinary chat and stays bounded per client",()=>{
 const {throttle}=require("../netlify/functions/lib/native-request"),buckets=new Map(),now=1_700_000_000_000;
 for(let n=0;n<60;n++)assert.equal(throttle("inst:voice","voice",now,buckets),false);
 assert.equal(throttle("inst:voice","voice",now,buckets),true);
 for(let n=0;n<12;n++)assert.equal(throttle("inst:voice","chat",now,buckets),false);
 assert.equal(throttle("inst:voice","chat",now,buckets),true);
 assert.equal(throttle("inst:voice","voice",now+60000,buckets),false);
});


test("ASR forwards only sanitized chronological commit links",async()=>{
 const f=await fixture(),ctx=context();await f.server(asrReq(),ctx);
 f.provider.open();f.provider.frame({type:"session.updated"});
 for(const [id,previous] of [["second","first"],["first",null],["third","not allowed value"]]){
  f.provider.frame({type:"input_audio_buffer.committed",item_id:id,previous_item_id:previous});
 }
 const commits=f.client.sent.filter(x=>x.type==="input_audio_buffer.committed");
 assert.deepEqual(commits.map(x=>[x.item_id,x.previous_item_id]),[["second","first"],["first",null],["third",undefined]]);
 f.client.close();await settleSoon(ctx);
});

test("ASR delayed/repeated receipts never clear the next manual buffer or permit duplicate commits",async()=>{
 const f=await fixture(),ctx=context();
 await f.server(asrReq(),ctx);f.provider.open();f.tick(8);f.provider.frame({type:"session.updated"});
 assert.equal(f.client.sent[0].setupMs,8);
 const pcm=Buffer.alloc(3200);
 f.client.frame(pcm);f.client.frame({type:"commit"});
 // The next frame belongs to the next buffer while first ACK is delayed.
 f.client.frame(pcm);f.tick(10);
 f.provider.frame({type:"input_audio_buffer.committed",item_id:"first",previous_item_id:null});
 f.client.frame({type:"commit"});
 // A duplicate previous ACK and delayed final cannot unlock a third commit.
 f.provider.frame({type:"input_audio_buffer.committed",item_id:"first",previous_item_id:null});
 f.client.frame(pcm);f.tick(37);
 f.provider.frame({type:"conversation.item.input_audio_transcription.completed",item_id:"first",transcript:"one",usage:{seconds:.1}});
 f.client.frame({type:"commit"});
 assert.equal(f.provider.sent.filter(x=>x.type==="input_audio_buffer.commit").length,2);
 f.provider.frame({type:"input_audio_buffer.committed",item_id:"second",previous_item_id:"first"});
 f.client.frame({type:"commit"});
 assert.equal(f.provider.sent.filter(x=>x.type==="input_audio_buffer.commit").length,3);
 f.tick(23);complete(f.provider,"third","three",.1);
 f.provider.frame({type:"conversation.item.input_audio_transcription.completed",item_id:"second",transcript:"two",usage:{seconds:.1}});
 // Even after a final, a replayed ACK is not a new receipt or charge.
 f.provider.frame({type:"input_audio_buffer.committed",item_id:"first",previous_item_id:null});
 const finals=f.client.sent.filter(x=>x.type==="conversation.item.input_audio_transcription.completed");
 assert.deepEqual(finals.map(x=>[x.item_id,x.finalizationMs,x.commitCount,x.finalCount,x.pcmFrameCount]),
  [["first",37,1,1,3],["third",0,3,2,3],["second",23,3,3,3]]);
 assert.equal(f.client.sent.filter(x=>x.type==="input_audio_buffer.committed").length,3);
 f.client.close();await settleSoon(ctx);
 assert.equal(f.settled.length,1);assert.ok(Math.abs(f.settled[0].usage.seconds-.3)<1e-9);
 assert.equal(f.settled[0].estimated,false);
});
test("VAD stop-to-final timing counts receipts, not PCM chunks, for all three supported choices",async()=>{
 for(const language of ["ms","en","zh"]){
  const f=await fixture(),ctx=context();
  await f.server(asrReq("/api/aksara-voice-asr?language="+language+"&mode=vad"),ctx);f.provider.open();
  const input=f.provider.sent[0].session.audio.input;
  assert.equal(input.transcription.language,language);assert.equal(input.turn_detection.silence_duration_ms,500);
  assert.equal(input.transcription.partial_interval_ms,undefined);
  f.provider.frame({type:"session.updated"});
  for(let n=0;n<10;n++){f.client.frame(Buffer.alloc(3200));f.tick(100);}
  f.provider.frame({type:"input_audio_buffer.speech_stopped",item_id:"v"});
  f.tick(12);f.provider.frame({type:"input_audio_buffer.committed",item_id:"v",previous_item_id:null});
  f.tick(42);f.provider.frame({type:"conversation.item.input_audio_transcription.completed",item_id:"v",transcript:"mixed test",usage:{seconds:1}});
  const final=f.client.sent.at(-1);
  assert.equal(final.finalizationMs,54);assert.equal(final.commitCount,1);assert.equal(final.finalCount,1);assert.equal(final.pcmFrameCount,10);
  assert.equal(f.connected.length,1);f.client.close();await settleSoon(ctx);assert.equal(f.settled[0].usage.seconds,1);
 }
});
test("TTS preserves aligned and split PCM, reports only first PCM timing and exact language",async()=>{
 for(const language of ["ms","en","zh"]){
  let f;const pcm=Buffer.from([1,2,3,4,5,6,7,8,9,10]);
  const requests=[];
  f=await fixture({fetchImpl:async(url,init)=>{
   requests.push(JSON.parse(init.body));f.tick(13);
   const text=(frame)=>new TextEncoder().encode("data: "+JSON.stringify(frame)+"\n\n");
   let n=0;
   const frames=[{type:"speech.audio.delta",audio:pcm.subarray(0,4).toString("base64")},{type:"speech.audio.delta",audio:pcm.subarray(4,7).toString("base64")},{type:"speech.audio.delta",audio:pcm.subarray(7).toString("base64")},{type:"speech.audio.done",usage:{input_characters:5}}];
   return new Response(new ReadableStream({pull(ctrl){f.tick(7);ctrl.enqueue(text(frames[n++]));if(n===frames.length)ctrl.close();}}),{headers:{"Content-Type":"text/event-stream"}});
  }});
  const ctx=context(),response=await f.server(ttsReq({text:"Hello",language}),ctx),received=await frames(response);await settleSoon(ctx);
  const audio=received.filter(x=>x.type==="audio");
  assert.deepEqual(Buffer.concat(audio.map(x=>Buffer.from(x.audio,"base64"))),pcm);
  assert.equal(requests.length,1);assert.equal(requests[0].language,language);
  assert.ok(audio[0].upstreamFirstPcmMs>=audio[0].upstreamHeaderMs);
  assert.ok(audio[0].upstreamHeaderMs>=13);assert.ok(audio.slice(1).every(x=>!Object.hasOwn(x,"upstreamFirstPcmMs")));
  assert.equal(received[0].requestedCharacters,5);assert.equal(received.at(-1).type,"done");assert.ok(received.at(-1).completionMs>=audio[0].upstreamFirstPcmMs);assert.equal(f.settled.length,1);
 }
});

test("aligned zero-copy audio rejects noncanonical padding just as decoded validation did",async()=>{
 // Pad bits are not data: these decode to the same bytes as canonical forms.
 for(const invalid of ["AB==","AQJ=","!!!!","A===","AQI","AQ I","===="]){
  const f=await fixture({fetchImpl:async()=>sse([{type:"speech.audio.delta",audio:invalid},{type:"speech.audio.done",usage:{input_characters:5}}])}),ctx=context();
  const received=await frames(await f.server(ttsReq(),ctx));await settleSoon(ctx);
  assert.deepEqual(received.slice(1),[{type:"error",code:"invalid_tts_audio"}],invalid);
  assert.equal(f.settled.length,1);assert.equal(f.settled[0].charged,true);
 }
 // Include all legal padding cases plus two split samples; byte parity is
 // observed through the actual relay, not a helper-only reconstruction.
 const bytes=Buffer.from(Array.from({length:32},(_,i)=>i));
 const all=[bytes.subarray(0,2),bytes.subarray(2,6),bytes.subarray(6,12),bytes.subarray(12,13),bytes.subarray(13,30),bytes.subarray(30)];
 const f=await fixture({fetchImpl:async()=>sse([...all.map(value=>({type:"speech.audio.delta",audio:value.toString("base64")})),{type:"speech.audio.done",usage:{input_characters:5}}])}),ctx=context();
 const received=await frames(await f.server(ttsReq(),ctx));await settleSoon(ctx);
 assert.deepEqual(Buffer.concat(received.filter(x=>x.type==="audio").map(x=>Buffer.from(x.audio,"base64"))),bytes);
 assert.equal(received.at(-1).type,"done");
});
