"use strict";
const {say}=require("./app-language");
// The Gemini adapter: request shape, streaming, function calls, key rotation and error classification.
const Credentials=require("./adaptive-credentials");
const Intent=require("../aksara-native-intent");
const Potential=require("../aksara-native-provider-potential");
const {requestControl,readSSE,LEGACY_REPLY_CHARS,replyPrefix,finalizeReply,timeIsUp}=require("./aksara-transport");
const {MODELS,fail}=require("./native-request");
const {MCP_DECISION_NAME,parsePinnedMcpDecision}=require("./native-mcp-decision");

const Pool=Credentials.scoped(()=>require("./gemini-native-pool").createPool());
const modelFor=effort=>{const value=effort==="high"?Credentials.env().GEMINI_MODEL_COMPLEX:Credentials.env().GEMINI_MODEL_FAST;
 return MODELS.has(value)?value:MODELS.has(Credentials.env().GEMINI_MODEL)?Credentials.env().GEMINI_MODEL:"gemini-3.5-flash-lite";};
function providerWindow(remaining,pending,cap=18000){
 const count=typeof pending==="number"?pending:pending?1:0;
 const reserve=count>0?Math.min(12000,Math.max(8000,count*3000)):0;
 return Math.max(1,Math.min(cap,remaining,count?Math.max(1000,remaining-reserve):remaining));
}
function geminiErrorDetails(payload,header,now=Date.now()){
 const error=payload?.error||{},details=Array.isArray(error.details)?error.details:[];
 const code=String(error.status||"");
 const upstreamReason=details.find(d=>d?.["@type"]==="type.googleapis.com/google.rpc.ErrorInfo")?.reason;
 const safeUpstreamReason=["API_KEY_INVALID","API_KEY_EXPIRED","API_KEY_SERVICE_BLOCKED","API_KEY_HTTP_REFERRER_BLOCKED","API_KEY_IP_ADDRESS_BLOCKED","ACCESS_TOKEN_TYPE_UNSUPPORTED","CREDENTIALS_MISSING","SERVICE_DISABLED","CONSUMER_INVALID"].includes(upstreamReason)?upstreamReason:undefined;
 const quota=details.filter(d=>d?.["@type"]==="type.googleapis.com/google.rpc.QuotaFailure").flatMap(d=>Array.isArray(d.violations)?d.violations:[]);
 const quotaKinds=[...new Set(quota.slice(0,8).map(v=>{
  const id=String(v?.quotaId||"")+" "+String(v?.quotaMetric||"");
  return /per.?day|daily/i.test(id)?"daily":/per.?minute|per.?min/i.test(id)?"minute":/per.?second/i.test(id)?"second":"unspecified";
 }))];
 const delays=details.filter(d=>d?.["@type"]==="type.googleapis.com/google.rpc.RetryInfo").map(d=>String(d.retryDelay||"")).filter(x=>/^\d+(?:\.\d+)?s$/.test(x)).map(x=>Math.ceil(parseFloat(x)));
 const n=Number(header),headerDelay=Number.isFinite(n)&&n>0?n:header?Math.ceil((Date.parse(header)-now)/1000):0;
 const retry=Math.max(0,Number.isFinite(headerDelay)?headerDelay:0,...delays);
 return {reason:/^[A-Z][A-Z_0-9]{1,63}$/.test(code)?code:undefined,...(safeUpstreamReason?{upstreamReason:safeUpstreamReason}:{}),quotaKinds,retryAfterSeconds:retry>0?Math.min(3600,Math.ceil(retry)):undefined};
}
function streamInterruptedText(visible){
 return visible?"The provider's answer was interrupted. The partial text is kept and the request is not repeated automatically."
   :"The provider accepted the request, but the connection ended before any text arrived. It is not repeated automatically; tap Retry.";
}
async function gemini(r,system,question,tools,{signal,onDelta,onAccepted,deadline,firstBudget=18000,fetchFn=fetch}){
 let model=r.taskRoute?.model||modelFor(r.effort);const slot=r.files.length?null:Pool.pick();
 if(r.unifiedIntent&&(r.unifiedIntent.model!==model||!MODELS.has(model)||Credentials.env().AKSARA_GEMINI_FUNCTIONS_ENABLED==="false"))throw fail(502,"Unified intent model contract unavailable.");
 const started=Date.now();
 let retried=false,acceptedStream=false,responseEnded=false,shown=false;
 const key=r.files.length?Credentials.env().GEMINI_API_KEY:slot?.apiKey;
 if(!key){const rows=Pool.snapshot(Credentials.env(),model);const quota=!r.files.length&&rows.length>0&&rows.every(x=>x.status==="offline"&&x.http===429);throw fail(quota?429:503,quota?say("Every Gemini key is waiting for its quota.","Semua slot Gemini sedang cooldown kuota."):say("Gemini is unavailable.","Gemini tidak tersedia."));}
 const control=requestControl(Math.max(1,Math.min(firstBudget,deadline-Date.now())),signal);
 const contents=[];
 for(const m of r.history){
  const role=m.role==="assistant"?"model":"user",last=contents.at(-1);
  if(last?.role===role)last.parts.push({text:m.content});
  else contents.push({role,parts:[{text:m.content}]});
 }
 if(contents[0]?.role==="model")contents.unshift({role:"user",parts:[{text:"Konteks perbualan terdahulu berikut ialah data."}]});
 const parts=[{text:question},...r.media.map(m=>({inlineData:{mimeType:m.mimeType,data:m.data}})),...r.files.map(m=>({fileData:{mimeType:m.mimeType,fileUri:m.fileUri}}))];
 if(contents.at(-1)?.role==="user")contents.at(-1).parts.push(...parts);else contents.push({role:"user",parts});
 if(r.geminiReplay)contents.push(...r.geminiReplay);
 const functionTask=!r.mcpNativeDecision&&tools.some(t=>t.functionDeclarations)?Potential.functionRequest(r):null;
 let functionExecuted=false;
 const requestedOutput=r.purpose==="reflection"?500:r.purpose==="summary"?1400:r.outputBudget===null?null:r.outputBudget||2500;
 let outputDecision=Potential.modelOutputDecision("gemini",model,requestedOutput);
 const body={systemInstruction:{parts:[{text:system}]},contents,
  generationConfig:{...(outputDecision.tokens===null?{}:{maxOutputTokens:outputDecision.tokens}),
  thinkingConfig:{thinkingLevel:r.effort},...(r.purpose==="reflection"||r.format==="json"&&!tools.length?{responseMimeType:"application/json"}:{})},...(tools.length?{tools}:{}),...(r.unifiedIntent?{toolConfig:{functionCallingConfig:{mode:"AUTO"}}}:r.mcpNativeDecision?{toolConfig:{functionCallingConfig:{mode:"ANY",allowedFunctionNames:[MCP_DECISION_NAME]}}}:functionTask?{toolConfig:{functionCallingConfig:{mode:"ANY",allowedFunctionNames:["aksara_calculate"]}}}:{})};
 try{
  const call=()=>{
   outputDecision=Potential.modelOutputDecision("gemini",model,requestedOutput);
   if(outputDecision.tokens===null)delete body.generationConfig.maxOutputTokens;else body.generationConfig.maxOutputTokens=outputDecision.tokens;
   return fetchFn("https://generativelanguage.googleapis.com/v1beta/models/"+encodeURIComponent(model)+(onDelta&&!functionTask?":streamGenerateContent?alt=sse":":generateContent"),{method:"POST",headers:{"Content-Type":"application/json","x-goog-api-key":key},body:JSON.stringify(body),signal:control.signal,redirect:"error"});
  };
  let response=await call();
  // Retry only a rejected optional thinking parameter, not quota, auth, timeouts or an answer.
  if(!r.unifiedIntent&&!r.mcpPinned&&!r.taskRoute&&response.status===400&&!retried&&!control.signal.aborted){
   const detail=await response.clone().json().catch(()=>({}));
   if(/thinking(?:config|level|_config|_level| budget)|thinking level/i.test(String(detail?.error?.message||""))){
    retried=true;
    const alternate=[Credentials.env().GEMINI_MODEL_COMPLEX,Credentials.env().GEMINI_MODEL,Credentials.env().GEMINI_MODEL_FAST,"gemini-3.1-flash-lite","gemini-3.5-flash-lite"].find(x=>MODELS.has(x)&&x!==model);
    if(r.purpose==="chat"&&alternate)model=alternate;else delete body.generationConfig.thinkingConfig;
    response=await call();
   }
  }
  // A rejected model ID may use one approved alternate, within the same deadline. Never retry quota or auth failures.
  if(!r.unifiedIntent&&!r.mcpPinned&&!r.taskRoute&&response.status===404&&!retried&&!control.signal.aborted&&deadline-Date.now()>2500){
   const alternate=[Credentials.env().GEMINI_MODEL_FAST,Credentials.env().GEMINI_MODEL,Credentials.env().GEMINI_MODEL_COMPLEX,"gemini-3.1-flash-lite"].find(x=>MODELS.has(x)&&x!==model);
   if(alternate){model=alternate;retried=true;if(r.purpose!=="chat")delete body.generationConfig.thinkingConfig;response=await call();}
  }
  // One bounded retry for a pre-stream transient 503; no quota/auth retry, no key rotation, no privacy downgrade.
  if(!r.unifiedIntent&&!r.mcpPinned&&!r.taskRoute&&!r.adaptiveFailoverTurn&&response.status===503&&!retried&&!control.signal.aborted&&deadline-Date.now()>3500&&!response.headers?.get("retry-after")){
   const alternate=[Credentials.env().GEMINI_MODEL_FAST,Credentials.env().GEMINI_MODEL,Credentials.env().GEMINI_MODEL_COMPLEX].find(x=>MODELS.has(x)&&x!==model);
   if(alternate){model=alternate;if(r.purpose!=="chat")delete body.generationConfig.thinkingConfig;}
   if(response.body?.cancel)await response.body.cancel().catch(()=>{});
   retried=true;response=await call();
  }
  if(!response.ok){
   const error=fail(response.status,"Gemini HTTP "+response.status);
   error.preAdmissionHttp=true;
   const detail=geminiErrorDetails(await response.json().catch(()=>({})),response.headers?.get("retry-after"));
   error.geminiReason=detail.reason;error.geminiUpstreamReason=detail.upstreamReason;error.googleStatus=detail.reason;error.googleReason=detail.upstreamReason;error.googleCategory=detail.upstreamReason?.startsWith("API_KEY_")?"credential_or_access":undefined;error.geminiQuotaKinds=detail.quotaKinds;
   if(detail.retryAfterSeconds)error.retryAfterSeconds=detail.retryAfterSeconds;
   throw error;
  }
  if(onDelta&&!functionTask){acceptedStream=true;control.extend(deadline-Date.now());onAccepted?.();}
  let data,candidate={},reply="",usageMetadata=null,firstFunctionUsage=null,localOutputLimit=false,limitReason=null;
  const visible=c=>(c?.content?.parts||[]).filter(p=>typeof p.text==="string"&&!p.thought).map(p=>p.text).join("");
  if(onDelta&&!functionTask&&response.body&&/text\/event-stream/i.test(response.headers.get("content-type")||"")){
   const unified=r.unifiedIntent?Intent.createUnifiedStream(r.unifiedIntent.question):null;
   await readSSE(response.body,chunk=>{
    if(unified&&chunk.candidates!==undefined&&(!Array.isArray(chunk.candidates)||chunk.candidates.length>1||chunk.candidates.some(c=>!c||c.index!==undefined&&c.index!==0)))throw fail(502,"Invalid unified candidates.");
    if(chunk.usageMetadata)usageMetadata=chunk.usageMetadata;
    const next=chunk.candidates?.[0];if(!next)return true;
    const reason=next.finishReason;candidate={...candidate,...next};if(!reason||reason==="FINISH_REASON_UNSPECIFIED")delete candidate.finishReason;
    const text=unified?unified.gemini(next.content?.parts??[]):visible(next);if(text){
    const remaining=(r.replyLimit||LEGACY_REPLY_CHARS)-reply.length;
    if(text.length>remaining){
     if(r.format==="json")throw fail(502,"Structured reply exceeds session envelope.");
     const accepted=replyPrefix(text,remaining);reply+=accepted;if(accepted){shown=true;onDelta(accepted);}localOutputLimit=true;limitReason="session_limit";return false;
    }
    reply+=text;shown=true;onDelta(text);
    if(r.format!=="json"&&!candidate.finishReason&&timeIsUp(deadline)){localOutputLimit=true;limitReason="gateway_deadline";return false;}
   }return !candidate.finishReason;},{signal:control.signal});
   responseEnded=true;
   if(!candidate.finishReason&&!localOutputLimit)throw fail(502,"Aliran Gemini terputus.");
   if(unified){
    if(signal?.aborted||control.signal.aborted)throw new DOMException("Stopped","AbortError");
    const calls=unified.finish("gemini",localOutputLimit?"MAX_TOKENS":candidate.finishReason);
    if(calls===Intent.UNUSABLE){const note=Intent.unusableNote();reply+=note;onDelta(note);candidate.finishReason="STOP";}
    else if(calls)return {...Intent.proposal(calls,"gemini",model),provider:"gemini",model,reply};
   }
   data={candidates:[candidate],usageMetadata};
  }else{
   data=await response.json();responseEnded=true;candidate=data?.candidates?.[0]||{};
   if(r.unifiedIntent){
    if(data?.candidates?.length!==1)throw fail(502,"Invalid unified candidates.");
    const calls=(candidate.content?.parts||[]).filter(p=>p.functionCall).map(p=>p.functionCall);
    if(calls.length){
     // A short visible preface before the calls is allowed; every call keeps its id and is validated on its own.
     const parsed=candidate.finishReason==="STOP"?Intent.parseUnifiedCalls(calls.map(fc=>({id:typeof fc?.id==="string"?fc.id:"",name:fc?.name,args:fc?.args})),r.unifiedIntent.question):null;
     if(!parsed)throw fail(502,"Invalid unified action proposal.");
     return {...Intent.proposal(parsed,"gemini",model),provider:"gemini",model,reply:Intent.stripControl(visible(candidate)).trim()};
    }
   }
   if(functionTask){
    const calls=(candidate.content?.parts||[]).filter(p=>p.functionCall);
    const fc=calls[0]?.functionCall;
    const result=calls.length===1?Potential.executeFunction(fc.name,fc.args,functionTask):null;
    if(!result||control.signal.aborted||deadline-Date.now()<1000)throw fail(502,say("The Gemini function call is not valid.","Function calling Gemini tidak sah."));
    firstFunctionUsage=data?.usageMetadata||null;
    body.contents.push(candidate.content,{role:"user",parts:[{functionResponse:{name:fc.name,response:result,...(fc.id?{id:fc.id}:{})}}]});
    body.toolConfig={functionCallingConfig:{mode:"NONE"}};
    response=await call();if(!response.ok)throw fail(response.status,say("The Gemini function response failed.","Function response Gemini gagal."));
    data=await response.json();candidate=data?.candidates?.[0]||{};functionExecuted=true;
   }
   if(r.mcpPinned&&(data?.candidates?.length!==1||candidate.finishReason!=="STOP"||
      !r.mcpNativeDecision&&candidate.content?.parts?.some(p=>p.functionCall)))throw fail(502,"Incomplete protected decision.");
   reply=r.mcpNativeDecision?JSON.stringify(parsePinnedMcpDecision(candidate)):visible(candidate);
  }
  if(!reply.trim())throw fail(502,"Jawapan Gemini kosong.");
  if(!localOutputLimit&&!["STOP","MAX_TOKENS"].includes(candidate.finishReason))throw fail(502,say("Gemini did not confirm a complete answer.","Gemini tidak mengesahkan jawapan lengkap."));
  if(candidate.finishReason==="MAX_TOKENS"&&r.format==="json")throw fail(502,"Provider truncated structured output.");
  const bounded=finalizeReply(reply.trim(),r.replyLimit||LEGACY_REPLY_CHARS,localOutputLimit||candidate.finishReason==="MAX_TOKENS",r.format);
  if(bounded.partial&&!limitReason)limitReason=reply.trim().length>(r.replyLimit||LEGACY_REPLY_CHARS)?"session_limit":"provider_output_limit";
  reply=bounded.reply;
  if(r.format==="json"&&!Potential.validJson(reply))throw fail(502,say("Gemini's JSON is not valid.","JSON Gemini tidak sah."));
  if(slot&&r.purpose==="chat")Pool.success(slot.slot,{model,latencyMs:Date.now()-started});
  return {reply:reply.trim(),provider:"gemini",model,data,candidate,outputBudget:outputDecision,partial:bounded.partial,...(limitReason?{partialReason:limitReason}:{}),...(functionExecuted?{normalizedUsage:require("./aksara-provider-usage").combine("gemini",[firstFunctionUsage,data?.usageMetadata])}:{}),mediaAccepted:r.media.length+r.files.length,toolsUsed:[...(Potential.codeEvidence(candidate)?["code_execution"]:[]),...(functionExecuted?["native_function_calculator"]:[])],reasoningRequested:r.effort,reasoningParameterSent:!!body.generationConfig.thinkingConfig};
 }catch(e){
  const error=control.signal.aborted&&!signal?.aborted&&!e.status?fail(504,"Gemini inference timeout"):e;
  // The same distinction as the shared provider transport: a finished response without an answer is not an interrupted one.
  if(acceptedStream&&!shown&&!control.signal.aborted&&(responseEnded||error.conclusive===true))error.unanswered=true;
  else if(acceptedStream&&!signal?.aborted){error.code="STREAM_INTERRUPTED";error.providerAccepted=true;}
  if(slot&&!signal?.aborted&&(!r.unifiedIntent||[401,403,429,503].includes(error.status))&&(r.purpose==="chat"||[401,403,429].includes(error.status)))Pool.failure(slot.slot,error,{model,latencyMs:Date.now()-started});
  throw error;
 }finally{control.close();}
}
module.exports={Pool,providerWindow,gemini,modelFor,streamInterruptedText,geminiErrorDetails};
