"use strict";
const {say}=require("./app-language");
// Shared bounds keep complete recent turns where possible and explicitly mark omissions.
function boundedText(value,limit=32000){
 const text=typeof value==="string"?value.trim():"";
 if(text.length<=limit)return text;
 const marker="\n[... bahagian tengah dipendekkan kerana had konteks; minta petikan asal jika perlu ...]\n";
 if(limit<=marker.length)return text.slice(-limit);
 const room=Math.max(0,limit-marker.length),head=Math.ceil(room*.6);
 return text.slice(0,head)+marker+text.slice(-(room-head));
}
// Native context is already admitted and individually bounded by the chat gateway.
// The envelope is the sum of its current question and section character ceilings,
// plus room for each trusted wrapper. It is NOT a claimed model context window.
const NATIVE_QUESTION_MAX=32000+[1800,4500,6000,1800,1500,1500,8000,4000,1500,40000,64000,24000,16000,4000].reduce((a,b)=>a+b+512,0);
function providerQuestion(value){
 if(typeof value!=="string"||value.length>NATIVE_QUESTION_MAX)
  throw Object.assign(new Error("Native composed context exceeds admitted envelope"),{status:400,reason:"native_context_envelope"});
 // Do not head/tail truncate a composed native question: this can remove
 // the user's request or untrusted-data delimiters and silently lose context.
 return value;
}
function boundedHistory(value,budget=120000){
 if(!Array.isArray(value))return [];
 const rows=value.slice(-24).filter(m=>m&&(m.role==="user"||m.role==="assistant")&&typeof m.content==="string"&&m.content.trim());
 const result=[];
 for(let i=rows.length-1;i>=0&&budget>0;i--){
  const content=boundedText(rows[i].content,Math.min(32000,budget));
  result.unshift({role:rows[i].role,content});budget-=content.length;
 }
 // A truncated window should not start with an orphan assistant turn.
 if(result.length>1&&result[0].role==="assistant")result.shift();
 return result;
}
function requestControl(timeoutMs,parent){
 const controller=new AbortController();
 const abort=()=>controller.abort(parent?.reason);
 if(parent?.aborted)abort();else parent?.addEventListener("abort",abort,{once:true});
 let timer=setTimeout(()=>controller.abort(),Math.max(1,timeoutMs));
 return {signal:controller.signal,extend(ms){
  if(controller.signal.aborted)return;
  clearTimeout(timer);timer=setTimeout(()=>controller.abort(),Math.max(1,ms));
 },close(){clearTimeout(timer);parent?.removeEventListener("abort",abort);}};
}
// Resolves with whether the provider sent its terminal [DONE] marker. A failure the provider reported or caused
// inside its own response is marked `conclusive`: that response is over. A broken connection is not marked,
// because the provider may still be working on the request.
async function readSSE(body,consume,{signal=null,afterTerminal=null,graceMs=200}={}){
 const reader=body.getReader(),decoder=new TextDecoder(),separator=/\r?\n\r?\n/g;let buffer="",terminalDeadline=null,marked=false;
 // Adapter streams (including an in-process Workers binding) are not
 // necessarily coupled to fetch's AbortSignal. Explicitly unblock their read.
 let wakeAbort;
 const abort=()=>wakeAbort?.(null);
 const checkAbort=()=>{if(signal?.aborted)throw new DOMException("Dihentikan","AbortError");};
 signal?.addEventListener("abort",abort,{once:true});
 const oversized=()=>new Error(say("The AI stream is too long.","Aliran AI melebihi had."));
 const block=text=>{
  // Ordinary provider tokens are one SSE data line. Do not allocate four
  // intermediate arrays for every one; retain the complete multiline path.
  const data=text.startsWith("data:")&&!text.includes("\n")?text.slice(5).trimStart():
   text.split(/\r?\n/).filter(l=>l.startsWith("data:")).map(l=>l.slice(5).trimStart()).join("\n");
  if(data==="[DONE]"){marked=true;return false;}
  if(!data)return true;
  let parsed;try{parsed=JSON.parse(data);}catch(_){throw Object.assign(new Error(say("The AI stream is not valid.","Aliran AI tidak sah.")),{reason:"malformed_stream",conclusive:true});}
  // ILMU names the failure in [code] and gives the status it would have answered with in [ilmu_status].
  if(parsed.error)throw Object.assign(new Error("Aliran AI terhenti."),{status:Number(parsed.error.ilmu_status)||Number(parsed.error.code)||502,reason:"provider_error",
   errorType:String(parsed.error.code||"").replace(/[^a-z0-9_-]/gi,"").slice(0,45),conclusive:true});
  try{return consume(parsed)!==false;}
  catch(error){if(error?.name!=="AbortError")error.conclusive=true;throw error;}
 };
 try{
  while(true){
   checkAbort();
   let timer,frame;
   if(terminalDeadline===null&&afterTerminal?.())terminalDeadline=Date.now()+Math.max(0,graceMs);
   const read=reader.read();
   const races=[read];
   if(signal)races.push(new Promise(resolve=>{wakeAbort=resolve;}));
   if(terminalDeadline!==null)races.push(new Promise(resolve=>{timer=setTimeout(()=>resolve(null),Math.max(0,terminalDeadline-Date.now()));}));
   try{frame=races.length===1?await read:await Promise.race(races);}
   catch(error){
    checkAbort();
    // A transport close after a validated finish cannot invalidate the
    // answer merely because optional trailing usage did not arrive.
    if(terminalDeadline!==null)break;
    throw error;
   }
   finally{wakeAbort=null;clearTimeout(timer);}
   checkAbort();
   if(frame===null)break; // optional usage must never hold a completed answer open
   const {value,done}=frame;
   // All complete separators from the old buffer were consumed on the previous read.
   // Revisit only its last three characters (a CRLF/CRLF separator is at most four).
   separator.lastIndex=Math.max(0,buffer.length-3);
   buffer+=done?decoder.decode():decoder.decode(value,{stream:true});
   // Fetch may coalesce many small, well-formed events into a large chunk.
   // Keep the existing per-event/incomplete-frame safety bound; do not treat
   // a transport chunk containing complete independent events as one event.
   let match,start=0;
   while((match=separator.exec(buffer))!==null){
    checkAbort();if(match.index-start>1000000)throw oversized();
    if(block(buffer.slice(start,match.index))===false)return marked;
    start=separator.lastIndex;
   }
   if(start)buffer=buffer.slice(start);
   if(buffer.length>1000000)throw oversized();
   if(done){if(buffer.trim())block(buffer);break;}
  }
  return marked;
 }finally{
  signal?.removeEventListener("abort",abort);
  // cancel() closes pending reads synchronously but the adapter's own
  // teardown promise may never settle. It must not gate terminal delivery.
  try{void reader.cancel().catch(()=>{});}finally{reader.releaseLock();}
 }
}
// Bound decoded bytes before parsing, including chunked or compressed responses. Cancelling is never waited for: one half of a
// cloned response settles it only when the other half has been read or cancelled too.
async function readBoundedJson(response,maxBytes=2000000){
 if(!Number.isSafeInteger(maxBytes)||maxBytes<1)throw new RangeError("Invalid response budget");
 const body=response.body;
 const oversized=()=>Object.assign(new Error("Provider response exceeds byte budget"),{status:502,reason:"response_too_large"});
 if(Number(response.headers?.get("content-length"))>maxBytes){void body?.cancel().catch(()=>{});throw oversized();}
 if(!body)throw new Error("Empty provider response");
 const reader=body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
 let bytes=0,text="";
 try{
  while(true){
   const {value,done}=await reader.read();if(done)break;
   bytes+=value.byteLength;if(bytes>maxBytes)throw oversized();
   text+=decoder.decode(value,{stream:true});
  }
  text+=decoder.decode();
  try{return JSON.parse(text);}catch(_){throw Object.assign(new Error("Provider response is not valid JSON"),{status:502,reason:"malformed_response",conclusive:true});}
 }finally{void reader.cancel().catch(()=>{});reader.releaseLock();}
}
// Measure the first actual adapter message set after shaping, excluding images,
// tool schemas, wire overhead and subsequent calls. Numeric metadata only.
function dispatchTextMetrics(messages,historyCount){
 const bytes=value=>Buffer.byteLength(typeof value==="string"?value:"","utf8");
 const content=m=>typeof m.content==="string"?bytes(m.content):Array.isArray(m.content)?m.content.reduce((n,p)=>n+(p?.type==="text"?bytes(p.text):0),0):0;
 const systemBytes=messages.filter(m=>m.role==="system").reduce((n,m)=>n+content(m),0);
 const turns=messages.filter(m=>m.role!=="system");
 const history=turns.slice(0,historyCount),question=turns.slice(historyCount);
 const historyBytes=history.reduce((n,m)=>n+content(m),0),questionBytes=question.reduce((n,m)=>n+content(m),0);
 return {systemBytes,questionBytes,historyBytes,historyTurns:history.length,totalTextBytes:systemBytes+historyBytes+questionBytes,scope:"selected_route_text_only_excludes_wire_tools_media_and_internal_calls"};
}
// Each negotiated envelope matches that APK's encrypted session capacity (UTF-16 units).
// Unnegotiated older APKs still receive their original 40,000-unit envelope.
const LEGACY_REPLY_CHARS=40000,SESSION_REPLY_CHARS=100000,LONG_REPLY_CHARS=512000;
// Explicit negotiation keeps installed envelope-v2 clients within the archive size they know.
const nativeReplyLimit=version=>version===3?LONG_REPLY_CHARS:version===2?SESSION_REPLY_CHARS:LEGACY_REPLY_CHARS;
function replyPrefix(text,limit){
 let end=Math.min(text.length,limit);
 if(end<text.length&&end>0&&/[\uD800-\uDBFF]/.test(text[end-1]))end--;
 return text.slice(0,end);
}
// Text of an OpenAI-compatible `content`: a string, or typed parts that read as one text. Reasoning parts are left out.
function visibleContent(content){
 if(typeof content==="string")return content;
 return Array.isArray(content)?content.filter(p=>p?.type==="text"&&typeof p.text==="string").map(p=>p.text).join(""):"";
}
function finalizeReply(text,limit,partial=false,format="default"){
 if(format==="json"&&(partial||text.length>limit))throw Object.assign(new Error("Structured reply exceeds output envelope or is incomplete"),{status:502,reason:"output_limit"});
 if(text.length<=limit&&!partial)return {reply:text,partial:false};
 const marker=say("\n\n[The time, output or session limit was reached; the answer is incomplete.]","\n\n[Had masa, output atau sesi dicapai; jawapan belum lengkap.]");
 return {reply:replyPrefix(text,limit-marker.length)+marker,partial:true};
}
/** An answer that is still being written this close to the end is closed properly, as an incomplete one that is kept. */
const CLOSING_MS=1000;
const timeIsUp=deadline=>deadline-Date.now()<CLOSING_MS;
module.exports={timeIsUp,LEGACY_REPLY_CHARS,SESSION_REPLY_CHARS,LONG_REPLY_CHARS,nativeReplyLimit,replyPrefix,finalizeReply,visibleContent,boundedText,boundedHistory,requestControl,readSSE,readBoundedJson,dispatchTextMetrics,providerQuestion,NATIVE_QUESTION_MAX};
