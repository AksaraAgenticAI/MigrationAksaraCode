"use strict";
const Credentials=require("./lib/adaptive-credentials");
/*
 * Aksara Native provider transport: isolated routing state and prompt delivery.
 * Reuse canonical shared identity independently of provider.
 * No automatic paid model fallback: OpenRouter uses free-only routing.
 * Groq requires explicit confirmation of an account's free tier.
 */
const {boundedHistory,boundedText,requestControl,readSSE,readBoundedJson,dispatchTextMetrics,providerQuestion,LEGACY_REPLY_CHARS,SESSION_REPLY_CHARS,LONG_REPLY_CHARS,finalizeReply,visibleContent,replyPrefix,timeIsUp}=require("./lib/aksara-transport");
const Registry=require("./aksara-native-model-registry-v5");
// Attribution header only; deployments may override it without code changes.
function openRouterReferer(){return String(Credentials.env().OPENROUTER_REFERER||"").trim()||String(Credentials.env().ALLOWED_ORIGIN||"").trim()||"https://aksara-native-gateway.netlify.app";}
const Mesh=require("./aksara-adaptive-mesh");
const Brain=require("./aksara-shared-brain");
const Capabilities=require("./aksara-capabilities");
const Potential=require("./aksara-native-provider-potential");
const Intent=require("./aksara-native-intent");
const Ilmu=require("./lib/aksara-ilmu");
const naraStreamRejected=Credentials.scoped(()=>new Map(),{observations:true});
function cooldownUntil(id){return Registry.cooldownUntil(id);}
function naraStreamingAllowed(model,now=Date.now()){return (naraStreamRejected.get(model)||0)<=now;}
const freeQuotaFailures=Credentials.scoped(()=>new Map(),{observations:true}); // 402: real upstream free-quota exhaustion, not a 15-second outage.
const FREE_QUOTA_RECHECK_MS=15*60*1000;
const routingState=Credentials.scoped(()=>({recentOpenRouter:{model:"",at:0},recentWorkersAI:{model:"",at:0}}));
 // Real replies only, never synthetic status.
 // Genuine chat answer only.
function rankProviders(available,task,prefer="",qualityFirst=false){
 return Registry.select(available,{task,thinking:qualityFirst?"high":"low",prefer});
}

const PROVIDERS=[
 {id:"groq",key:"GROQ_API_KEY",allow:"GROQ_FREE_CONFIRMED",url:"https://api.groq.com/openai/v1/chat/completions",model:"openai/gpt-oss-120b"},
 {id:"workers_ai",key:null,allow:null,url:null,model:"@cf/zai-org/glm-4.7-flash"},
 {id:"openrouter",key:"OPENROUTER_API_KEY",allow:null,url:"https://openrouter.ai/api/v1/chat/completions",model:"openrouter/free"},
 ...Mesh.NEW_PROVIDERS,
 Ilmu.PROVIDER
];
// OpenRouter chooses from its current free chat-model pool; no stale hardcoded model list.
const classifierModel=model=>/(?:guard|moderation|classifier|safety)/i.test(String(model||""));
function classifierReply(text){
 const value=String(text||"").replace(/\*\*/g,"").trim();
 return /^(?:(?:user|response)\s+safety\s*:\s*(?:safe|unsafe|unknown|not safe|n\/a)[.\s]*)+$/i.test(value);
}
function singleChoice(data){
 const choices=data?.choices;
 if(!Array.isArray(choices)||choices.length!==1||!choices[0]||
    choices[0].index!==undefined&&choices[0].index!==0)
  throw Object.assign(new Error("Ambiguous provider reply"),{status:502,reason:"ambiguous_choices"});
 return choices[0];
}
function validateChatReply(text,model){
 if(classifierModel(model)||classifierReply(text))throw Object.assign(new Error("Provider returned classification metadata instead of a chat answer"),{status:502});
}
function openRouterBody(body,effort="low"){
 // Keep the full free chat pool for casual replies; reserve reasoning for hard tasks.
 delete body.models;
 body.model="openrouter/free";
 if(effort==="high")body.reasoning={effort:"high",exclude:true};
 else delete body.reasoning;
 return body;
}
const safeMessage=text=>boundedText(text,60000);
// Cloudflare native binding: share the complete Aksara identity and bounded history.
async function runWorkersAI(ai,model,body,signal){
 if(!ai||typeof ai.run!=="function")throw Object.assign(Error("Workers AI binding unavailable"),{status:503});
 // The original fixed 2200-token ceiling slowed short answers: preserve
 // richer budgets for deep tasks, but don't fund long hidden reasoning on greetings.
 if(model===require("./aksara-cloudflare-rest").VISION_MODEL){
  const user=body.messages[body.messages.length-1],parts=user?.content;
  const images=Array.isArray(parts)?parts.filter(p=>p?.type==="image_url"):[];
  if(images.length!==1||parts.some(p=>!["text","image_url"].includes(p?.type))||body.tools||body.stream)
   throw Object.assign(Error("Workers AI vision requires one inline image"),{status:400});
  const messages=[...body.messages.slice(0,-1),{role:"user",content:parts.filter(p=>p.type==="text").map(p=>p.text).join("\n")}];
  const result=await ai.run(model,{messages,image:images[0].image_url.url,...(Number.isSafeInteger(body.max_tokens)&&body.max_tokens>0?{max_tokens:body.max_tokens}:{}),stream:false},{signal});
  const text=result?.response??result?.choices?.[0]?.message?.content;
  if(typeof text!=="string"||!text.trim()||result?.model&&result.model!==model)throw Object.assign(Error("Workers AI vision response unavailable"),{status:502});
  return Response.json({model,usage:result?.usage||null,choices:[{message:{content:text},finish_reason:result?.choices?.[0]?.finish_reason||"stop"}]});
 }
 const effort=body.reasoning_effort==="high"?"high":body.reasoning_effort==="medium"?"medium":"low";
 // Reasoning effort does not cap visible output. Use the admitted limit unchanged, or the provider default.
 let output;
 try{output=await ai.run(model,{messages:body.messages,temperature:body.temperature,
  ...(Number.isSafeInteger(body.max_tokens)&&body.max_tokens>0?{max_completion_tokens:body.max_tokens}:{}),stream:!!body.stream,
  // Cloudflare GLM model schema: enable_thinking, not reasoning_effort,
  // is the authoritative switch. Avoid hidden reasoning on lightweight turns.
  chat_template_kwargs:{enable_thinking:effort==="high",clear_thinking:true},
  store:false,...(body.tools?{tools:body.tools,tool_choice:body.tool_choice,parallel_tool_calls:body.tools.some(t=>t?.function?.name==="aksara_propose_native_action")}:{}),...(body.response_format?{response_format:body.response_format}:{})},{signal});}
 catch(err){
  // Only a bounded classification, never provider raw errors, prompts or API keys.
  const message=String(err?.message||"").toLowerCase();
  const fields=["gateway","billing","quota","rate limit","credit","neurons","thinking","template","max_completion_tokens","store","model","invalid","timeout","capacity"];
  err.fieldIssue=fields.find(x=>message.includes(x))||"other";
  err.errorType=String(err?.name||"Error").replace(/[^a-z0-9_-]/gi,"").slice(0,35);
  throw err;
 }
 if(body.stream){
  if(!output||typeof output.getReader!=="function")throw Object.assign(Error("Workers AI stream unavailable"),{status:502});
  return new Response(output,{headers:{"content-type":"text/event-stream"}});
 }
 return Response.json(output?.choices?.length?output:{
  model,usage:output?.usage||null,choices:[{message:{content:output?.response||""},finish_reason:"stop"}]});
}

