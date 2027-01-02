import {randomUUID} from "node:crypto";
import main from "./aksara-native-chat.js";
import language from "./lib/app-language.js";
import Ilmu from "./lib/aksara-ilmu.js";
import Auth from "./lib/aksara-auth.js";
import Device from "./lib/aksara-device.js";
import Usage from "./lib/aksara-public-usage.js";
import * as blobs from "@netlify/blobs";
Ilmu.ledger.library=()=>blobs;
const {say,inLanguage}=language;
// Dedicated native transport; never imports the Web chat handler.
// NDJSON separates partial text from a committed final answer.
const ORIGIN="https://aksara-native-gateway.netlify.app";
const MAX_BODY=5400000;
// Owner confirmed this site now uses the credit-based Free plan. Native
// Functions have a documented 60s maximum; absence of an override therefore
// uses 60s, not the historical 30s application deadline. A malformed explicit
// override retains the conservative bound rather than silently extending it.
export const functionEnvelopeMs=(env=process.env)=>{
 const configured=env.AKSARA_STREAM_LIMIT_SECONDS;
 if(configured===undefined||configured==="")return 60000;
 const seconds=Number(configured);
 return 1000*(Number.isSafeInteger(seconds)&&seconds>=20&&seconds<=60?seconds:30);
};
const maxQueuedBytes=4*1024*1024;
// Netlify Server can legitimately be silent during an accepted reasoning turn.
// Keep the existing Android 165s inactivity watchdog useful; a tiny transport
// frame only during downstream silence is not inference output or a retry.
export const SERVER_IDLE_HEARTBEAT_MS=45000;
export async function readNativeBody(request,limit=MAX_BODY,timeoutMs=30000){
 if(!request.body)return "";
 const reader=request.body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
 const parts=[];let bytes=0;
 const error=(status,message)=>Object.assign(new Error(message),{status});
 const stop=()=>{void reader.cancel().catch(()=>{});};
 request.signal.addEventListener("abort",stop,{once:true});
 let timedOut=false;
 const timer=setTimeout(()=>{timedOut=true;stop();},Math.max(1,timeoutMs));
 try{
  if(request.signal.aborted)throw error(499,say("The request was cancelled.","Permintaan dibatalkan."));
  while(true){
   const {done,value}=await reader.read();
   if(timedOut)throw error(408,say("The request took too long to arrive.","Had masa membaca permintaan dicapai."));
   if(request.signal.aborted)throw error(499,say("The request was cancelled.","Permintaan dibatalkan."));
   if(done)break;
   bytes+=value.byteLength;
   if(bytes>limit)throw error(413,say("The request is too large.","Permintaan terlalu besar."));
   parts.push(decoder.decode(value,{stream:true}));
  }
  parts.push(decoder.decode());
  return parts.join("");
 }catch(e){stop();throw e;}
 finally{clearTimeout(timer);request.signal.removeEventListener("abort",stop);reader.releaseLock();}
}
export default (request,...grants)=>inLanguage(request.headers,()=>stream(request,...grants));
/** An answer that a person asked for counts once; a step Aksara takes on its own, or an action that is still to run, does not. */
async function count(body,response,headers){
 const data=response?.statusCode===200?JSON.parse(response.body||"{}"):{};
 if(!data.reply||data.nativeAction||data.provider==="aksara_local")return;
 const asked=JSON.parse(body);
 if(asked.nativePlan?.purpose==="chat"&&asked.nativeSynthesis!==true){
  const who=await Auth.resolve({headers});
  await Usage.record("answers",who.key);
  if(Auth.configured())await Device.tally(who.trust?"registered":who.installation?"older":"none");
 }
}
// Only the separately admitted Server adapter selects a long-running runtime.
export function netlifyServerStream(request,context,preview=false){
 return inLanguage(request.headers,()=>stream(request,null,"",null,context,preview?"netlify-server-preview":"netlify-server"));
}
async function stream(request,cloudflareAI=null,publicEvidence="",ownedPage=null,context=null,serverRuntime=null){
 const ingressStarted=Date.now(),clientId=request.headers.get("X-Aksara-Request-Id");
 const requestId=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(clientId||"")?clientId:randomUUID();
 const runtime=serverRuntime||"netlify",envelopeMs=serverRuntime?1800000:functionEnvelopeMs(),platformDeadline=ingressStarted+envelopeMs;
 const boundedId=value=>typeof value==="string"&&/^[a-zA-Z0-9_-]{1,80}$/.test(value)?value:null;
 const versionId=boundedId(context?.deploy?.id||process.env.DEPLOY_ID);
 const platformRequestId=boundedId(context?.requestId);
 const deploymentRevision=/^[a-f0-9]{40}$/i.test(process.env.COMMIT_REF||"")?process.env.COMMIT_REF:null;
 let inferenceBudgetMs=null,providerRemainingMs=null,transportObserver=null;
 // Voice-only diagnostics: actual observed ILMU HTTP dispatches, not audio
 // chunk count, estimated provider billing, client network RTT or reasoning.
 let voice=false,dispatchAt=null,gatewayAdmissionMs=null,upstreamFirstTextMs=null,upstreamCompleteMs=null,upstreamDispatchCount=0;
 const trace=(event,fields={})=>{
  const now=Date.now();
  if(event==="inference_budget"){inferenceBudgetMs=fields.inferenceBudgetMs;voice=fields.voiceTurn===true;}
  if(voice&&event==="upstream_dispatch"&&fields.provider==="ilmu"){
   dispatchAt=now;gatewayAdmissionMs=Math.max(0,now-ingressStarted);upstreamDispatchCount++;
   upstreamFirstTextMs=null;upstreamCompleteMs=null;
  }
  if(event==="upstream_headers"){
   providerRemainingMs=fields.remainingDeadlineMs;
   // Never associate a fallback's answer/terminal with the ILMU attempt.
   if(voice&&fields.provider!=="ilmu"){dispatchAt=null;gatewayAdmissionMs=null;upstreamFirstTextMs=null;upstreamCompleteMs=null;}
  }
  if(voice&&dispatchAt!==null&&fields.provider==="ilmu"){
   if(event==="upstream_first_text"&&upstreamFirstTextMs===null)upstreamFirstTextMs=Math.max(0,now-dispatchAt);
   if(event==="upstream_terminal")upstreamCompleteMs=Math.max(0,now-dispatchAt);
  }
  console.info("[aksara-stream]",{requestId,platformRequestId,runtime,versionId,deploymentRevision,event,elapsedMs:Date.now()-ingressStarted,...fields});
  if(event==="inference_budget"||event==="upstream_headers")transportObserver?.(event,fields);
 };
 const origin=process.env.ALLOWED_ORIGIN||ORIGIN;
 const headers={"Access-Control-Allow-Origin":origin,"Access-Control-Allow-Methods":"POST, OPTIONS",
  "Access-Control-Allow-Headers":"Content-Type, X-Aksara-Request-Id","Content-Type":"application/x-ndjson; charset=utf-8",
  "Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Vary":"Origin","X-Aksara-Request-Id":requestId};
 const fail=(status,error)=>Response.json({error},{status,headers:{...headers,"Content-Type":"application/json; charset=utf-8"}});
 if(request.method==="OPTIONS")return new Response(null,{status:204,headers});
 if(request.method!=="POST")return fail(405,say("Use POST.","Gunakan POST."));
 if(request.headers.get("origin")&&request.headers.get("origin")!==origin)return fail(403,say("This origin is not allowed.","Origin tidak dibenarkan."));
 if(Number(request.headers.get("content-length")||0)>MAX_BODY)return fail(413,say("The request is too large.","Permintaan terlalu besar."));
 trace("ingress",{envelopeMs});
 let body;try{body=await readNativeBody(request,MAX_BODY,Math.min(serverRuntime?10000:30000,platformDeadline-Date.now()-3000));}
 catch(e){trace("body_rejected",{status:e.status||400});return fail(e.status||400,e.status?e.message:say("The request body is not valid.","Badan permintaan tidak sah."));}
 trace("body_received");
 const abort=new AbortController(),encoder=new TextEncoder();let cancelled=false,terminal=false,firstDelta=false;
 let resolveStop,heartbeatTimer=null;
 const stopped=new Promise(resolve=>{resolveStop=resolve;});
 const stop=reason=>{
  if(!terminal&&!abort.signal.aborted)trace(typeof reason==="string"?reason:"client_disconnect");
  clearTimeout(heartbeatTimer);heartbeatTimer=null;
  abort.abort();resolveStop(null);
 };
 request.signal.addEventListener("abort",stop,{once:true});
 if(request.signal.aborted)stop();
 const frames=new ReadableStream({
  async start(controller){
   let settled=null,queued="",flushTimer=null,visibleSent=false,lastEnqueuedAt=Date.now();
   let deltaCount=0,visibleChars=0,firstDeltaMs=null,lastDeltaMs=null,maxDeltaGapMs=0;
   const osMemory=()=>{const {rss,heapUsed}=process.memoryUsage();return {rssBytes:rss,heapUsedBytes:heapUsed};};
   // Bound unread output; never silently drop frames or replay an admitted request.
   const enqueue=line=>{
    if(cancelled||abort.signal.aborted)return;
    const bytes=encoder.encode(line);
    if(controller.desiredSize!==null&&controller.desiredSize<bytes.byteLength){
     cancelled=true;stop("downstream_backpressure");
     controller.error(new Error("Downstream reader exceeded queue budget"));return;
    }
    controller.enqueue(bytes);if(serverRuntime)lastEnqueuedAt=Date.now();
   };
   const flush=()=>{
    clearTimeout(flushTimer);flushTimer=null;
    const batch=queued;queued="";
    if(batch&&!cancelled&&!abort.signal.aborted){enqueue(batch);}
   };
   const emit=value=>{
    if(cancelled||abort.signal.aborted)return;
    const line=JSON.stringify(value)+"\n";
    // Keep the first visible delta immediate. Later NDJSON lines can share
    // one encoded native stream chunk without changing protocol boundaries.
    if(value.type==="delta"&&visibleSent){
     queued+=line;
     if(queued.length>=8192)flush();
     else if(flushTimer===null)flushTimer=setTimeout(()=>{try{flush();}catch(_){stop("gateway_write_failure");}},20);
     return;
    }
    if(value.type==="delta")visibleSent=true;
    if(queued)flush();
    enqueue(line);
   };
   // One timer per Server request, not one timer per model delta. The next
   // check is relative to the last actual downstream byte enqueue (including
   // stage/transport frames). No heartbeat for active streams or Functions.
   const heartbeat=()=>{
    heartbeatTimer=null;
    if(!serverRuntime||terminal||cancelled||abort.signal.aborted)return;
    const idle=Date.now()-lastEnqueuedAt;
    if(idle>=SERVER_IDLE_HEARTBEAT_MS){
     try{emit({type:"ping"});}catch(_){stop("gateway_write_failure");return;}
    }
    if(!terminal&&!cancelled&&!abort.signal.aborted)
     heartbeatTimer=setTimeout(heartbeat,Math.max(1,SERVER_IDLE_HEARTBEAT_MS-(Date.now()-lastEnqueuedAt)));
   };
   try{
    if(abort.signal.aborted)return;
    emit({type:"start",version:1});
    if(serverRuntime)heartbeatTimer=setTimeout(heartbeat,SERVER_IDLE_HEARTBEAT_MS);
    // The verified operator envelope is authoritative. Transport-only idle
    // pings never reset the deadline or count as model output.
    const streamBudget=Math.max(1,platformDeadline-Date.now()-1500);
    const streamDeadline=Date.now()+Math.max(1,streamBudget-1500);
    trace("start",{streamBudget,envelopeMs,...osMemory()});
    const transport=()=>({requestId,runtime,versionId,deploymentRevision,envelopeMs,streamBudgetMs:streamBudget,
      inferenceBudgetMs,providerRemainingMs,elapsedMs:Date.now()-ingressStarted,
      ...(voice?{upstreamDispatchCount,...(gatewayAdmissionMs===null?{}:{gatewayAdmissionMs}),
       ...(upstreamFirstTextMs===null?{}:{upstreamFirstTextMs}),...(upstreamCompleteMs===null?{}:{upstreamCompleteMs})}:{})});
    emit({type:"transport",...transport()});
    transportObserver=(event,fields)=>emit({type:"transport",...transport(),
      ...(event==="upstream_headers"&&fields.provider==="ilmu"&&Object.hasOwn(Ilmu.MODELS,fields.model)
        ?{attemptProvider:"ilmu",attemptModel:fields.model}:{} )});
    let timeout;
    timeout=setTimeout(()=>{
      terminal=true;trace("gateway_timeout",{streamBudget,deltaCount,firstDeltaMs,lastDeltaMs,maxDeltaGapMs});
      emit({type:"error",status:504,code:"STREAM_INTERRUPTED",interruption:"timeout",error:"The provider did not finish within the gateway streaming time limit. Your message is kept; tap Retry.",retryAfterSeconds:3,gatewayTransport:transport()});
      stop();
    },streamBudget);
    let response,bookkeeping=null;
    const requestHeaders=Object.fromEntries(request.headers);
    // Netlify supplies the client identity; never use a caller-supplied
    // x-nf-client-connection-ip on the new long-running route.
    if(serverRuntime)requestHeaders["x-nf-client-connection-ip"]=context.ip;
    const answer=main.handler({aiBinding:cloudflareAI,publicEvidence,ownedPage,httpMethod:"POST",path:new URL(request.url).pathname,headers:requestHeaders,body,
      signal:abort.signal,streamDeadline,streamEnvelopeMs:envelopeMs,streamRuntime:runtime,onProviderTiming:trace,afterAnswer:work=>{bookkeeping=work;},
      onStage:phase=>{trace("stage",{phase});emit({type:"stage",phase});},
      onDelta:text=>{
       const elapsed=Date.now()-ingressStarted;
       if(!firstDelta){firstDelta=true;firstDeltaMs=elapsed;trace("first_delta");}
       if(lastDeltaMs!==null)maxDeltaGapMs=Math.max(maxDeltaGapMs,elapsed-lastDeltaMs);
       lastDeltaMs=elapsed;deltaCount++;visibleChars+=text.length;
       emit({type:"delta",text});
      }});
    // The app closes the connection as soon as it has the final frame, and Stop closes it at any time. What was spent is still written.
    settled=answer.catch(()=>{}).then(()=>bookkeeping);
    context?.waitUntil?.(Promise.all([settled,answer.then(reply=>count(body,reply,requestHeaders)).catch(()=>{})]));
    try{response=await Promise.race([answer,stopped]);}
    finally{clearTimeout(timeout);}
    if(!response)return;
    const data=JSON.parse(response.body||"{}");
    terminal=true;
    trace("terminal",{status:response.statusCode,deltaCount,visibleChars,firstDeltaMs,lastDeltaMs,maxDeltaGapMs,...osMemory(),
     partialReason:["gateway_deadline","provider_output_limit","session_limit","unknown"].includes(data.partialReason)?data.partialReason:null,
     interruption:["timeout","upstream"].includes(data.interruption)?data.interruption:null,
     handoff:data.nativeAction?.action==="deep_research"?"deep_research":data.nativeAction?"other":null});
    if(response.statusCode>=400)emit({type:"error",status:response.statusCode,...data,gatewayTransport:transport()});
    else emit({type:"done",...data,gatewayTransport:transport()});
   }catch(_){if(!terminal&&!abort.signal.aborted){terminal=true;trace("gateway_error");}try{emit({type:"error",status:502,code:"STREAM_INTERRUPTED",error:"The gateway could not complete the answer. Tap Retry."});}catch(_){}}
   finally{
    clearTimeout(heartbeatTimer);heartbeatTimer=null;
    try{flush();}catch(_){stop("gateway_write_failure");}
    // The answer is out. The function may be ended with the stream, so the ledger is written before it closes, within bounds.
    const settlementWindow=Math.min(3000,platformDeadline-Date.now()-250);
    if(settlementWindow>0){
     let limit;
     await Promise.race([settled,new Promise(resolve=>{limit=setTimeout(resolve,settlementWindow);})]);clearTimeout(limit);
    }
    trace("stream_closed",{terminal,deltaCount,firstDeltaMs,lastDeltaMs});
    request.signal.removeEventListener("abort",stop);
    if(!cancelled){try{controller.close();}catch(_){}}
   }
  },
  cancel(){cancelled=true;stop();}
 },{highWaterMark:maxQueuedBytes,size:chunk=>chunk.byteLength});
 return new Response(frames,{headers});
}
