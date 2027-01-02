// ILMU speech never sends the operator key to Android. All PAYG traffic shares
// the gateway installation policy, ingress guard and atomic ILMU spend ledger.
import {upgradeWebSocket} from "@netlify/server";
import Auth from "../functions/lib/aksara-auth.js";
import Ilmu from "../functions/lib/aksara-ilmu.js";
import Credentials from "../functions/lib/adaptive-credentials.js";
import Security from "../functions/aksara-security-shield.js";
import GlobalGuard from "../functions/aksara-global-guard-v5.js";
import NativeRequest from "../functions/lib/native-request.js";
import Usage from "../functions/lib/aksara-public-usage.js";
import {readNativeBody} from "../functions/aksara-native-stream.mjs";

export const ASR_PATH="/api/aksara-voice-asr",TTS_PATH="/api/aksara-voice-tts";
export const ASR_MODEL="ilmu-asr-v4.2",TTS_MODEL="ilmu-tts-v2.1";
export const ASR_RATE=16000,TTS_RATE=48000,MAX_FRAME_BYTES=3200;
export const VOICES=Object.freeze(["voice_1","voice_2","voice_3","voice_4","voice_5"]);
const ASR_URL="wss://api.ilmu.ai/v1/realtime?model="+ASR_MODEL,TTS_URL="https://api.ilmu.ai/v1/audio/speech";
const ORIGIN="https://aksara-native-gateway.netlify.app",SESSION_MS=1790000,IDLE_MS=55000,CONNECT_MS=15000,ASR_LEASE_MS=120000,ASR_RENEW_MS=45000;
const MAX_UPSTREAM_QUEUE=512*1024,MAX_DOWNSTREAM_QUEUE=512*1024,MAX_EVENT_BYTES=2*1024*1024,MAX_TTS_BODY=80000;
const elapsed=(now,started)=>Math.max(0,Math.round(now-started));
const safeCode=value=>typeof value==="string"&&/^[a-z0-9_.-]{1,80}$/i.test(value)?value:"voice_unavailable";
const object=value=>value!==null&&typeof value==="object"&&!Array.isArray(value);
const fail=(status,code,retryAfterSeconds=0)=>Object.assign(new Error(code),{status,reason:code,retryAfterSeconds});
const deny=(status,code,seconds=0)=>Response.json({error:{code}},{
 status,headers:{"Cache-Control":"no-store","X-Content-Type-Options":"nosniff",...(seconds?{"Retry-After":String(seconds)}:{})}
});
const safeError=e=>deny(Number.isInteger(e?.status)&&e.status>=400&&e.status<=599?e.status:503,safeCode(e?.reason||e?.code),e?.retryAfterSeconds||0);
// Use only authenticated platform metadata; no forwarded client IP or model/key
// supplied by Android can alter a session. The current owner's auth mode remains
// unchanged (enforce/observe/off) just like ordinary native chat.
function identityEvent(request,context){
 return {httpMethod:request.method,path:new URL(request.url).pathname,body:"",signal:request.signal,
  headers:{"x-nf-client-connection-ip":context.ip,"x-aksara-installation":request.headers.get(Auth.HEADER)||"","x-aksara-proof":request.headers.get("x-aksara-proof")||""}};
}
async function admit(request,event,deps){
 const env=deps.env;
 if(!Security.flags(env).aiEnabled)throw fail(503,"ai_disabled");
 const origin=request.headers.get("origin");
 if(origin&&origin!==(env.ALLOWED_ORIGIN||ORIGIN))throw fail(403,"origin_denied");
 const who=await Auth.resolve(event,env),denied=Auth.gate(who);
 if(denied)throw fail(denied.status,denied.code);
 if(!String(env.ILMU_API_KEY||"").trim())throw fail(503,"ilmu_not_configured");
 // Speech has a bounded ingress lane to avoid sentence synthesis starving chat.
 // The lane cannot grant an independent spending budget: daily/weekly/monthly/per-IP RM
 // caps and the concurrency of each lane are subsequently enforced by the spend ledger.
 if(deps.throttle(who.key,"voice")&&Auth.note(who,"voice"))throw fail(429,"voice_ingress_rate_limit",60);
 if(GlobalGuard.active(env)){
  try{await deps.guard({ip:who.key,purpose:"voice",env,signal:request.signal});}
  catch(e){throw fail(e.status===429?429:503,"voice_shared_guard",e.retryAfterSeconds||60);}
 }
 return who;
}
function defaultDeps(extra){
 return {env:process.env,upgrade:upgradeWebSocket,connect:key=>new WebSocket(ASR_URL,{headers:{Authorization:"Bearer "+key,"X-ILMU-No-Capture":"true"}}),
  fetchImpl:fetch,throttle:NativeRequest.throttle,guard:GlobalGuard.reserve,
  reserve:(...args)=>Ilmu.reserveSpeech(...args),settle:hold=>Ilmu.settle(hold),renew:hold=>Ilmu.renew(hold),count:Usage.record,now:()=>Date.now(),metricNow:extra.now||(()=>performance.now()),...extra};
}
function asrQuery(request){
 const query=new URL(request.url).searchParams;
 for(const name of query.keys())if(!["language","mode"].includes(name)||query.getAll(name).length!==1)throw fail(400,"invalid_voice_session");
 const language=query.get("language")||"auto",mode=query.get("mode")||"vad";
 if(language!=="auto"&&!/^[a-z]{2}$/.test(language)||!["vad","manual"].includes(mode))throw fail(400,"invalid_voice_session");
 return {language,mode};
}
function wsError(socket,code){
 try{if(socket.readyState===1)socket.send(JSON.stringify({type:"error",code:safeCode(code)}));}catch(_){}
}
function wsClose(socket,code=1000,reason="Voice session ended"){
 try{if(socket&&socket.readyState<2)socket.close(code,reason);}catch(_){}
}
function binaryBytes(data){
 if(data instanceof ArrayBuffer)return Buffer.from(data);
 if(ArrayBuffer.isView(data))return Buffer.from(data.buffer,data.byteOffset,data.byteLength);
 return null;
}
// Async socket events are bound to this request's admitted ledger identity. The
// reservation covers the maximum accepted PCM seconds prior to any paid send.
export function bridgeAsr(client,settings,hold,event,deps,admissionMs=null){
 const started=deps.now(),setupStarted=deps.metricNow(),deadline=started+SESSION_MS;let lastAudio=started,downstreamOpen=false,ready=false,ended=false;
 let upstream,connectTimer,sessionTimer,idleTimer,leaseTimer,bytes=0,buffered=0,billed=0,uncertain=false;
 let committed=false,pcmFrameCount=0,commitCount=0,finalCount=0;
 const completed=new Set(),pending=new Set(),stoppedAt=new Map();
 // Diagnostics never gate a session: retain recent observed stop/commit times
 // only until their receipt. No audio, transcript, address or wall-clock value.
 const rememberStop=id=>{
  if(stoppedAt.has(id))return;
  if(stoppedAt.size>=256)stoppedAt.delete(stoppedAt.keys().next().value);
  stoppedAt.set(id,deps.metricNow());
 };
 let resolveLifecycle;const lifecycle=new Promise(resolve=>resolveLifecycle=resolve);
 const key=String(deps.env.ILMU_API_KEY).trim();
 const maxAudioSeconds=Math.min(SESSION_MS/1000,hold.amount/Ilmu.speechCost(ASR_MODEL,1));
 function sendClient(frame){
  if(ended||client.readyState!==1)return;
  if(client.bufferedAmount>MAX_DOWNSTREAM_QUEUE){finish(1013,"downstream_backpressure");return;}
  try{client.send(JSON.stringify(frame));}catch(_){finish(1011,"downstream_failure");}
 }
 function finish(code=1000,reason="voice_session_ended",knownNoCharge=false){
  if(ended)return lifecycle;ended=true;
  clearTimeout(connectTimer);clearTimeout(sessionTimer);clearInterval(idleTimer);clearInterval(leaseTimer);
  wsClose(upstream,1000,"Voice relay ended");wsClose(client,code,"Voice session ended");
  // Unknown terminal usage is not assumed free: conservatively account for
  // accepted PCM. If we have a clean completed receipt, settle actual duration.
  const measured=bytes/(ASR_RATE*2),unknown=uncertain||pending.size>0||committed||(settings.mode==="vad"&&buffered>0);
  const seconds=unknown?Math.max(billed,measured):billed;
  hold.charged=!knownNoCharge&&seconds>0;
  if(hold.charged){hold.usage={seconds};hold.estimated=unknown;}
  Promise.resolve().then(()=>Credentials.run(event,()=>deps.settle(hold))).catch(()=>{}).then(()=>finalCount&&deps.count("speech",deps.caller,{amount:finalCount})).finally(resolveLifecycle);
  return lifecycle;
 }
 function protocolError(code="invalid_audio_frame"){
  wsError(client,code);finish(1008,code);
 }
 function sendUp(frame){
  if(!ready||upstream?.readyState!==1)return false;
  if(upstream.bufferedAmount>MAX_UPSTREAM_QUEUE){wsError(client,"upstream_backpressure");finish(1013,"upstream_backpressure");return false;}
  try{upstream.send(JSON.stringify(frame));return true;}catch(_){uncertain=true;finish(1011,"upstream_send_failed");return false;}
 }
 function onClient(event){
  if(ended)return;
  if(!ready){protocolError("voice_not_ready");return;}
  if(typeof event.data==="string"){
   let msg;try{msg=event.data.length<=128?JSON.parse(event.data):null;}catch(_){}
   if(!object(msg)||Object.keys(msg).length!==1||!["commit","clear"].includes(msg.type)){protocolError("invalid_voice_control");return;}
   if(msg.type==="clear"){
    if(sendUp({type:"input_audio_buffer.clear"}))buffered=0;
   }else if(buffered>=ASR_RATE/5&&!committed){
    if(sendUp({type:"input_audio_buffer.commit"})){committed=true;buffered=0;}
   }
   return;
  }
  const pcm=binaryBytes(event.data);
  if(!pcm||!pcm.length||pcm.length%2||pcm.length>MAX_FRAME_BYTES){protocolError();return;}
  // PCM is real time, not an accelerated arbitrary upload tunnel. A four-second
  // burst margin permits device jitter/recovery, never unlimited buffered audio.
  const elapsed=Math.max(0,deps.now()-started);
  if(bytes+pcm.length>ASR_RATE*2*maxAudioSeconds){
   protocolError("paid_quota_exhausted");return;
  }
  if(bytes+pcm.length>ASR_RATE*2*(Math.min(SESSION_MS/1000,elapsed/1000+4))){
   protocolError("audio_rate_exceeded");return;
  }
  if(sendUp({type:"input_audio_buffer.append",audio:pcm.toString("base64")})){
   bytes+=pcm.length;buffered+=pcm.length;pcmFrameCount++;lastAudio=deps.now();
  }
 }
 function upstreamMessage(event){
  if(ended)return;
  if(typeof event.data!=="string"||event.data.length>MAX_EVENT_BYTES){uncertain=true;finish(1011,"upstream_protocol");return;}
  let frame;try{frame=JSON.parse(event.data);}catch(_){uncertain=true;finish(1011,"upstream_protocol");return;}
  if(!object(frame)||typeof frame.type!=="string")return;
  if(frame.type==="session.updated"){
   if(!ready){
    ready=true;clearTimeout(connectTimer);
    sendClient({type:"ready",sampleRate:ASR_RATE,setupMs:elapsed(deps.metricNow(),setupStarted),...(admissionMs===null?{}:{admissionMs})});
   }
   return;
  }
  const id=typeof frame.item_id==="string"&&/^[a-zA-Z0-9_.:-]{1,200}$/.test(frame.item_id)?frame.item_id:null;
  if(["input_audio_buffer.speech_started","input_audio_buffer.speech_stopped","input_audio_buffer.committed"].includes(frame.type)){
   if(!id)return;
   if(frame.type==="input_audio_buffer.speech_stopped"&&!completed.has(id))rememberStop(id);
   if(frame.type==="input_audio_buffer.committed"){
    // A delayed/repeated ACK must not reset a later commit or re-open a
    // completed item. Only the first ACK for this item changes state.
    if(completed.has(id)||pending.has(id))return;
    rememberStop(id);pending.add(id);commitCount++;
    // Manual dispatch already cleared the submitted buffer. Samples arriving
    // while its ACK is in flight belong to the next buffer, not that turn.
    if(settings.mode==="vad")buffered=0;
    committed=false;
   }
   if(pending.size>256){uncertain=true;finish(1011,"upstream_receipt_limit");return;}
   const previous=frame.previous_item_id;
   const linked=frame.type==="input_audio_buffer.committed"&&(previous===null||
    typeof previous==="string"&&/^[a-zA-Z0-9_.:-]{1,200}$/.test(previous));
   sendClient({type:frame.type,item_id:id,...(linked?{previous_item_id:previous}:{})});
   return;
  }
  if(frame.type==="conversation.item.input_audio_transcription.completed"){
   if(!id||completed.has(id))return;
   if(typeof frame.transcript!=="string"||frame.transcript.length>32000||!Number.isFinite(frame.usage?.seconds)||frame.usage.seconds<0||frame.usage.seconds>SESSION_MS/1000){
    uncertain=true;wsError(client,"invalid_transcript_receipt");finish(1011,"upstream_protocol");return;
   }
   completed.add(id);const acknowledged=pending.delete(id);finalCount++;billed+=frame.usage.seconds;
   // If a provider sends the first terminal without its ACK, that receipt
   // itself resolves the outstanding commit. A known ACK does not.
   if(!acknowledged&&settings.mode==="manual")committed=false;
   const stop=stoppedAt.get(id);stoppedAt.delete(id);
   // Do not release a later outstanding manual commit when an earlier
   // transcription completes. The provider ACK, not the final transcript,
   // owns that transition.
   // The set remains bounded by the session audio envelope (min provider turn 100ms).
   if(completed.size>18000){uncertain=true;finish(1011,"upstream_receipt_limit");return;}
   // Don't echo arbitrary provider object fields, headers, or diagnostics.
   sendClient({type:frame.type,item_id:id,transcript:frame.transcript,usage:{seconds:frame.usage.seconds},
    ...(stop===undefined?{}:{finalizationMs:elapsed(deps.metricNow(),stop)}),commitCount,finalCount,pcmFrameCount});
   return;
  }
  if(frame.type==="conversation.item.input_audio_transcription.failed"||frame.type==="error"){
   const code=safeCode(frame.error?.code);
   if(id){
    if(completed.has(id))return;
    const acknowledged=pending.delete(id);completed.add(id);stoppedAt.delete(id);
    if(!acknowledged&&settings.mode==="manual")committed=false;
   }else committed=false;
   sendClient({type:frame.type,...(id?{item_id:id}:{}),code});
   if(/quota_exhausted|insufficient_quota|no_allocation/.test(code)){
    Ilmu.shut(hold,"used_up");finish(1008,"paid_quota_exhausted",bytes===0);
   }
  }
 }
 function openUpstream(){
  if(downstreamOpen||ended)return;
  downstreamOpen=true;
  try{
   upstream=deps.connect(key);
   upstream.addEventListener("open",()=>{
    if(ended){wsClose(upstream);return;}
    const transcription={model:ASR_MODEL,...(settings.language==="auto"?{}:{language:settings.language})};
    // No paid repeated partial transcription; VAD start is already an immediate
    // interruption signal. Clients choose VAD or manual commit, never wire model.
    try{upstream.send(JSON.stringify({type:"session.update",session:{type:"transcription",audio:{input:{
     format:{type:"audio/pcm",rate:ASR_RATE},transcription,turn_detection:settings.mode==="vad"?{type:"server_vad",silence_duration_ms:500}:null
    }}}}));}catch(_){wsError(client,"voice_upstream_configuration");finish(1011,"voice_upstream_configuration",true);}
   });
   upstream.addEventListener("message",upstreamMessage);
   upstream.addEventListener("error",()=>{uncertain=bytes>0;wsError(client,"voice_upstream_error");finish(1011,"voice_upstream_error",bytes===0);});
   upstream.addEventListener("close",e=>{
    if(!ended){if(!ready||e.code!==1000||pending.size||committed){uncertain=bytes>0;wsError(client,"voice_upstream_closed");}
     finish(e.code===1000?1000:1011,"voice_upstream_closed",bytes===0);}
   });
  }catch(_){wsError(client,"voice_upstream_unavailable");finish(1011,"voice_upstream_unavailable",true);}
 }
 client.binaryType="arraybuffer";
 client.addEventListener("message",onClient);
 client.addEventListener("open",openUpstream);
 client.addEventListener("error",()=>{uncertain=bytes>0;finish(1011,"client_error",bytes===0);});
 client.addEventListener("close",()=>finish(1000,"client_closed",bytes===0));
 // A failed renewal is tried again; the lease outlasts two of them, and a late settlement stays correct.
 leaseTimer=setInterval(()=>{void Promise.resolve().then(()=>Credentials.run(event,()=>deps.renew(hold))).catch(()=>{});},ASR_RENEW_MS);
 connectTimer=setTimeout(()=>{wsError(client,"voice_upstream_timeout");finish(1011,"voice_upstream_timeout",bytes===0);},CONNECT_MS);
 sessionTimer=setTimeout(()=>{wsError(client,"voice_session_expired");finish(1000,"voice_session_expired");},Math.max(1,deadline-deps.now()));
 idleTimer=setInterval(()=>{if(deps.now()-lastAudio>=IDLE_MS){wsError(client,"voice_idle");finish(1000,"voice_idle");}},5000);
 if(client.readyState===1)openUpstream();
 return lifecycle;
}