function envEnabled(name){return String(Credentials.env()[name]||"").trim().toLowerCase()==="true";}
function configured(cloudflareAI=null){
 const sharedEnabled=envEnabled("AKSARA_FREE_FALLBACKS");
 return PROVIDERS.filter(p=>p.id===Ilmu.ID?Ilmu.ready():sharedEnabled||Credentials.revision(p.id)!=="default").filter(p=>p.id==="workers_ai"
  ? !!(cloudflareAI&&typeof cloudflareAI.run==="function")
  : (p.key===null||!!Credentials.env()[p.key])&&(p.allow===null||Credentials.env()[p.allow]==="true"));
}
function enabled(cloudflareAI=null){return configured(cloudflareAI).length>0;}
function quotaKind(message){
 const text=String(message||"");
 if(/per[-_ ]day|daily|tokensperday|requestsperday|free-models-per-day/i.test(text))return "daily";
 if(/per[-_ ]min|tokensperminute|requestsperminute|\bTPM\b|\bRPM\b/i.test(text))return "minute";
 return "unspecified";
}
function retrySeconds(response,fallback=30){
 const value=response?.headers?.get?.("retry-after");
 if(!value)return fallback;
 const seconds=Number(value);
 return Number.isFinite(seconds)?Math.max(1,Math.ceil(seconds)):Math.max(1,Math.ceil((Date.parse(value)-Date.now())/1000))||fallback;
}
function availability(cloudflareAI=null){
 return configured(cloudflareAI).map(p=>({provider:p.id,retryAfterSeconds:Math.max(0,Math.ceil((cooldownUntil(p.id)-Date.now())/1000))}));
}
function retryAfterSeconds(fallback=3,cloudflareAI=null){
 const providers=availability(cloudflareAI);
 // Zero means ready now. Filtering it out would wait for a slower, failed
 // provider even though another one has already recovered.
 return providers.length?Math.max(1,Math.min(...providers.map(p=>p.retryAfterSeconds))):fallback;
}
// Classifier detection concerns only the leading prefix. The old loop
// normalized the entire growing answer on every token (quadratic work).
// Track exactly the same Markdown-bold pairs, leading whitespace, and
// case-insensitive prefix across frame boundaries, then stop inspecting.
function classifierPrefixGuard(){
 const prefixes=["user safety:","response safety:"];
 let normalized="",pendingStar=false,state="pending";
 const consume=value=>{
  if(!normalized&&!value.trim())return;
  normalized+=value.toLowerCase();
  if(prefixes.some(prefix=>normalized.startsWith(prefix)))state="blocked";
  else if(!prefixes.some(prefix=>prefix.startsWith(normalized)))state="allowed";
 };
 return delta=>{
  if(state!=="pending")return state;
  for(const c of delta){
   if(pendingStar){
    pendingStar=false;
    if(c==="*")continue;
    consume("*");
    if(state!=="pending")break;
   }
   if(c==="*"){pendingStar=true;continue;}
   consume(c);
   if(state!=="pending")break;
  }
  return state;
 };
}
function errorToCooldown(status){
 return status===429?60000:status>=500||status===408?20000:status===401||status===403||status===404?300000:15000;
}
async function resolveMediaRoute(provider,media,files,{signal,format="default"}={}){
 const check=Potential.mediaWireAdmission(provider.id,media,files);
 if(!check.eligible)return {provider:provider.id,...check};
 const {adapter,inline}=check;
 if(adapter.wire==="native_parts")return {provider:provider.id,eligible:true,wire:adapter.wire};
 let model=null;
 if(adapter.catalogue==="free")model=Potential.inlineMediaModel(await freeCatalog(),inline.modalities,format);
 else if(adapter.catalogue==="ilmu")model={id:Ilmu.modelFor({picture:true,structured:format==="json"})};
 else if(adapter.catalogue==="workers_vision")model=media.length===1&&inline.modalities.every(m=>["text","image"].includes(m))?{id:require("./aksara-cloudflare-rest").VISION_MODEL}:null;
 else if(adapter.catalogue==="documented_vision")model=inline.modalities.every(m=>["text","image"].includes(m))?{id:"qwen/qwen3.8-27b"}:null;
 else if(adapter.catalogue==="admitted_free"&&inline.modalities.every(m=>["text","image"].includes(m))){
  const id=Registry.selectNaraModel("medium",false,false,true);if(id)model={id};
 }else if(adapter.catalogue==="admitted_free"||adapter.catalogue==="selected_metadata"){
  const catalog=(await Potential.discoverModels({providers:[provider],signal})).find(x=>x.id===provider.id);
  const admitted=adapter.catalogue==="admitted_free"?Mesh.NARA_MODELS.filter(id=>Registry.naraEligible(id,false,false)):[provider.model];
  model=Potential.selectedMediaModel(catalog,admitted,inline.modalities);
 }
 if(!model)return {provider:provider.id,eligible:false,reason:"compatible_model_unverified"};
 return {provider:provider.id,eligible:true,wire:adapter.wire,model,policy:adapter.catalogue};
}
async function evaluateMediaPool(ids,media,files,{cloudflareAI=null,geminiConfigured=false,signal,format="default"}={}){
 const available=configured(cloudflareAI);
 return Promise.all(ids.map(async id=>{
  const provider=available.find(p=>p.id===id)||(Potential.mediaWire(id)?.wire==="native_parts"&&geminiConfigured?{id}:null);
  if(!provider)return {provider:id,eligible:false,reason:"not_configured"};
  try{return await resolveMediaRoute(provider,media,files,{signal,format});}catch(e){if(signal?.aborted)throw e;return {provider:id,eligible:false,reason:"capability_discovery_unavailable"};}
 }));
}
async function complete({system,history,question,maxTokens=1500,timeoutMs=5500,bufferedTimeoutMs=timeoutMs,deadline=Date.now()+15000,signal,onDelta,onAccepted,skip=[],only=null,reasoningLevel="medium",task="general",prefer="",reaction=false,firstResponseDeadline=deadline,systemPrefix="",mediaImages=[],mediaInputs=[],cloudflareAI=null,webIntent=null,synthetic=false,observeRuntime=true,format="default",functionTask=null,allowAlternateEndpoint=false,attachIdentity=true,pinnedMcp=null,admittedMediaRoute=null,taskRoute=null,taskInference=false,textSuffix=false,replyLimit=LEGACY_REPLY_CHARS,unifiedIntent=null,firstTextDeadline=0,ownSearch=false}){
 if(unifiedIntent&&(!Array.isArray(only)||only.length!==1||pinnedMcp||functionTask||taskRoute||taskInference||webIntent||format!=="default"||mediaInputs.length||mediaImages.length||typeof unifiedIntent.model!=="string"||typeof unifiedIntent.question!=="string"))throw new Error("Invalid unified intent dispatch");
 if(textSuffix&&(!taskRoute||!taskInference||taskRoute.planTakeover===true||webIntent||functionTask||ownSearch))throw new Error("Invalid closed text continuation");
 if(taskRoute&&(!taskInference||!Array.isArray(only)||only.length!==1||only[0]!==taskRoute.provider||onDelta||allowAlternateEndpoint))
  throw new Error("Invalid project model selection");
 const hasInlineMedia=Array.isArray(mediaInputs)&&mediaInputs.length>0;
 const inline=hasInlineMedia?Potential.inlineMediaParts(mediaInputs):null;
 replyLimit=[SESSION_REPLY_CHARS,LONG_REPLY_CHARS].includes(replyLimit)?replyLimit:LEGACY_REPLY_CHARS;
 if(!Array.isArray(mediaInputs)||hasInlineMedia&&(!inline||pinnedMcp||functionTask||mediaImages.length||
    !Array.isArray(only)||!only.length))
  return {error:"unsupported_media",attempts:[]};
 if(pinnedMcp&&(!Array.isArray(only)||only.length!==1||only[0]!==pinnedMcp.provider||functionTask||onDelta||history?.length||webIntent||!Array.isArray(mediaImages)||mediaImages.length>3||attachIdentity||allowAlternateEndpoint))
  throw new Error("Invalid isolated selection");
 const images=Array.isArray(mediaImages)?mediaImages.slice(0,3).filter(x=>
   x&&["image/jpeg","image/png","image/webp"].includes(x.mimeType)&&
   typeof x.data==="string"&&x.data.length<=4800000&&/^[A-Za-z0-9+/]+={0,2}$/.test(x.data)):[];
 if(Array.isArray(mediaImages)&&mediaImages.length!==images.length)return {error:"unsupported_media",attempts:[]};
 const admittedQuestion=providerQuestion(question);
 const imageContent=inline?[{type:"text",text:admittedQuestion},...inline.parts]:images.length?[
  {type:"text",text:admittedQuestion},
  ...images.map(x=>({type:"image_url",image_url:{url:"data:"+x.mimeType+";base64,"+x.data}}))
 ]:null;
 const messages=[
  {role:"system",content:safeMessage(!synthetic&&attachIdentity?Brain.attach(system):system)},
  ...(Array.isArray(history)?history.slice(-24).filter(m=>m&&["user","assistant"].includes(m.role)&&typeof m.content==="string").map(m=>({role:m.role,content:m.content.slice(0,32000)})):boundedHistory(history,images.length?18000:30000)),
  {role:"user",content:imageContent||admittedQuestion}
 ];
 const attempts=[];
 const available=configured(cloudflareAI);
 // Rank admitted providers by observed performance.
 const ordered=rankProviders(available,task,prefer,reasoningLevel==="high").filter(p=>
  (!images.length||Potential.imageProvider(p.id))&&(!inline||Potential.mediaWireAdmission(p.id,mediaInputs,[]).eligible)&&
  (!Array.isArray(only)||only.includes(p.id)));
 // Only explicitly consented images reach allowlisted vision providers.
 const failedProviders=new Set();
 const candidates=ordered.flatMap(p=>p.id==="nararouter"&&!pinnedMcp&&!taskRoute&&!unifiedIntent&&!inline&&!images.length&&!functionTask?Registry.orderNaraModels(reasoningLevel).map(naraCandidate=>({...p,naraCandidate})):[p]);
 for(const provider of candidates){
  let naraModel=provider.id==="nararouter"?(provider.naraCandidate|| (pinnedMcp?
   (Registry.naraEligible(pinnedMcp.model,true,false)?pinnedMcp.model:null):
   taskRoute?(Registry.naraEligible(taskRoute.model,!!functionTask,false)?taskRoute.model:null):unifiedIntent?(Registry.naraEligible(unifiedIntent.model,true,false)?unifiedIntent.model:null):Registry.selectNaraModel(reasoningLevel,!!onDelta,!!functionTask,images.length>0))):null;
  if(provider.id==="nararouter"&&!naraModel&&!inline)continue;
  if(failedProviders.has(provider.id)||skip.includes(provider.id)||Registry.cooldownUntil(provider.id)>Date.now())continue;
  if(signal?.aborted)throw new DOMException("Dihentikan","AbortError");
  const remaining=Math.min(deadline,firstResponseDeadline)-Date.now();if(remaining<500)break;
  // All selected models are reviewed chat models. Stream their visible text
  // through the same classifier-prefix guard; JSON clients get a full-answer budget.
  const attemptBudget=!onDelta?bufferedTimeoutMs:timeoutMs;
  const attemptStarted=Date.now();
  const control=requestControl(Math.min(attemptBudget,Math.max(500,remaining)),signal);
  let emitted=false,acceptedStream=false,admittedResponse=false,responseEnded=false,acting=false,textless=false,textTimer;
  let wireDispatches=0,wireResponses=0;
  let firstUpstreamText=false;
  const trace=Credentials.event()?.onProviderTiming;
  const providerTiming=(event,fields={})=>trace?.(event,{provider:provider.id,...fields});
  const holds=[]; // what this attempt reserved from the paid allowance
  try{
   const headers={"Content-Type":"application/json"};
   // Anonymous free gateways must never inherit an optional/global credential.
   if(provider.authMode!=="anonymous"&&provider.key){const credential=String(Credentials.env()[provider.key]||"").trim();if(credential)headers.Authorization="Bearer "+credential;}
   
   if(provider.id==="openrouter"){headers["HTTP-Referer"]=openRouterReferer();headers["X-Title"]="Aksara";}
   // Preserve medium reasoning for concept and follow-up questions. Only genuine
   // low-effort turns should be reduced to the fastest GPT-OSS setting.
   const simple=reasoningLevel!=="high"&&(!!reaction||(["conversation","general","explain"].includes(task)&&reasoningLevel==="low"));
   const outputGrant=maxTokens===null?null:Number.isSafeInteger(maxTokens)&&maxTokens>0?maxTokens:400;
   // Keep the complete intentional personality in an identical first message.
   // Per-turn guidance has its own system message, allowing whole-message
   // prefix caching without rewriting or shortening that personality.
   const prefix=safeMessage(systemPrefix);
   let providerMessages=provider.id==="groq"&&prefix&&String(system).startsWith(prefix)?[
    {role:"system",content:prefix},
    {role:"system",content:String(system).slice(prefix.length)+"\nSANDARAN TEKS: Tiada alat carian, URL atau pelaksanaan kod aktif. Jangan reka sumber atau mengaku alat yang tiada digunakan. Identiti kekal Aksara."},
    ...messages.slice(1)
   ]:messages;
   const groqVision=provider.id==="groq"&&(images.length>0||!!inline);
   const crowTool=provider.id==="crowllm"&&(!!pinnedMcp||!!functionTask&&format!=="json"&&await Mesh.crowFree(Mesh.CROW_TOOL_MODEL,{signal:control.signal}));
   // Reuse the same server-evaluated capability/model throughout this dispatch.
   // Client JSON cannot supply this object; normal wire checks still run above.
   const mediaRoute=inline?(admittedMediaRoute??await resolveMediaRoute(provider,mediaInputs,[],{signal:control.signal,format})):null;
   if(inline&&mediaRoute?.provider!==provider.id)continue;
   const mediaModel=mediaRoute?.model||null;
   if(inline&&(!mediaRoute?.eligible||!mediaModel||control.signal.aborted))continue;
   if(inline&&provider.id==="nararouter")naraModel=mediaModel.id;
   const ownKind={structured:format==="json"||!!functionTask,project:taskInference&&!textSuffix,picture:!!inline||images.length>0};
   let model=mediaModel?.id||(pinnedMcp&&provider.id==="openrouter"?pinnedMcp.model:crowTool?Mesh.CROW_TOOL_MODEL:groqVision?"qwen/qwen3.8-27b":naraModel||(provider.id===Ilmu.ID?taskRoute?.model||pinnedMcp?.model||unifiedIntent?.model||Ilmu.modelFor(ownKind):provider.id==="crowllm"?Mesh.CROW_MODELS.includes(taskRoute?.model)?taskRoute.model:await Mesh.crowChatModel({signal:control.signal}):provider.model));
   if(provider.id===Ilmu.ID&&!Object.hasOwn(Ilmu.MODELS,model))continue;
   let taskCatalogModel=null;
   if(taskRoute){
    if(provider.id==="openrouter"){
     const catalog=await freeCatalog();
     taskCatalogModel=catalog.status==="ready"?catalog.models.find(row=>row.id===taskRoute.model&&row.id.endsWith(":free")):null;
     if(!taskCatalogModel)continue;
     model=taskCatalogModel.id;
    }else if(model!==taskRoute.model)continue;
   }
   if(pinnedMcp){
    if(model!==pinnedMcp.model||!await eligibleMcpModel(provider,model,control.signal,images.length>0))continue;
    if(pinnedMcp.replay)providerMessages=[...providerMessages,...pinnedMcp.replay];
   }
   if(unifiedIntent){
    const dynamic=provider.id==="openrouter"&&model==="openrouter/free"&&Array.isArray(unifiedIntent.allowedModels)&&unifiedIntent.allowedModels.length>0;
    if(model!==unifiedIntent.model||!dynamic&&!await eligibleMcpModel(provider,model,control.signal))continue;
    // The exact selected alias may use SSE; a documented refusal only affects that alias.
   }
   const localFunction=!!functionTask&&(["groq","workers_ai","openrouter","nararouter","ilmu"].includes(provider.id)||crowTool||provider.id==="sealion"&&model===Mesh.SEA_INSTRUCT)&&format!=="json";
   const sharedFunction=!!functionTask&&!localFunction?Potential.executeFunction("aksara_calculate",functionTask,functionTask):null;
   if(sharedFunction)providerMessages=[...providerMessages,{role:"user",content:"Gateway telah menjalankan fungsi kalkulator yang diminta. Gunakan hasil ini, bukan rekaan: "+JSON.stringify(sharedFunction)}];
   let functionExecuted=false,firstFunctionUsage=null,finalQuotaHeaders=null;
   const builtTools=unifiedIntent?[{type:"function",function:Intent.unifiedDeclaration(unifiedIntent.allowedNativeHandoffActions,unifiedIntent.actionAssets,unifiedIntent.actionConnectors,unifiedIntent.readOnly,unifiedIntent.web!==false)}]:pinnedMcp?(pinnedMcp.tool?[pinnedMcp.tool]:[]):localFunction?[Potential.functionTool()]:format==="json"?[]:Capabilities.offered(provider.id,webIntent||{});
   if(builtTools.length){
     // Older fallback prompt claimed web tools were absent. Correct it for this request.
     providerMessages=providerMessages.map((m,i)=>m.role==="system"
       ?{...m,content:m.content.replace("Tiada alat carian web, pelaksanaan kod atau URL Context aktif pada laluan ini;", "Gunakan hanya alat yang benar-benar diberikan dalam permintaan ini;")
         .replace("Tiada alat carian, URL atau pelaksanaan kod aktif.", "Alat yang dibekalkan oleh pelayan tersedia.")}
       :m);
   }
   let dispatchMetrics=dispatchTextMetrics(providerMessages,messages.length-2);
   let outputDecision=Potential.modelOutputDecision(provider.id,model,outputGrant,Date.now(),mediaModel);
   const body={model,messages:providerMessages,temperature:0.35,...(outputDecision.tokens===null?{}:{max_tokens:outputDecision.tokens}),...(onDelta?{stream:true}:{} )};
   if(naraModel&&!naraStreamingAllowed(naraModel))delete body.stream;
   if(builtTools.length){
     body.tools=builtTools;
     // Existing executed-tool metadata remains buffered. Unified proposals
     // use a separate typed SSE decoder.
     if(!unifiedIntent)delete body.stream;
   }
   if(unifiedIntent){body.tool_choice="auto";if(provider.id==="openrouter")body.provider={require_parameters:true};}
   if(localFunction||pinnedMcp?.tool)body.tool_choice=["sealion","crowllm","nararouter"].includes(provider.id)?"auto":"required";
   if(provider.id==="groq"&&builtTools.some(t=>t.type==="browser_search"||t.type==="code_interpreter"))body.tool_choice="required";
   if(format==="json"&&!builtTools.length){delete body.stream;if(["groq","openrouter","workers_ai","ilmu"].includes(provider.id))body.response_format={type:"json_object"};}
   if(provider.id==="openrouter")openRouterBody(body,["low","medium","high"].includes(reasoningLevel)?reasoningLevel:"low");
   if(mediaModel){
    body.model=mediaModel.id;
    // Waiting for a whole answer about a picture can take longer than one attempt has.
    if(provider.id!==Ilmu.ID)delete body.stream;
    if(mediaRoute.policy==="free"){
     body.provider={allow_fallbacks:false,require_parameters:true};
     if(!mediaModel.supportedParameters?.includes("reasoning"))delete body.reasoning;
     if(!mediaModel.supportedParameters?.includes("response_format"))delete body.response_format;
     if(inline.nativePdf)body.plugins=[{id:"file-parser",pdf:{engine:"native"}}];
    }
   }
   if(taskCatalogModel){
    body.model=taskCatalogModel.id;
    body.provider={allow_fallbacks:false,require_parameters:true};
    if(!taskCatalogModel.supportedParameters?.includes("reasoning"))delete body.reasoning;
    if(!taskCatalogModel.supportedParameters?.includes("response_format"))delete body.response_format;
   }
   if(pinnedMcp&&provider.id==="openrouter"){
    body.model=model;
    body.provider={allow_fallbacks:false,require_parameters:true,data_collection:"deny"};
   }
   // Groq GPT-OSS 120B supports bounded effort. Never return hidden reasoning to visitors.
   if(provider.id==="groq"&&!groqVision){
     body.reasoning_effort=simple?"low":["low","medium","high"].includes(reasoningLevel)?reasoningLevel:"medium";
     body.include_reasoning=false;
   }
   Mesh.applyBody(provider.id,body,synthetic||localFunction||format==="json"?"low":reasoningLevel);
   // Dispatch is not admission. A timeout before HTTP headers leaves provider
   // outcome unknown; a definite rejection and an admitted body have different
   // recovery/settlement implications. Record counters, never wire content.
   const trackedDispatch=async(run)=>{
    wireDispatches++;
    const response=await run();
    wireResponses++;
    return response;
   };
   const send=async()=>{
    if(provider.id===Ilmu.ID){
     headers["X-ILMU-No-Capture"]="true";
     // A task that is bound to one model, or a second round of the same question, stays with it.
     const models=pinnedMcp||holds.some(hold=>hold.admitted)?[body.model]:taskRoute?Ilmu.continuing(taskRoute):Ilmu.modelsFor(ownKind);
     // An inner step or a part of a project has to be quick and complete: the plan's model answers it without thinking first, as the fast model does.
     // Everything else it thinks about, also in Quick Thinking: it does so only from "medium" up, and it is unreliable when it does not.
     return Ilmu.ask(body,models,{effort:reasoningLevel,planEffort:ownKind.structured||ownKind.project||pinnedMcp?"low":reasoningLevel==="low"?"medium":reasoningLevel,search:ownSearch,holds,deadline,stopped:()=>control.signal.aborted,
      send:()=>{
       // Shape and reserve happen in Ilmu.ask before this closure. These are
       // the bytes and token budget actually admitted on the wire, not the
       // pre-shape estimate; no prompts or credentials in telemetry.
       dispatchMetrics=dispatchTextMetrics(body.messages,messages.length-2);
       outputDecision={...outputDecision,tokens:body.max_tokens,source:"provider_wire"};
       providerTiming("upstream_dispatch",{attemptMs:Date.now()-attemptStarted,model:body.model,
        remainingDeadlineMs:Math.max(0,deadline-Date.now()),maxTokens:body.max_tokens,streaming:!!body.stream});
       return trackedDispatch(()=>fetch(provider.url,{redirect:"error",method:"POST",headers,body:JSON.stringify(body),signal:control.signal}));
      }});
    }
    if(provider.id==="workers_ai")return trackedDispatch(()=>runWorkersAI(cloudflareAI,model,{...body,reasoning_effort:simple?"low":reasoningLevel},control.signal));
    const opts={redirect:"error",method:"POST",headers,body:JSON.stringify(body),signal:control.signal,...(pinnedMcp||provider.authMode==="anonymous"||provider.id==="nararouter"?{redirect:"error"}:{})};
    const alternate=provider.id==="apisfreellm"&&allowAlternateEndpoint&&!synthetic&&!images.length&&!inline&&!functionTask&&!history?.length&&!webIntent?.search&&!webIntent?.hasLink&&format!=="json";
    let response;
    try{response=await trackedDispatch(()=>fetch(provider.url,opts));}catch(e){
     if(!alternate||control.signal.aborted||!["ENOTFOUND","EAI_AGAIN","ECONNREFUSED","ENETUNREACH"].includes(e?.cause?.code))throw e;
     return trackedDispatch(()=>fetch("https://api.freeapillm.com/v1/chat/completions",opts));
    }
    // Only explicit gateway-unavailable errors, not 503 busy, quota, auth or timeout.
    if(alternate&&!control.signal.aborted&&response.status===502&&!response.headers.get("retry-after")){
     if(response.body?.cancel)await response.body.cancel().catch(()=>{});
     return trackedDispatch(()=>fetch("https://api.freeapillm.com/v1/chat/completions",opts));
    }
    return response;
   };
   if(provider.id==="crowllm"&&!await Mesh.crowFree(model,{signal:control.signal}))throw Object.assign(Error("CrowLLM zero price not verified"),{status:503,reason:"free_price_unverified",retryAfterSeconds:60});
   let res=await send(),rejectedDetails=null;
   // Nara documents stream:true for its chat endpoint. Only an explicit
   // unsupported-stream rejection (before any output) permits a buffered retry.
   if(naraModel&&body.stream&&[400,422].includes(res.status)){
    rejectedDetails=await readBoundedJson(res,65536).catch(()=>({}));
    const message=String(rejectedDetails?.error?.message||rejectedDetails?.message||"");
    if(/stream(?:ing)?/i.test(message)&&/(?:not supported|unsupported|not available|not allowed|does not support|must be false)/i.test(message)&&!control.signal.aborted){
     naraStreamRejected.set(naraModel,Date.now()+10*60*1000);
     delete body.stream;res=await send();rejectedDetails=null;
    }
   }
   if(!res.ok){
    if(holds.length)holds.at(-1).charged=false;
    const e=new Error("Provider HTTP "+res.status);e.status=res.status;e.preAdmissionHttp=true;
    const details=rejectedDetails??await readBoundedJson(res,65536).catch(()=>({}));
    const message=String(details?.error?.message||details?.message||"");
    e.fieldIssue=(message.match(/reasoning|stream|models|max_tokens|model|content|messages|system|billing|credits|quota/i)||[])[0]?.toLowerCase();
    e.errorType=String(details?.error?.code||details?.type||"").replace(/[^a-z0-9_-]/gi,"").slice(0,45);
    if(res.status===402&&e.errorType==="free_quota_exhausted"){
      e.reason="free_quota_exhausted";e.quotaKind="free_exhausted";
      // No upstream reset promise: back off instead of hammering provider.
    }
    if(res.status===503||res.status===408){e.retryAfterSeconds=retrySeconds(res,15);e.retryStated=!!res.headers?.get?.("retry-after");}
    if(e.status===429){
      e.quotaKind=quotaKind(message);
      e.retryAfterSeconds=retrySeconds(res,e.quotaKind==="daily"?3600:30);
      const values=message.match(/Limit[: ]+(\d+).*?Used[: ]+([\d.]+).*?Requested[: ]+(\d+)/i);
      if(values)e.quota={limit:Number(values[1]),used:Number(values[2]),requested:Number(values[3])};
    }
    throw e;
   }
   // HTTP 200 establishes provider admission. Give accepted streaming
   // inference the full infrastructure window; timeoutMs bounds connection,
   // not the model's reasoning or response length.
   admittedResponse=true;
   providerTiming("upstream_headers",{streaming:!!onDelta,attemptMs:Date.now()-attemptStarted,
    model:provider.id===Ilmu.ID&&Object.hasOwn(Ilmu.MODELS,body.model)?body.model:null,remainingDeadlineMs:Math.max(0,deadline-Date.now())});
   if(onDelta){
    acceptedStream=true;if(holds.length)holds.at(-1).outputBytes=0;control.extend(deadline-Date.now());onAccepted?.();
    // A model may think until the time is gone. While somebody else can still answer, it is left before that. Nothing was shown
    // and no action was proposed, so nothing is repeated.
    if(firstTextDeadline)textTimer=setTimeout(()=>{if(!emitted&&!acting&&!responseEnded){textless=true;control.extend(1);}},Math.max(1,firstTextDeadline-Date.now()));
   }
   let data,modelReported=false,localOutputLimit=false,localLimitReason=null,verifiedStreaming=false;
   const acceptsUnifiedModel=value=>!unifiedIntent||(
    provider.id===Ilmu.ID?value===body.model:Array.isArray(unifiedIntent.allowedModels)?unifiedIntent.allowedModels.includes(value):value===unifiedIntent.model);
   const boundUnifiedModel=!!unifiedIntent&&provider.id==="workers_ai";
   if(body.stream&&onDelta&&res.body&&/text\/event-stream/i.test(res.headers?.get("content-type")||"")){
    let full="",finish="",model=body.model,usage=null,sent=0,checkedModel=null;
    const prefixGuard=classifierPrefixGuard();
    const unified=unifiedIntent?Intent.createUnifiedStream(unifiedIntent.question):null;
    const marked=await readSSE(res.body,chunk=>{
     if(typeof chunk.model==="string"&&chunk.model.trim()){
      if(unified&&(!modelReported||chunk.model!==model)&&(!acceptsUnifiedModel(chunk.model)||modelReported&&chunk.model!==model))throw Object.assign(new Error("Unified stream model mismatch"),{status:502,reason:"unified_contract"});
      model=chunk.model;modelReported=true;
     }
     if(provider.id==="nararouter"&&model!==naraModel)throw Object.assign(new Error("Unapproved NaraRouter model"),{status:502});
    if(checkedModel!==model){if(classifierModel(model))throw Object.assign(new Error("Classifier is not a chat model"),{status:502});checkedModel=model;}
     if(chunk.usage){usage=chunk.usage;if(holds.length)holds.at(-1).usage=usage;}
     else if(chunk.x_groq?.usage)usage=chunk.x_groq.usage;
     if(!Array.isArray(chunk.choices)||chunk.choices.length>1||
        chunk.choices.length===1&&(!chunk.choices[0]||chunk.choices[0].index!==undefined&&chunk.choices[0].index!==0))
       throw Object.assign(new Error("Ambiguous provider stream"),{status:502,reason:"ambiguous_choices"});
     const choice=chunk.choices[0];
     if(holds.length&&choice?.delta)holds.at(-1).outputBytes+=Buffer.byteLength(JSON.stringify(choice.delta));
     if(unified&&finish&&choice&&(choice.delta?.content||choice.delta?.tool_calls?.length||choice.delta?.function_call||choice.delta?.refusal||choice.finish_reason&&choice.finish_reason!==finish))throw Object.assign(new Error("Unified stream data after terminal frame"),{status:502});
     if(choice?.finish_reason)finish=choice.finish_reason;
     if(choice?.delta?.tool_calls?.length)acting=true;
     const delta=unified&&choice?unified.openAI(choice.delta??{}):visibleContent(choice?.delta?.content);
     if(typeof delta==="string"&&delta){
      if(!firstUpstreamText){firstUpstreamText=true;providerTiming("upstream_first_text",{attemptMs:Date.now()-attemptStarted});}
      const before=full.length;
      let acceptedDelta=delta;
      if(before+delta.length>replyLimit){
       if(format==="json")throw new Error("Structured reply exceeds session envelope.");
       acceptedDelta=replyPrefix(delta,replyLimit-before);localOutputLimit=true;localLimitReason="session_limit";
      }
      full+=acceptedDelta;
      const prefixState=prefixGuard(acceptedDelta);
      // Inspect only the leading prefix; stream accepted chunks directly after it resolves.
      if((!unified||modelReported||boundUnifiedModel)&&prefixState==="allowed"&&full.length>sent){
       emitted=true;onDelta(sent===before?acceptedDelta:full.slice(sent));sent=full.length;
       if(!finish&&!localOutputLimit&&format!=="json"&&timeIsUp(deadline)){localOutputLimit=true;localLimitReason="gateway_deadline";}
      }
     }
     // Accept optional trailing usage within a single short terminal window.
     return !localOutputLimit&&(!finish||!usage&&["groq","openrouter","nararouter","ilmu"].includes(provider.id));
    },{signal:control.signal,afterTerminal:()=>!!finish,graceMs:Math.max(0,Math.min(200,deadline-Date.now()-25))});
    responseEnded=true;
    providerTiming("upstream_terminal",{finishReason:["stop","length","tool_calls","content_filter"].includes(finish)?finish:null,
     marked,partialReason:localLimitReason,attemptMs:Date.now()-attemptStarted});
    // Several compatible servers close with the terminal marker alone, without a finish reason.
    if(!finish&&marked&&full.trim())finish="stop";
    if(unified){
     if(!modelReported&&!finish&&!full)throw Object.assign(new Error("Empty response"),{status:502,reason:"empty_output"});
     if(!modelReported&&!boundUnifiedModel)throw Object.assign(new Error("Unified stream model unverified"),{status:502,reason:"unified_contract"});
     if(signal?.aborted||control.signal.aborted)throw new DOMException("Dihentikan","AbortError");
     const calls=unified.finish("openai",localOutputLimit?"length":finish);
     if(calls===Intent.UNUSABLE){full+=Intent.unusableNote();finish="stop";}
     else if(calls)return {...Intent.proposal(calls,provider.id,model),provider:provider.id,model,reply:full};
    }
    if(!localOutputLimit&&!["stop","length"].includes(finish)){if(full)throw Object.assign(new Error("Aliran AI terputus sebelum tamat."),{status:502});throw Object.assign(new Error("Empty response"),{status:502,reason:"empty_output"});}
    validateChatReply(full,model);
    verifiedStreaming=!!finish&&modelReported&&!localOutputLimit;
    if(full.length>sent){emitted=true;onDelta(full.slice(sent));}
    data={model,usage,choices:[{message:{content:full},finish_reason:localOutputLimit?"length":finish}]};
   }else{
    if(!acceptedStream)control.extend(Math.min(bufferedTimeoutMs,firstResponseDeadline-Date.now()));
    data=await readBoundedJson(res);responseEnded=true;if(holds.length)holds.at(-1).usage=data?.usage;
    modelReported=typeof data?.model==="string"&&!!data.model.trim();
   }
   if(provider.id==="nararouter"&&data?.model&&data.model!==naraModel)throw Object.assign(new Error("Unapproved NaraRouter model"),{status:502});
   if(!data?.error)singleChoice(data);
   let continuation;
   if(unifiedIntent&&!data?.error){
    const choice=singleChoice(data),message=choice.message,calls=message?.tool_calls;
    if((!modelReported&&!boundUnifiedModel)||!acceptsUnifiedModel(data.model||body.model)||message?.refusal||message?.function_call)
     throw Object.assign(new Error("Unified intent model/response unverified"),{status:502,reason:"unified_contract"});
    if(calls?.length||choice.finish_reason==="tool_calls"){
     // Every call is a proposal in provider order; a short visible preface may accompany them.
     const preface=typeof message.content==="string"?Intent.stripControl(message.content).trim():"";
     const rows=Array.isArray(calls)?calls.map(call=>{
      if(call?.type!=="function"||typeof call.id!=="string"||!call.id||call.id.length>200)return null;
      let args;try{args=JSON.parse(call.function?.arguments);}catch(_){args=null;}
      return {id:call.id,name:call.function?.name,args};
     }):[];
     const parsed=["tool_calls","stop"].includes(choice.finish_reason)&&rows.length&&rows.every(Boolean)&&
       (message.content==null||typeof message.content==="string")?Intent.parseUnifiedCalls(rows,unifiedIntent.question):null;
     if(!parsed)throw Object.assign(new Error("Invalid unified action proposal"),{status:502,reason:"unified_contract"});
     const chosen=data.model||body.model;
     return {...Intent.proposal(parsed,provider.id,chosen),provider:provider.id,model:chosen,reply:preface};
    }
   }
   if(pinnedMcp){
    const choice=singleChoice(data);
    if(data.error||data.model&&data.model!==model||choice.message?.refusal||choice.message?.function_call)
     throw new Error("Invalid protected response");
    if(pinnedMcp.tool){
     const calls=choice.message?.tool_calls;
     if(choice.finish_reason!=="tool_calls"||!Array.isArray(calls)||calls.length!==1||calls[0]?.type!=="function")
      throw new Error("Expected one completed proposal");
     const result=pinnedMcp.parse(calls[0]);
     continuation=result.continuation;
     data={model,usage:data.usage,choices:[{finish_reason:"stop",message:{content:result.reply}}]};
    }else if(choice.finish_reason!=="stop"||choice.message?.tool_calls?.length)throw new Error("Invalid protected synthesis");
   }
   if(localFunction&&!data?.error){
    const message=data?.choices?.[0]?.message;
    const calls=message?.tool_calls;
    const call=Array.isArray(calls)&&calls.length===1?calls[0]:null;
    const result=call?.type==="function"&&typeof call.id==="string"&&call.id.length<=200?Potential.executeFunction(call.function?.name,call.function?.arguments,functionTask):null;
    if(!result||control.signal.aborted||deadline-Date.now()<1000)throw Object.assign(new Error("Invalid function call"),{status:502,reason:"invalid_function_call"});
    if(provider.id==="openrouter"){const chosen=String(data.model||"");if(!/^[a-z0-9._/-]+:free$/i.test(chosen))throw Object.assign(new Error("Free tool model could not be pinned"),{status:502,reason:"free_model_unverified"});body.model=chosen;}
    firstFunctionUsage=data.usage||null;
    body.messages=[...body.messages,{role:"assistant",content:message.content||null,tool_calls:calls,...(message.reasoning_details?{reasoning_details:message.reasoning_details}:{})},{role:"tool",tool_call_id:call.id,content:JSON.stringify(result)}];
    if(["sealion","crowllm","nararouter"].includes(provider.id)){delete body.tool_choice;delete body.tools;}else body.tool_choice="none";
    responseEnded=false;admittedResponse=false;
    const second=await send();if(!second.ok){if(holds.length)holds.at(-1).charged=false;try{await second.body?.cancel();}catch(_){}throw Object.assign(new Error("Function response failed"),{status:second.status,reason:"function_response_failed"});}
    admittedResponse=true;
    data=await readBoundedJson(second);responseEnded=true;if(holds.length)holds.at(-1).usage=data?.usage;modelReported=modelReported&&typeof data?.model==="string"&&!!data.model.trim();finalQuotaHeaders=second.headers;functionExecuted=true;
   }
   if(data?.error)throw Object.assign(new Error("Provider gateway error"),{status:Number(data.error.code)||502,reason:"gateway_error"});
   if(provider.id==="nararouter"&&data?.model&&data.model!==naraModel)throw Object.assign(new Error("Unapproved NaraRouter model"),{status:502});
   if(mediaModel&&data?.model!==(provider.id===Ilmu.ID?body.model:mediaModel.id))throw Object.assign(new Error("Unapproved inline media model response"),{status:502,reason:"media_model_mismatch"});
   let taskRouteVerified=false;
   if(taskInference){
    const observed=data.model||body.model;
    if(provider.id==="openrouter"){
     const catalog=taskCatalogModel?null:await freeCatalog();
     taskRouteVerified=modelReported&&typeof observed==="string"&&observed.endsWith(":free")&&
       (taskCatalogModel?observed===taskCatalogModel.id:catalog?.status==="ready"&&catalog.models.some(row=>row.id===observed));
    }else taskRouteVerified=provider.id!=="apisfreellm"&&observed===body.model;
    if(!taskRouteVerified||taskRoute&&!Ilmu.continuing(taskRoute).includes(observed))throw Object.assign(new Error("Project model identity unavailable"),{status:502,reason:"task_model_unverified"});
   }
   const finalChoice=singleChoice(data);
   if(!["stop","length"].includes(finalChoice.finish_reason))throw Object.assign(new Error("Provider reply has no supported terminal reason"),{status:502,reason:"invalid_finish"});
   const reply=finalChoice.message?.content;
   const text=visibleContent(reply);
   if(!text.trim())throw Object.assign(new Error("Empty response"),{reason:"empty_output",finishReason:data?.choices?.[0]?.finish_reason||"",outputTokens:data?.usage?.completion_tokens});
   validateChatReply(text,data.model||body.model);
   if(format==="json"){try{JSON.parse(text);}catch(_){throw Object.assign(new Error("Invalid JSON output"),{status:502,reason:"invalid_json"});}}
   if(finalChoice.finish_reason==="length"&&format==="json")throw Object.assign(new Error("Provider truncated structured output"),{status:502,reason:"output_limit"});
   if(text.length>replyLimit&&format==="json")throw Object.assign(new Error("JSON reply exceeds output budget"),{status:502,reason:"response_too_large"});
   if(signal?.aborted||control.signal.aborted)throw new DOMException("Dihentikan","AbortError");
   const bounded=finalizeReply(text.trim(),replyLimit,finalChoice.finish_reason==="length",format);
   if(onDelta&&!emitted&&!unifiedIntent){emitted=true;onDelta(bounded.reply);}
   if(signal?.aborted)throw new DOMException("Dihentikan","AbortError");
   if(!synthetic){
   freeQuotaFailures.delete(provider.id);
   // Main native chat owns aggregate provider observations; this adapter owns model attempts.
   if(observeRuntime)Registry.observe(provider.id,{ok:true,latencyMs:Date.now()-attemptStarted});
   if(naraModel){Registry.observeNaraModel(naraModel,true,Date.now()-attemptStarted,200,0);if(verifiedStreaming)Potential.observe("nararouter","streaming",Date.now(),naraModel);}
   if(provider.id==="openrouter")routingState.recentOpenRouter={model:data.model||body.model,at:Date.now()};
   if(provider.id==="workers_ai")routingState.recentWorkersAI={model:data.model||body.model,at:Date.now()};
   // A real answer is stronger evidence than a cached synthetic health probe.
   }
   return {...(continuation?{continuation}:{}),reply:bounded.reply,provider:provider.id,model:data.model||body.model,modelReported,taskRouteVerified,mediaAccepted:inline?mediaInputs.length:images.length,usage:data.usage||null,...(functionExecuted?{normalizedUsage:require("./lib/aksara-provider-usage").combine(provider.id,[firstFunctionUsage,data.usage])}:{}),quota:require("./lib/aksara-provider-usage").quota(finalQuotaHeaders??res.headers),dispatchMetrics,outputBudget:outputDecision,partial:bounded.partial,...(bounded.partial?{partialReason:localLimitReason|| (text.trim().length>replyLimit?"session_limit":"provider_output_limit")}:{}),task,attempts,elapsedMs:Date.now()-attemptStarted,
     reasoningRequested:reasoningLevel,reasoningParameterSent:provider.id==="groq"&&!groqVision||provider.id==="workers_ai"||provider.id===Ilmu.ID&&!!body.reasoning_effort||!!body.reasoning||!!body.thinking||!!body.chat_template_kwargs||Number.isFinite(body.reasoning_budget)||body.reasoning_effort==="high",toolsOffered:builtTools.map(t=>t.type),sources:provider.id==="groq"&&Capabilities.executed(provider.id,data).includes("browser_search")?Potential.groqSources(data):[],toolsUsed:[...Capabilities.executed(provider.id,data),...(functionExecuted?["native_function_calculator"]:[]),...(sharedFunction?["gateway_function_calculator"]:[]),...(images.length?["consented_image_fallback"]:[]),...(inline?["consented_inline_media"]:[])]};
  }catch(failure){
   const err=textless?Object.assign(new Error("No text in time"),{status:504,reason:"no_text_in_time"}):failure;
   // An answer that came but could not be used in this form is not silence.
   if(provider.id===Ilmu.ID&&!["unified_contract","invalid_json","output_limit","response_too_large"].includes(err.reason)){
    Ilmu.gaveNothing();
    // The only trace of why the main provider did not answer. Nothing of the question or the key is in it.
    if(!Ilmu.stopped())console.warn("[ilmu] no answer",{effort:reasoningLevel,status:Number(err.status||0),reason:err.reason||err.name,errorType:err.errorType||err.cause?.code||"",stream:!!onDelta,elapsedMs:Date.now()-attemptStarted});
    // No answer at all: a server error, a broken connection, an empty reply, or a long wait. A short time limit proves nothing.
    const code=Number(err.status||0);
    // ILMU says it charges nothing when no output came before its own deadline.
    if(holds.length&&err.errorType==="ttft_timeout")holds.at(-1).charged=false;
    // The pool can also turn out to be empty after the request was accepted. It is not asked again; Free Fallback answers this question.
    if(acceptedStream&&holds.length){const why=Ilmu.emptied(holds.at(-1).model,code,String(err.errorType||""));if(why){Ilmu.shut(holds.at(-1),why);err.onePool=true;}}
    // When ILMU says how long it is busy, that is how long it rests; nothing has to be guessed.
    if(holds.length&&err.retryStated)holds.at(-1).rest=Math.min(300,err.retryAfterSeconds);
    else if(holds.length&&!emitted&&!textless&&!Ilmu.stopped()&&(err.name==="AbortError"||code===408?Date.now()-attemptStarted>=8000:!code||code>=500))holds.at(-1).silent=true;
   }
   providerTiming("upstream_failure",{status:Number(err.status)||null,accepted:admittedResponse,
    admissionState:admittedResponse?"admitted":err.preAdmissionHttp?"http_refusal":wireDispatches>wireResponses?"unknown_before_headers":wireDispatches?"response_received":"not_dispatched",
    wireDispatches,wireResponses,
    outcome:signal?.aborted?"aborted":err.name==="AbortError"?"timeout":"error",attemptMs:Date.now()-attemptStarted});
   if(signal?.aborted)throw err;
   // Nothing was shown and the provider ended its own response: another provider may answer. A connection that
   // broke or ran out of time is different, because the request may still be running there; it is not repeated.
   const unanswered=admittedResponse&&!emitted&&(textless||!control.signal.aborted&&(responseEnded||err.conclusive===true));
   if(emitted||admittedResponse&&!unanswered){
    err.code="STREAM_INTERRUPTED";err.provider=provider.id;
    err.interruption=err.name==="AbortError"?"timeout":"upstream";
    err.providerAccepted=admittedResponse;
    throw err; // An accepted request may already have run, even before the first token.
   }
   const status=Number(err.status||0);
   // Optional contract failures must not penalize an otherwise working chat
   // model. Genuine auth/quota/service failures keep the existing backoff.
   if(unifiedIntent&&![401,402,403,408,429,503].includes(status)&&!(err.preAdmissionHttp&&status>=500))
    return {error:"unified_intent_unavailable",attempts:[{provider:provider.id,status:status||502,reason:unanswered&&err.reason||"unified_contract",...(unanswered?{unanswered:true}:{})}]};
   const quotaExhausted=status===402&&err.errorType==="free_quota_exhausted";
   const modelScoped=!!naraModel&&[400,404,422].includes(status)&&err.fieldIssue==="model";
   // A reply that is not the requested JSON says nothing about ordinary answers of the same provider.
   const formatOnly=format==="json"&&["invalid_json","output_limit","response_too_large"].includes(err.reason);
   if(!modelScoped)failedProviders.add(provider.id);
    const standardWait=quotaExhausted?FREE_QUOTA_RECHECK_MS:(err.retryAfterSeconds?err.retryAfterSeconds*1000:errorToCooldown(status));
    const wait=standardWait;
    // A rejected key concerns every caller; an empty pool is already in the ledger.
    if(holds.at(-1)?.charged===false&&status===401)holds.at(-1).rest=Math.ceil(wait/1000);
   if(!synthetic){
    if(observeRuntime&&!modelScoped&&!formatOnly&&!textless&&!err.onePool&&err.reason!==Ilmu.IP_LIMIT)Registry.observe(provider.id,{ok:false,latencyMs:Date.now()-attemptStarted,status,retryAfterSeconds:Math.ceil(wait/1000)});
    if(naraModel)Registry.observeNaraModel(naraModel,false,Date.now()-attemptStarted,status,Math.ceil(wait/1000));
    if(quotaExhausted)freeQuotaFailures.set(provider.id,Date.now()+wait);
   }
   attempts.push({provider:provider.id,...(err.preAdmissionHttp?{preAdmissionHttp:true}:{}),...(unanswered?{unanswered:true}:{}),...(err.onePool?{onePool:true}:{}),...(modelScoped?{model:naraModel,modelScoped:true}:{}),status:status||"unavailable",reason:err.reason||(err.name==="AbortError"?"timeout":status===429?"rate_limit":status>=500?"upstream":"request_failed"),...(err.quota?{quota:err.quota}:{}),...(err.quotaKind?{quotaKind:err.quotaKind}:{}),...(err.fieldIssue?{fieldIssue:err.fieldIssue}:{}),...(err.errorType?{errorType:err.errorType}:{}),...(err.reason==="empty_output"?{finishReason:err.finishReason,outputTokens:err.outputTokens}:{}),elapsedMs:Date.now()-attemptStarted,retryAfterSeconds:Math.ceil(wait/1000)});
  }finally{clearTimeout(textTimer);control.close();await Ilmu.finish(holds);}
 }
 return {error:"all_providers_unavailable",attempts,retryAfterSeconds:retryAfterSeconds()};
}
// Public model metadata, not individual availability probes. Do not spend free chat quota.
const freeCatalogCache=Credentials.scoped(()=>({time:0,value:null,pending:null}),{observations:true});
async function freeCatalog({cachedOnly=false}={}){
 const now=Date.now();
 if(freeCatalogCache.value&&now-freeCatalogCache.time<600000)return freeCatalogCache.value;
 if(cachedOnly)return null;
 if(freeCatalogCache.pending)return freeCatalogCache.pending;
 freeCatalogCache.pending=(async()=>{
  const ctrl=new AbortController(),timer=setTimeout(()=>ctrl.abort(),3500);
  try{
   const headers={"Accept":"application/json"};
   if(Credentials.env().OPENROUTER_API_KEY)headers.Authorization="Bearer "+Credentials.env().OPENROUTER_API_KEY;
   const response=await fetch("https://openrouter.ai/api/v1/models?output_modalities=text",{method:"GET",headers,signal:ctrl.signal,redirect:"error"});
   if(!response.ok)throw new Error("OpenRouter catalog HTTP "+response.status);
   const body=await response.json();
   if(!Array.isArray(body?.data))throw new Error("Invalid OpenRouter catalog");
   const models=body.data.filter(model=>{
    if(typeof model?.id!=="string"||!model.id.endsWith(":free"))return false;
    const outputs=model.architecture?.output_modalities;
    return !Array.isArray(outputs)||outputs.includes("text");
   }).map(model=>({
    id:model.id.slice(0,140),
    name:String(model.name||model.id).slice(0,140),contextLength:Number(model.context_length)||null,outputLimit:Potential.modelMetadata("openrouter",model).outputLimit,modalities:Array.isArray(model.architecture?.input_modalities)?model.architecture.input_modalities.filter(x=>["text","image","audio","video","file"].includes(x)):[],supportedParameters:Array.isArray(model.supported_parameters)?model.supported_parameters.filter(x=>["tools","tool_choice","reasoning","include_reasoning","response_format","structured_outputs","max_tokens"].includes(x)):[]
   })).sort((a,b)=>a.name.localeCompare(b.name,"ms"));
   const result={status:"ready",models:models.slice(0,150),total:models.length,checkedAt:Date.now()};
   freeCatalogCache.time=Date.now();freeCatalogCache.value=result;
   return result;
  }catch(_){
   // A failed metadata read does not mean models are offline.
   if(freeCatalogCache.value)return {...freeCatalogCache.value,status:"stale"};
   return {status:"unavailable",models:[],total:0};
  }finally{clearTimeout(timer);}
 })();
 try{return await freeCatalogCache.pending;}finally{freeCatalogCache.pending=null;}
}

