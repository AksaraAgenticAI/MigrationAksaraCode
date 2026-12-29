import {randomUUID} from "node:crypto";
import main from "./aksara-native-chat.js";
import language from "./lib/app-language.js";
import Ilmu from "./lib/aksara-ilmu.js";
import * as blobs from "@netlify/blobs";
Ilmu.ledger.library=()=>blobs;
const {say,inLanguage}=language;
// Dedicated native transport; never imports the Web chat handler.
// NDJSON separates partial text from a committed final answer.
const ORIGIN="https://aksara-native-gateway.netlify.app";
const MAX_BODY=5400000;
// A buffered answer (code, function, research or JSON tasks) sends no delta until it is complete. Keep the
// connection observably alive so no intermediary closes an idle stream before the terminal frame. Clients
// ignore unknown frame types; a heartbeat is never treated as answer text.
export const HEARTBEAT_MS=8000;
// Netlify documents 60 seconds for a streaming function, but ended this site's at 30 without a word (measured
// 2026-12-27): no answer, no error, and nothing settled in ILMU's ledger. Raise the variable once Netlify allows more.
const limitMs=()=>{const seconds=Number(process.env.AKSARA_STREAM_LIMIT_SECONDS);return 1000*(seconds>=20&&seconds<=60?seconds:30);};
export async function readNativeBody(request,limit=MAX_BODY){
 if(!request.body)return "";
 const reader=request.body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
 const parts=[];let bytes=0;
 const error=(status,message)=>Object.assign(new Error(message),{status});
 const stop=()=>{void reader.cancel().catch(()=>{});};
 request.signal.addEventListener("abort",stop,{once:true});
 let timedOut=false;
 const timer=setTimeout(()=>{timedOut=true;stop();},30000);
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
async function stream(request,cloudflareAI=null,publicEvidence="",ownedPage=null,context=null){
 const ingressStarted=Date.now(),clientId=request.headers.get("X-Aksara-Request-Id");
 const requestId=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(clientId||"")?clientId:randomUUID();
 const gateway=context?.gateway;
 const runtime=gateway?"cloudflare":"netlify";
 const versionId=typeof gateway?.versionId==="string"&&/^[0-9a-f-]{36}$/i.test(gateway.versionId)?gateway.versionId:null;
 let inferenceBudgetMs=null,providerRemainingMs=null,transportObserver=null;
 const trace=(event,fields={})=>{
  if(event==="inference_budget")inferenceBudgetMs=fields.inferenceBudgetMs;
  if(event==="upstream_headers")providerRemainingMs=fields.remainingDeadlineMs;
  console.info("[aksara-stream]",{requestId,event,runtime,versionId,elapsedMs:Date.now()-ingressStarted,...fields});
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
 let body;try{body=await readNativeBody(request);}catch(e){return fail(e.status||400,e.status?e.message:say("The request body is not valid.","Badan permintaan tidak sah."));}
 const abort=new AbortController(),encoder=new TextEncoder();let cancelled=false,terminal=false,firstDelta=false;
 let resolveStop;
 const stopped=new Promise(resolve=>{resolveStop=resolve;});
 const stop=()=>{
  if(!terminal&&!abort.signal.aborted)trace("client_disconnect");
  abort.abort();resolveStop(null);
 };
 request.signal.addEventListener("abort",stop,{once:true});
 if(request.signal.aborted)stop();
 const frames=new ReadableStream({
  async start(controller){
   let lastWrite=Date.now(),heartbeat=null,settled=null,queued="",flushTimer=null,visibleSent=false;
   const flush=()=>{
    clearTimeout(flushTimer);flushTimer=null;
    const batch=queued;queued="";
    if(batch&&!cancelled&&!abort.signal.aborted){controller.enqueue(encoder.encode(batch));lastWrite=Date.now();}
   };
   const emit=value=>{
    if(cancelled||abort.signal.aborted)return;
    const line=JSON.stringify(value)+"\n";
    // Keep the first visible delta immediate. Later NDJSON lines can share
    // one encoded native stream chunk without changing protocol boundaries.
    if(gateway&&value.type==="delta"&&visibleSent){
     queued+=line;
     if(queued.length>=8192)flush();
     else if(flushTimer===null)flushTimer=setTimeout(()=>{try{flush();}catch(_){stop();}},20);
     return;
    }
    if(value.type==="delta")visibleSent=true;
    if(queued)flush();
    controller.enqueue(encoder.encode(line));lastWrite=Date.now();
   };
   const beat=()=>{heartbeat=setTimeout(()=>{
     if(cancelled||abort.signal.aborted)return;
     try{if(Date.now()-lastWrite>=HEARTBEAT_MS-100)emit({type:"ping"});}catch(_){return;}
     beat();
   },HEARTBEAT_MS);};
   try{
    if(abort.signal.aborted)return;
    emit({type:"start",version:1});
    beat();
    // Reserve platform/serialization overhead and account for request upload time; never trust a client deadline.
    const envelope=gateway?.streamLimitMs??limitMs();
    const ceiling=gateway?envelope:50000;
    const streamBudget=Math.max(1,Math.min(ceiling,envelope-1500-(Date.now()-ingressStarted)));
    const streamDeadline=Date.now()+Math.max(1,streamBudget-1500);
    trace("start",{streamBudget,envelopeMs:envelope});
    // A hard platform kill cannot produce a terminal frame. Send correlated,
    // bounded diagnostics before visible content, without declaring completion.
    // No request text, credentials or arbitrary upstream fields are included.
    if(gateway)transportObserver=(event,fields)=>emit({type:"transport",requestId,runtime,versionId,
      envelopeMs:envelope,streamBudgetMs:streamBudget,inferenceBudgetMs,providerRemainingMs,
      ...(event==="upstream_headers"&&fields.provider==="ilmu"&&Object.hasOwn(Ilmu.MODELS,fields.model)
        ?{attemptProvider:"ilmu",attemptModel:fields.model}:{} )});
    let timeout;
    timeout=setTimeout(()=>{
      terminal=true;trace("gateway_timeout",{streamBudget});
      emit({type:"error",status:504,code:"STREAM_INTERRUPTED",interruption:"timeout",error:"The provider did not finish within the gateway streaming time limit. Your message is kept; tap Retry.",retryAfterSeconds:3});
      stop();
    },streamBudget);
    let response,bookkeeping=null;
    const answer=main.handler({aiBinding:cloudflareAI,publicEvidence,ownedPage,httpMethod:"POST",headers:Object.fromEntries(request.headers),body,
      signal:abort.signal,streamDeadline,gateway,onProviderTiming:trace,afterAnswer:work=>{bookkeeping=work;},
      onStage:phase=>{trace("stage",{phase});emit({type:"stage",phase});},
      onDelta:text=>{
       if(!firstDelta){firstDelta=true;trace("first_delta");}
       emit({type:"delta",text});
      }});
    // The app closes the connection as soon as it has the final frame, and Stop closes it at any time. What was spent is still written.
    settled=answer.catch(()=>{}).then(()=>bookkeeping);
    context?.waitUntil?.(settled);
    try{response=await Promise.race([answer,stopped]);}
    finally{clearTimeout(timeout);}
    if(!response)return;
    const data=JSON.parse(response.body||"{}");
    terminal=true;
    trace("terminal",{status:response.statusCode,
     partialReason:["gateway_deadline","provider_output_limit","session_limit","unknown"].includes(data.partialReason)?data.partialReason:null,
     interruption:["timeout","upstream"].includes(data.interruption)?data.interruption:null,
     handoff:data.nativeAction?.action==="deep_research"?"deep_research":data.nativeAction?"other":null});
    if(response.statusCode>=400)emit({type:"error",status:response.statusCode,...data});
    else emit({type:"done",...data,gatewayTransport:{requestId,runtime,versionId,envelopeMs:envelope,streamBudgetMs:streamBudget,
     inferenceBudgetMs,providerRemainingMs,elapsedMs:Date.now()-ingressStarted}});
   }catch(_){if(!terminal&&!abort.signal.aborted){terminal=true;trace("gateway_error");}try{emit({type:"error",status:502,code:"STREAM_INTERRUPTED",error:"The gateway could not complete the answer. Tap Retry."});}catch(_){}}
   finally{
    clearTimeout(heartbeat);try{flush();}catch(_){stop();}
    // The answer is out. The function may be ended with the stream, so the ledger is written before it closes, within bounds.
    let limit;
    await Promise.race([settled,new Promise(resolve=>{limit=setTimeout(resolve,3000);})]);clearTimeout(limit);
    request.signal.removeEventListener("abort",stop);
    if(!cancelled){try{controller.close();}catch(_){}}
   }
  },
  cancel(){cancelled=true;stop();}
 });
 return new Response(frames,{headers});
}