export async function handleAsr(request,context,extra={}){
 const deps=defaultDeps(extra),event=identityEvent(request,context),ingress=deps.metricNow();
 if(request.method!=="GET"||request.headers.get("upgrade")?.toLowerCase()!=="websocket")return deny(426,"websocket_required");
 let settings,hold;
 try{
  settings=asrQuery(request);const who=await admit(request,event,deps);
  // A short lease that the open socket renews: after a crash the place is free again in minutes, not in half an hour.
  hold=await Credentials.run(event,()=>deps.reserve(ASR_MODEL,SESSION_MS/1000,deps.now()+ASR_LEASE_MS,undefined,who.key));
  if(request.signal.aborted)throw fail(499,"voice_cancelled");
  const {socket,response}=deps.upgrade(request);
  const lifetime=bridgeAsr(socket,settings,hold,event,{...deps,caller:who.key},elapsed(deps.metricNow(),ingress));
  // Keep ledger settlement alive until the socket closes. No artificial keepalive.
  try{context.waitUntil?.(lifetime);}catch(_){}
  return response;
 }catch(e){
  if(hold){hold.charged=false;await Credentials.run(event,()=>deps.settle(hold));}
  return safeError(e);
 }
}

function ttsInput(body){
 if(!object(body)||Object.keys(body).some(key=>!["text","voice","language","speed"].includes(key)))throw fail(400,"invalid_tts_request");
 const {text,voice=VOICES[0],language="auto",speed=1}=body;
 if(typeof text!=="string"||!text.trim())throw fail(400,"invalid_tts_text");
 const characters=[...text].length;
 if(characters>10000)throw fail(413,"tts_text_too_long");
 if(!VOICES.includes(voice)||!["auto","ms","en","id","zh","yue"].includes(language)||typeof speed!=="number"||!Number.isFinite(speed)||speed<.8||speed>1.2)
  throw fail(400,"invalid_tts_options");
 return {text,voice,language,speed,characters};
}
const encoder=new TextEncoder();
const BASE64="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/",EMPTY_PCM=Buffer.alloc(0);
// Exact canonical RFC 4648 check: an aligned PCM frame can be relayed
// unchanged, but syntax alone is insufficient (unused pad bits must be 0).
// Preserve the original strict rejection without decoding/re-encoding it.
function canonicalAudioLength(audio){
 if(typeof audio!=="string"||audio.length>MAX_EVENT_BYTES||!(/^[A-Za-z0-9+/]+={0,2}$/.test(audio))||audio.length%4)return 0;
 const pad=audio.endsWith("==")?2:audio.endsWith("=")?1:0;
 if(pad&&(BASE64.indexOf(audio[audio.length-1-pad])&((1<<(pad*2))-1)))return 0;
 return audio.length/4*3-pad;
}
function emit(value){return encoder.encode(JSON.stringify(value)+"\n");}
// Pull-based stream: every audio frame is bounded, terminal receipt explicit;
// downstream cancellation propagates to fetch rather than synthesizing in back.
async function* ttsEvents(input,hold,event,deps,signal){
 let reader,started=false,done=false;
 const dispatched=deps.metricNow();
 try{
  const reply=await deps.fetchImpl(TTS_URL,{method:"POST",headers:{Authorization:"Bearer "+String(deps.env.ILMU_API_KEY).trim(),"Content-Type":"application/json","Accept":"text/event-stream","X-ILMU-No-Capture":"true"},
    body:JSON.stringify({model:TTS_MODEL,input:input.text,voice:input.voice,language:input.language,speed:input.speed,sample_rate:TTS_RATE,stream_format:"sse",response_format:"pcm"}),signal,redirect:"error"});
  const upstreamHeaderMs=elapsed(deps.metricNow(),dispatched);
  if(!reply.ok){
   hold.charged=false;
   const why=await Ilmu.closes(TTS_MODEL,reply);
   if(why)Ilmu.shut(hold,why);
   void reply.body?.cancel().catch(()=>{});
   yield {type:"error",code:why?"paid_quota_exhausted":reply.status===429?"rate_limit_exceeded":"tts_upstream_rejected"};
   return;
  }
  if(!reply.body||!reply.headers.get("content-type")?.toLowerCase().startsWith("text/event-stream"))throw fail(502,"invalid_tts_stream");
  reader=reply.body.getReader();const decoder=new TextDecoder("utf-8",{fatal:true});let buffer="",carry=EMPTY_PCM;
  while(!done){
   const chunk=await reader.read();
   if(chunk.done)break;
   buffer+=decoder.decode(chunk.value,{stream:true});
   if(buffer.length>MAX_EVENT_BYTES*2)throw fail(502,"invalid_tts_stream");
   let end;
   while((end=buffer.indexOf("\n"))>=0){
    const line=buffer.slice(0,end).trim();buffer=buffer.slice(end+1);
    if(!line.startsWith("data:"))continue;
    if(line.length>MAX_EVENT_BYTES)throw fail(502,"invalid_tts_stream");
    const frame=JSON.parse(line.slice(5));
    if(frame?.type==="speech.audio.delta"){
     const audio=frame.audio;
     const length=canonicalAudioLength(audio);
     if(!length)throw fail(502,"invalid_tts_audio");
     // Normal aligned PCM is already the exact client wire value. Avoid both
     // redundant Buffer decode and canonical validation re-encode. Fragmented
     // samples retain the original carry/realignment path.
     let output=null;
     if(!carry.length&&length%2===0)output=audio;
     else{
      const pcm=Buffer.from(audio,"base64"),joined=carry.length?Buffer.concat([carry,pcm]):pcm;
      const aligned=joined.length-joined.length%2;
      carry=aligned===joined.length?EMPTY_PCM:joined.subarray(aligned);
      if(aligned)output=joined.subarray(0,aligned).toString("base64");
     }
     if(output){
      const timing=started?{}:{upstreamHeaderMs,upstreamFirstPcmMs:elapsed(deps.metricNow(),dispatched)};
      started=true;yield {type:"audio",audio:output,...timing};
     }
    }else if(frame?.type==="speech.audio.done"){
     const n=frame.usage?.input_characters;
     if(!started||carry.length||!Number.isSafeInteger(n)||n<1||n>10000)throw fail(502,"invalid_tts_receipt");
     hold.usage={input_characters:n};done=true;
     yield {type:"done",characters:n,completionMs:elapsed(deps.metricNow(),dispatched)};break;
    }else if(frame?.type==="error")throw fail(502,"tts_upstream_error");
   }
  }
  if(!done)yield {type:"error",code:"tts_incomplete"};
 }catch(e){if(!signal.aborted)yield {type:"error",code:safeCode(e?.reason||"tts_upstream_error")};}
 finally{
  void reader?.cancel().catch(()=>{});
  // If an admitted stream is interrupted without a receipt, keep its bounded
  // input reservation; a failed HTTP admission is explicitly uncharged.
  await Credentials.run(event,()=>deps.settle(hold));
 }
}
export async function handleTts(request,context,extra={}){
 const deps=defaultDeps(extra),event=identityEvent(request,context),ingress=deps.metricNow();
 if(request.method!=="POST")return deny(405,"post_required");
 if(new URL(request.url).search)return deny(400,"invalid_tts_request");
 let input,hold;
 try{
  event.body=await readNativeBody(request,MAX_TTS_BODY,8000);
  input=ttsInput(JSON.parse(event.body));
  await admit(request,event,deps);
  hold=await Credentials.run(event,()=>deps.reserve(TTS_MODEL,input.characters,deps.now()+SESSION_MS));
  if(request.signal.aborted)throw fail(499,"voice_cancelled");
 }catch(e){
  if(hold){hold.charged=false;await Credentials.run(event,()=>deps.settle(hold));}
  return e instanceof SyntaxError?deny(400,"invalid_tts_request"):safeError(e);
 }
 const admissionMs=elapsed(deps.metricNow(),ingress),controller=new AbortController();
 let settleLifetime;const lifetime=new Promise(resolve=>settleLifetime=resolve);
 const iterator=ttsEvents(input,hold,event,deps,controller.signal);
 let first=true,finished=false,iteratorStarted=false,closing=null,timer;
 function cleanup(){if(finished)return;finished=true;clearTimeout(timer);request.signal.removeEventListener("abort",stop);settleLifetime();}
 function finalize(){
  if(finished)return Promise.resolve();
  if(closing)return closing;
  controller.abort();
  closing=(async()=>{try{
   if(!iteratorStarted){hold.charged=false;await Credentials.run(event,()=>deps.settle(hold));}
   await iterator.return();
  }finally{cleanup();}})();
  return closing;
 }
 const stop=()=>{void finalize().catch(()=>{});};
 request.signal.addEventListener("abort",stop,{once:true});
 timer=setTimeout(stop,SESSION_MS);
 const stream=new ReadableStream({
  async pull(output){
   try{
    if(finished||closing){await closing;output.close();return;}
    if(first){first=false;output.enqueue(emit({type:"start",sampleRate:TTS_RATE,channels:1,admissionMs,requestedCharacters:input.characters}));return;}
    iteratorStarted=true;const next=await iterator.next();
    if(next.done){output.close();cleanup();return;}
    output.enqueue(emit(next.value));
    if(next.value.type==="done"||next.value.type==="error"){
     // Complete the generator/finally even if the client stops reading at the receipt.
     await iterator.return();output.close();cleanup();
    }
   }catch(_){try{await finalize();}finally{output.error(new Error("Voice stream interrupted"));}}
  },
  cancel(){return finalize();}
 });
 if(request.signal.aborted)stop();
 try{context.waitUntil?.(lifetime);}catch(_){}
 return new Response(stream,{headers:{"Content-Type":"application/x-ndjson; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}});
}