// Match the verified function transports above. Neither an anonymous text endpoint
// nor a free pool with an unknown model can receive a protected catalogue.
async function eligibleMcpModel(provider,model,signal,vision=false){
 if(vision){
  if(!Potential.imageProvider(provider.id))return false;
  if(provider.id==="groq")return model==="qwen/qwen3.8-27b"&&Potential.evidence("groq","functionCalling",true,Date.now(),model).verified;
  if(provider.id==="nararouter")return Registry.naraEligible(model,true,false)&&Registry.naraEligible(model,false,true);
  if(provider.id===Ilmu.ID)return Object.hasOwn(Ilmu.MODELS,model);
  if(provider.id!=="openrouter")return false;
 }
 switch(provider.id){
  case "groq":case "workers_ai":return model===provider.model;
  case "ilmu":return Object.hasOwn(Ilmu.MODELS,model);
  case "sealion":return model===Mesh.SEA_INSTRUCT&&model===provider.model;
  case "nararouter":return Registry.naraEligible(model,true,false);
  case "crowllm":return model===Mesh.CROW_TOOL_MODEL&&await Mesh.crowFree(model,{signal});
  case "openrouter":{
   const catalog=await freeCatalog();
   return catalog.status==="ready"&&catalog.models.some(row=>row.id===model&&freeToolModel(row)&&(!vision||row.modalities.includes("image")));
  }
  default:return false;
 }
}
async function unifiedIntentRoute(id,ai,signal,effort,streaming,{cachedOnly=false}={}){
 const provider=configured(ai).find(p=>p.id===id);
 if(!provider)return null;
 if(id==="openrouter"){
  // The existing bounded, cached free catalogue is the capability source.
  // On a cold process only, metadata discovery may add a round trip (no inference).
  const catalog=await freeCatalog({cachedOnly});
  if(signal?.aborted||catalog?.status!=="ready")return null;
  const allowedModels=catalog.models.filter(freeToolModel).map(row=>row.id);
  return allowedModels.length?{model:provider.model,allowedModels}:null;
 }
 const model=id==="nararouter"?Registry.selectNaraModel(effort,streaming,false,false):id===Ilmu.ID?Ilmu.modelFor():provider.model;
 if(!model)return null;
 return await eligibleMcpModel(provider,model,signal)?{model}:null;
}
function freeToolModel(row){
 return /^[a-z0-9._/-]+:free$/i.test(row.id)&&["tools","tool_choice"].every(k=>row.supportedParameters.includes(k));
}
async function mcpRoute(ai,signal,geminiModel,vision=false,avoid=""){
 const available=configured(ai).filter(p=>p.id!=="apisfreellm"&&p.id!==avoid);
 if(geminiModel)available.push({id:"gemini",model:geminiModel});
 const Runtime=Ilmu.leading(require("./aksara-native-runtime-v5").sharedRuntime),order=Runtime.order(available.map(p=>p.id),"low");
 for(const id of order){
  const p=available.find(row=>row.id===id);
  if(id==="gemini"){Runtime.asked(id);return {provider:id,model:p.model};}
  if(signal?.aborted||Date.now()<cooldownUntil(p.id))continue;
  if(vision&&!Potential.imageProvider(p.id))continue;
  // This task stays with the provider chosen here, so one that would refuse the caller must not be chosen.
  const own=p.id===Ilmu.ID?await Ilmu.open({structured:true,picture:vision}):null;
  if(own&&!own.model)continue;
  const model=own?own.model:p.id==="openrouter"?(await freeCatalog()).models.find(row=>freeToolModel(row)&&(!vision||row.modalities.includes("image")))?.id:
   vision&&p.id==="groq"?"qwen/qwen3.8-27b":
   vision&&p.id==="nararouter"?Mesh.NARA_MODELS.find(id=>Registry.naraEligible(id,true,false)&&Registry.naraEligible(id,false,true)):
   p.id==="nararouter"?Registry.selectNaraModel("low",false,true):p.id==="crowllm"?Mesh.CROW_TOOL_MODEL:p.model;
  if(model&&await eligibleMcpModel(p,model,signal,vision)){Runtime.asked(p.id);return {provider:p.id,model};}
 }
 return null;
}
module.exports={classifierPrefixGuard,unifiedIntentRoute,evaluateMediaPool,resolveMediaRoute,mcpRoute,complete,configured,enabled,freeCatalog,availability,retryAfterSeconds};
