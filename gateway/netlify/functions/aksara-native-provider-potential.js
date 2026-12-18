"use strict";
const Credentials=require("./lib/adaptive-credentials");
// Native capability contract. Configuration is not proof of execution.
// All outbound research gets only the bounded public query, never session context.
const Google=require("./aksara-google-grounding");
const {safeResearchQuery}=require("./aksara-public-query");
const Security=require("./aksara-security-shield");
const Evidence=require("./aksara-evidence-audit");
const Cloudflare=require("./aksara-cloudflare-rest");
const Mesh=require("./aksara-adaptive-mesh");
const yes=(env,key,defaultOn=false)=>defaultOn?env[key]!=="false":env[key]==="true";
const configured=(env,key)=>typeof env[key]==="string"&&!!env[key].trim();
const observations=Credentials.scoped(()=>new Map(),{observations:true});
function observe(id,feature,now=Date.now(),model=""){
 if(!Mesh.CHAT_PROVIDERS.includes(id)||!["chat","urlContext","googleSearch","codeExecution","structuredOutput","multimodal","embeddings","functionCalling","browserSearch","rerank","speechToText","streaming"].includes(feature)||!Number.isFinite(now))return;
 const name=typeof model==="string"&&/^[a-zA-Z0-9._:/-]{1,140}$/.test(model)?model:"";
 const record=key=>{const old=observations.get(key);if(!old||old.at<=now)observations.set(key,{at:now,model:name});};
 record(id+":"+feature);
 // Keep bounded recent exact-model evidence for every registered provider.
 // Previously Groq vision+function admission checked a key that could never be written.
 if(name){
  const prefix=id+":"+feature+":";
  const keys=[...observations.keys()].filter(key=>key.startsWith(prefix));
  const exact=prefix+name;
  if(!observations.has(exact)&&keys.length>=64){
   keys.sort((a,b)=>observations.get(a).at-observations.get(b).at);
   observations.delete(keys[0]);
  }
  record(exact);
 }
}
function evidence(id,key,enabled,now=Date.now(),model=""){
 const row=observations.get(id+":"+key+(model?":"+model:""));
 if(!enabled||!row||now-row.at<0||now-row.at>=1800000)return {verified:false};
 return {verified:true,verifiedAt:row.at,...(row.model?{verifiedModel:row.model}:{})};
}
const safePublicQuery=q=>typeof q==="string"&&q.length>=4&&q.length<=180&&!/https?:|@|\d{6,}|(?:api.?key|token|password|kata laluan|rahsia|peribadi|private|alamat rumah|credential|passport|pasport|otp)/i.test(q);
function manifest({env=Credentials.env(),providers=[],model="",freeModels=[]}={}){
 const f=Security.flags(env),enabled=id=>providers.some(p=>p.id===id);
 const slots=["GEMINI_API_KEY","GEMINI_API_KEY_2","GEMINI_API_KEY_3","GEMINI_API_KEY_4"].filter(k=>configured(env,k)).length;
 const row=(id,features)=>({id,configured:id==="gemini"?slots>0:enabled(id),features:Object.fromEntries(Object.entries({chat:feature(true,id==="gemini"?slots>0:enabled(id),"native"),...features}).map(([key,value])=>[key,{...value,...evidence(id,key,value.configured)}]))});
 const feature=(supported,configured,execution)=>({supported,configured:!!configured,execution,verified:false});
 const naraEnabled=enabled("nararouter")&&f.aiEnabled;
 const naraFeatures={chat:feature(true,naraEnabled,"native"),streaming:feature(true,naraEnabled,"documented_sse_model_receipt"),reasoning:feature(true,naraEnabled,"allowlisted_model"),structuredOutput:feature(true,naraEnabled,"gateway_json_validation"),multimodal:feature(true,naraEnabled&&env.AKSARA_IMAGE_FALLBACK_ENABLED!=="false","model_metadata_and_wire_dependent"),functionCalling:feature(true,naraEnabled&&f.toolExecutionEnabled,"bounded_calculator")};
 const observedAt=Date.now();
 return {revision:2,scope:"configuration_and_recent_warm_instance_tool_evidence",
  modelEvidence:{nararouter:Mesh.NARA_MODELS.map(id=>({id,features:Object.fromEntries(["chat","streaming","structuredOutput","multimodal","functionCalling"].map(key=>[key,{...naraFeatures[key],...evidence("nararouter",key,naraFeatures[key].configured,observedAt,id)}]))}))},
  providers:[
   row("gemini",{textToSpeech:feature(true,configured(env,"GEMINI_API_KEY")&&f.toolExecutionEnabled&&env.STUDIO_DISABLED!=="true","studio_wav_explicit"),chat:feature(true,slots&&f.aiEnabled,"native"),reasoning:feature(true,slots&&f.aiEnabled,"adaptive_chat"),urlContext:feature(true,slots&&f.toolExecutionEnabled&&yes(env,"ENABLE_URL_CONTEXT",true),"native"),googleSearch:feature(true,slots&&f.researchEnabled&&f.toolExecutionEnabled&&yes(env,"AKSARA_GOOGLE_SEARCH_GROUNDING"),"isolated_public_fallback"),codeExecution:feature(true,slots&&f.toolExecutionEnabled&&yes(env,"ENABLE_CODE_EXECUTION",true),"native_explicit"),structuredOutput:feature(true,slots,"native_json"),multimodal:feature(true,slots,"consented_native_media"),embeddings:feature(true,configured(env,"GEMINI_API_KEY")&&f.semanticEnabled&&yes(env,"AKSARA_NATIVE_EMBEDDINGS"),"native_semantic"),functionCalling:feature(true,slots&&f.toolExecutionEnabled&&yes(env,"AKSARA_GEMINI_FUNCTIONS_ENABLED",true),"bounded_calculator")}),
   row("groq",{textToSpeech:feature(true,enabled("groq")&&f.toolExecutionEnabled&&env.STUDIO_DISABLED!=="true","studio_wav_explicit"),multimodal:feature(true,enabled("groq")&&env.AKSARA_IMAGE_FALLBACK_ENABLED!=="false","explicit_image_consent"),speechToText:feature(true,enabled("groq")&&f.toolExecutionEnabled,"explicit_audio_transcription"),reasoning:feature(true,enabled("groq"),"adaptive_chat"),browserSearch:feature(true,enabled("groq")&&f.toolExecutionEnabled&&yes(env,"AKSARA_GROQ_BROWSER_ENABLED",true),"public_only"),codeExecution:feature(true,enabled("groq")&&f.toolExecutionEnabled&&yes(env,"AKSARA_GROQ_CODE_ENABLED",true),"public_explicit"),structuredOutput:feature(true,enabled("groq"),"json_object"),functionCalling:feature(true,enabled("groq")&&f.toolExecutionEnabled,"bounded_calculator")}),
   row("workers_ai",{multimodal:feature(true,enabled("workers_ai")&&env.AKSARA_IMAGE_FALLBACK_ENABLED!=="false","single_image_native_vision_license_required"),structuredOutput:feature(true,enabled("workers_ai"),"json_object"),imageGeneration:feature(true,configured(env,"CLOUDFLARE_ACCOUNT_ID")&&configured(env,"CLOUDFLARE_API_TOKEN")&&env.STUDIO_DISABLED!=="true","studio_explicit_selection"),reasoning:feature(true,enabled("workers_ai"),"adaptive_chat"),functionCalling:feature(true,enabled("workers_ai")&&f.toolExecutionEnabled,"bounded_calculator"),rerank:feature(true,enabled("workers_ai")&&f.toolExecutionEnabled&&yes(env,"AKSARA_WORKERS_RERANK_ENABLED"),"public_only")}),
   row("openrouter",{reasoning:feature(true,enabled("openrouter"),"free_model_dependent"),multimodal:feature(true,enabled("openrouter")&&env.AKSARA_IMAGE_FALLBACK_ENABLED!=="false","consented_inline_media_catalogue_free_model"),webFetch:feature(true,enabled("openrouter")&&f.toolExecutionEnabled&&yes(env,"AKSARA_OPENROUTER_FETCH_ENABLED",true),"model_dependent"),paidSearch:feature(true,enabled("openrouter")&&f.toolExecutionEnabled&&yes(env,"AKSARA_OPENROUTER_PAID_SEARCH_ENABLED"),"explicit_owner_opt_in"),structuredOutput:feature(true,enabled("openrouter"),"json_object_model_dependent"),functionCalling:feature(true,enabled("openrouter")&&f.toolExecutionEnabled,"bounded_calculator_model_dependent")})
   ,row("sealion",{structuredOutput:feature(true,enabled("sealion"),"gateway_json_validation"),reasoning:feature(true,enabled("sealion")&&Mesh.seaModel(env)===Mesh.SEA_REASONING,"adaptive"),functionCalling:feature(true,enabled("sealion")&&f.toolExecutionEnabled&&Mesh.seaModel(env)===Mesh.SEA_INSTRUCT,"bounded_calculator"),embeddings:feature(true,enabled("sealion")&&f.toolExecutionEnabled&&yes(env,"AKSARA_SEALION_EMBEDDINGS_ENABLED"),"public_query_only")})
   ,row("crowllm",{functionCalling:feature(true,enabled("crowllm")&&f.toolExecutionEnabled,"zero_price_model_conditional"),structuredOutput:feature(true,enabled("crowllm"),"gateway_json_validation")})
   ,row("apisfreellm",{reasoning:feature(true,enabled("apisfreellm"),"adaptive_chat"),structuredOutput:feature(true,enabled("apisfreellm"),"openai_compatible")})
   ,row("nararouter",naraFeatures)
   ,{id:"ai_horde",configured:require("./lib/aksara-horde-queue").configured(env),features:{chat:feature(false,false,"queue_only"),imageToImage:feature(true,require("./lib/aksara-horde-queue").configured(env)&&env.STUDIO_DISABLED!=="true","studio_source_consent"),inpainting:feature(true,require("./lib/aksara-horde-queue").configured(env)&&env.STUDIO_DISABLED!=="true","studio_mask_consent"),imageGeneration:feature(true,require("./lib/aksara-horde-queue").configured(env)&&env.STUDIO_DISABLED!=="true","studio_queue_explicit_selection")}}
  ],
  shared:{nativeRead:f.researchEnabled&&f.toolExecutionEnabled,nativeCrawl:f.researchEnabled&&f.toolExecutionEnabled,calculator:f.toolExecutionEnabled,geminiSlots:slots,workersRest:Cloudflare.readiness(env).enabled,freeModelCount:freeModels.length,primaryModel:model}};
}
function wantsCode(r){
 if(r?.semanticWeb)return r.codeExecutionRequested===true&&r.purpose==="chat"&&!r.url&&!r.search&&!r.media?.length&&!r.files?.length&&!r.doc&&!r.skillContext;
 return r?.purpose==="chat"&&!r.url&&!r.search&&r.format!=="json"&&!r.media?.length&&!r.files?.length&&!r.doc&&!r.skillContext&&
 !/\b(?:jangan|tak nak|tidak mahu|do not|don't|never|without|tanpa)\s+(?:(?:kau|anda|please|tolong)\s+)?(?:jalankan|run|execute|laksanakan|uji|test)\b/i.test(r.q||"")&&!/^(?:(?:tolong|please|cuba|can you|could you|boleh kau)\s+)*(?:cara|bagaimana|macam mana|how|apa|what|terangkan|explain|tutorial|panduan|guide|contoh|example|describe|huraikan)\b/i.test(r.q||"")&&
 (/^(?:(?:tolong|please|cuba|boleh(?:kah)?(?: kau)?|can you|could you|aku nak kau|saya mahu)\s+)*(?:jalankan|run|execute|laksanakan|uji|test)\b.{0,45}\b(?:python|kod|code|script|skrip|program)\b/i.test(r.q||"")||/^(?:(?:tolong|please|cuba|can you|could you|boleh kau)\s+)*(?:tulis|bina|buat|write|create|build|generate)\b.{0,100}\b(?:python|kod|code|script|skrip|program)\b.{0,120}\b(?:dan|and|then|kemudian)\s+(?:jalankan|execute|run|uji|test)\b/i.test(r.q||""));
}
function geminiTools(r,research,flags,env=Credentials.env()){
 if(!flags.toolExecutionEnabled)return [];
 if(r.url&&research.status!=="page-read"&&yes(env,"ENABLE_URL_CONTEXT",true))return [{url_context:{}}];
 if(functionRequest(r)&&yes(env,"AKSARA_GEMINI_FUNCTIONS_ENABLED",true))return [{functionDeclarations:[{...FUNCTION_SPEC,parameters:{type:"OBJECT",properties:{expression:{type:"STRING"}},required:["expression"]}}]}];
 if(wantsCode(r)&&yes(env,"ENABLE_CODE_EXECUTION",true))return [{code_execution:{}}];
 return [];
}
function codeEvidence(candidate){
 const parts=candidate?.content?.parts||[];
 return parts.some(p=>p?.codeExecutionResult?.outcome==="OUTCOME_OK");
}
// Public search fallback uses Google metadata plus the provider's grounded synthesis.
// The synthesis is not presented as a quote from any one cited page.
async function googleFallback(q,{env=Credentials.env(),signal,deadline=Date.now()+5000,search=Google.search}={}){
 if(!yes(env,"AKSARA_GOOGLE_SEARCH_GROUNDING")||env.AKSARA_DISABLE_TOOLS==="true"||env.AKSARA_DISABLE_RESEARCH==="true"||!safeResearchQuery(q)||!Google.eligible({question:q,search:true},env)||!configured(env,"GEMINI_API_KEY")||deadline-Date.now()<1000||signal?.aborted)return null;
 const result=await search({question:q,apiKey:env.GEMINI_API_KEY,signal,deadline});
 if(result?.status!=="success"||!result.reply||!Array.isArray(result.sources))return null;
 const sources=result.sources.map(s=>({title:String(s.title||"Google Search").slice(0,140),url:Evidence.safeUrl(s.url),extract:"",kind:"google-grounding",verifiedLive:false})).filter(s=>s.url).slice(0,6);
 return sources.length?{status:"grounded-search",sources,groundedSummary:String(result.reply).slice(0,4000),tool:"google_search"}:null;
}
// A deterministic parser, not eval or shell. Only explicit, bounded arithmetic.
// No identifiers, functions, strings, files, network or executable code.
function arithmetic(expression){
 if(typeof expression!=="string"||expression.length>100||!/^[0-9.+*/()% \t-]+$/.test(expression))return null;
 const tokens=expression.match(/\d+(?:\.\d+)?|\.\d+|[()+*/%\-]/g)||[];
 if(tokens.join("")!==expression.replace(/\s/g,"")||tokens.length>64)return null;
 let i=0,depth=0;
 function primary(){if(++depth>16)throw Error("depth");let v,t=tokens[i++];
  if(t==="("){v=sum();if(tokens[i++]!==")")throw Error("paren");}
  else if(t==="+"||t==="-")v=(t==="-"?-1:1)*primary();
  else if(t&&/^(?:\d+(?:\.\d+)?|\.\d+)$/.test(t))v=Number(t);
  else throw Error("token");depth--;return v;}
 function product(){let v=primary();while(["*","/","%"].includes(tokens[i])){const op=tokens[i++],b=primary();v=op==="*"?v*b:op==="/"?v/b:v%b;}return v;}
 function sum(){let v=product();while(["+","-"].includes(tokens[i])){const op=tokens[i++],b=product();v=op==="+"?v+b:v-b;}return v;}
 try{const v=sum();return i===tokens.length&&Number.isFinite(v)&&Math.abs(v)<=1e15?v:null;}catch(_){return null;}
}
function calculation(r,flags){if(!flags.toolExecutionEnabled||r.purpose!=="chat"||r.url||r.search||r.media?.length||r.files?.length||r.doc||r.skillContext)return null;
 const m=String(r.q||"").trim().match(/^(?:kira|calculate|hitung|berapa)\s*:?\s*([0-9.+*/()% \t-]+)\??$/i);
 if(!m)return null;const value=arithmetic(m[1]);return value===null?null:{expression:m[1].trim(),value};}
function nativeFunctionProvider(id,env=Credentials.env()){
 return ["gemini","groq","workers_ai","openrouter","crowllm","nararouter"].includes(id)||id==="sealion"&&Mesh.seaModel(env)===Mesh.SEA_INSTRUCT;
}
function imageProvider(id,env=Credentials.env()){
 return id==="openrouter"||id==="groq"&&env.GROQ_FREE_CONFIRMED==="true"||id==="nararouter"&&(env.AKSARA_FREE_FALLBACKS==="true"||env===Credentials.env()&&Credentials.revision(id)!=="default")&&configured(env,"NARA_API_KEY");
}
const INLINE_AUDIO_FORMATS=Object.freeze({"audio/mpeg":"mp3","audio/wav":"wav","audio/mp4":"m4a","audio/ogg":"ogg","audio/webm":"webm"});
function inlineMediaParts(media){
 if(!Array.isArray(media)||media.length<1||media.length>4)return null;
 let total=0;const parts=[],modalities=new Set(["text"]);let pdfCount=0;
 for(const row of media){
  if(!row||typeof row.data!=="string"||row.data.length<4||row.data.length>5200000||
     row.data.length%4!==0||!/^[A-Za-z0-9+/]+={0,2}$/.test(row.data))return null;
  total+=row.data.length;if(total>5133332)return null;
  const mime=row.mimeType,uri="data:"+mime+";base64,"+row.data;
  if(["image/jpeg","image/png","image/webp"].includes(mime)){
   modalities.add("image");parts.push({type:"image_url",image_url:{url:uri}});
  }else if(Object.hasOwn(INLINE_AUDIO_FORMATS,mime)){
   modalities.add("audio");parts.push({type:"input_audio",input_audio:{data:row.data,format:INLINE_AUDIO_FORMATS[mime]}});
  }else if(["video/mp4","video/webm"].includes(mime)){
   modalities.add("video");parts.push({type:"video_url",video_url:{url:uri}});
  }else if(mime==="application/pdf"){
   modalities.add("file");parts.push({type:"file",file:{filename:"attachment-"+(++pdfCount)+".pdf",file_data:uri}});
  }else return null;
 }
 return {parts,modalities:[...modalities],nativePdf:pdfCount>0};
}
// Wire capabilities belong to existing adapters, not to an intent allowlist.
// An unregistered/unknown wire is explicit and cannot receive private bytes.
const MEDIA_WIRES=Object.freeze({
 gemini:{wire:"native_parts",modalities:["text","image","audio","video","file"],receipts:true},
 openrouter:{wire:"chat_parts",modalities:["text","image","audio","video","file"],catalogue:"free"},
 groq:{wire:"chat_parts",modalities:["text","image"],catalogue:"documented_vision"},
 nararouter:{wire:"chat_parts",modalities:["text","image","audio","video","file"],catalogue:"admitted_free"},
 sealion:{wire:"chat_parts",modalities:["text","image"],catalogue:"selected_metadata"},
 crowllm:{wire:"chat_parts",modalities:["text","image"],catalogue:"selected_metadata"},
 workers_ai:{wire:"binding",modalities:["text","image"],catalogue:"workers_vision"},
 apisfreellm:{wire:"chat_parts",modalities:["text"]}
});
function mediaWire(id){return MEDIA_WIRES[id]||null;}
function mediaWireAdmission(id,media,files,env=Credentials.env()){
 const adapter=mediaWire(id);
 if(!adapter)return {eligible:false,reason:"adapter_unavailable"};
 if(files?.length&&!adapter.receipts)return {eligible:false,reason:"provider_owned_receipt"};
 if(!adapter.receipts&&env.AKSARA_IMAGE_FALLBACK_ENABLED==="false")return {eligible:false,reason:"media_sharing_disabled"};
 if(adapter.receipts)return {eligible:true,adapter};
 const inline=inlineMediaParts(media);
 if(!inline)return {eligible:false,reason:"unsupported_media_container"};
 if(!inline.modalities.every(m=>adapter.modalities.includes(m)))return {eligible:false,reason:"wire_modality_unsupported"};
 return {eligible:true,adapter,inline};
}
function inlineMediaProvider(id,media,files,env=Credentials.env()){return mediaWireAdmission(id,media,files,env).eligible;}
function inlineMediaModel(catalog,modalities,format="default"){
 if(catalog?.status!=="ready"||!Array.isArray(modalities)||!modalities.length)return null;
 const candidates=(catalog.models||[]).filter(row=>typeof row.id==="string"&&/^[a-z0-9._/~:-]+(?:\/[a-z0-9._~:-]+)+:free$/i.test(row.id)&&
    !/(?:guard|moderation|classifier|safety)/i.test(row.id)&&Array.isArray(row.modalities)&&modalities.every(m=>row.modalities.includes(m)));
 return (format==="json"?candidates.find(row=>row.supportedParameters?.includes("response_format")):null)||candidates[0]||null;
}
function selectedMediaModel(catalog,allowed,modalities){
 if(catalog?.status!=="metadata_ready")return null;
 return allowed.map(id=>catalog.models.find(m=>m.id===id&&modalities.every(x=>m.inputModalities?.includes(x))&&m.outputModalities?.includes("text"))).find(Boolean)||null;
}
function imageConsent({question,purpose,media,files,doc,episode,synthesis,sensitive,format,consent=false},env=Credentials.env()){
 return purpose==="chat"&&!synthesis&&!sensitive&&!doc&&!episode&&!files?.length&&format!=="json"&&
 (consent===true||/^izin fallback imej:\s*\S/i.test(question))&&Array.isArray(media)&&media.length>=1&&media.length<=3&&
 media.every(m=>["image/jpeg","image/png","image/webp"].includes(m.mimeType)&&typeof m.data==="string"&&m.data.length<=4800000)&&
 env.AKSARA_IMAGE_FALLBACK_ENABLED!=="false";
}
function validJson(value){try{JSON.parse(value);return true;}catch(_){return false;}}
const FUNCTION_SPEC={name:"aksara_calculate",description:"Calculate the exact arithmetic expression explicitly requested by the user.",parameters:{type:"object",properties:{expression:{type:"string"}},required:["expression"],additionalProperties:false}};
const functionTool=()=>({type:"function",function:FUNCTION_SPEC});
function functionRequest(r){
 if(r?.semanticWeb){const expression=r.calculatorExpression;return r.purpose==="chat"&&typeof expression==="string"&&arithmetic(expression)!==null?{expression}:null;}
 if(r?.purpose!=="chat"||r.format==="json"||r.url||r.search||r.media?.length||r.files?.length||r.doc||r.skillContext)return null;
 const m=String(r.q||"").trim().match(/^(?:guna|use)\s+function calling\s*[:,-]?\s*(?:kira|calculate)\s*:?\s*([0-9.+*/()% \t-]+)\??$/i);
 if(!m||arithmetic(m[1])===null)return null;
 return {expression:m[1].trim()};
}
function executeFunction(name,args,expected){
 if(name!==FUNCTION_SPEC.name||!expected)return null;
 if(typeof args==="string"){if(args.length>500)return null;try{args=JSON.parse(args);}catch(_){return null;}}
 if(!args||Object.keys(args).length!==1||typeof args.expression!=="string"||args.expression.replace(/\s/g,"")!==expected.expression.replace(/\s/g,""))return null;
 const value=arithmetic(args.expression);
 return value===null?null:{expression:expected.expression,value};
}
async function rerankPublic(q,sources,{ai,env=Credentials.env(),signal}={}){
 if(!yes(env,"AKSARA_WORKERS_RERANK_ENABLED")||env.AKSARA_DISABLE_TOOLS==="true"||!safePublicQuery(q)||!ai||typeof ai.rerankPublic!=="function"||signal?.aborted)return sources;
 const list=sources.slice(0,6);
 if(list.length<2||list.some(x=>!["search-snippet","tavily-search"].includes(x.kind)||!x.extract))return sources;
 try{
  const rows=await ai.rerankPublic(q,list.map(x=>x.extract),{signal});
  if(!Array.isArray(rows)||rows.length!==list.length)return sources;
  const scores=new Map();
  for(const x of rows){const i=Number(x.id??x.index);if(!Number.isInteger(i)||i<0||i>=list.length||scores.has(i)||!Number.isFinite(x.score))return sources;scores.set(i,x.score);}
  return list.map((x,i)=>({...x,rerankScore:scores.get(i),rerankProvider:"workers_ai"})).sort((a,b)=>b.rerankScore-a.rerankScore);
 }catch(_){return sources;}
}
// Metadata-only discovery, manual health refresh, fixed provider endpoints.
// Never promote a discovered model to paid inference or claim it is operational.
const catalogCache=Credentials.scoped(()=>new Map());
const catalogPending=Credentials.scoped(()=>new Map());
const catalogFailures=Credentials.scoped(()=>new Map());
function positiveLimit(...values){
 for(const v of values){const n=Number(v);if(Number.isSafeInteger(n)&&n>0)return n;}
 return null;
}
function modelMetadata(provider,m){
 const arrays=[m.output_modalities,m.outputModalities,m.architecture?.output_modalities];
 const inputModalities=[...new Set([m.input_modalities,m.inputModalities,m.architecture?.input_modalities].filter(Array.isArray).flat().map(x=>String(x).toLowerCase()).filter(x=>["text","image","audio","video","file"].includes(x)))];
 const outputModalities=[...new Set(arrays.filter(Array.isArray).flat().map(x=>String(x).toLowerCase()).filter(x=>["text","image","video","audio","embedding"].includes(x)))];
 return {id:String(m.name&&provider==="gemini"?m.name.replace(/^models\//,""):m.id||"").slice(0,160),
 contextLength:positiveLimit(m.inputTokenLimit,m.context_length,m.context_window,m.max_context_length,m.max_input_tokens),
 outputLimit:positiveLimit(m.outputTokenLimit,m.max_output_tokens,m.max_completion_tokens,m.max_completion_length,m.top_provider?.max_completion_tokens),
 methods:Array.isArray(m.supportedGenerationMethods)?m.supportedGenerationMethods.filter(x=>typeof x==="string").slice(0,12):[],
 inputModalities,outputModalities};
}
function modelOutputDecision(provider,model,requested,now=Date.now(),exactMetadata=null){
 const row=catalogCache.get(provider)?.row;
 const cached=row?.status==="metadata_ready"&&now>=row.checkedAt&&now-row.checkedAt<600000?
 row.models.find(m=>m.id===model)?.outputLimit:null;
 const observed=positiveLimit(exactMetadata?.id===model?exactMetadata.outputLimit:null,cached);
 const grant=requested===null?null:positiveLimit(requested)||400;
 if(grant===null)return observed?{tokens:observed,source:"model_metadata"}:{tokens:null,source:"provider_default"};
 return observed?{tokens:Math.min(grant,observed),source:"model_and_grant"}:{tokens:grant,source:"request_grant"};
}
function modelOutputBudget(provider,model,requested,now=Date.now()){
 return modelOutputDecision(provider,model,requested,now).tokens;
}
async function discoverModels({env=Credentials.env(),providers=[],signal,fetchFn=fetch,now=Date.now()}={}){
 const enabled=id=>providers.some(p=>p.id===id);
 const specs=[
  {id:"gemini",key:env.GEMINI_API_KEY||env.GEMINI_API_KEY_2||env.GEMINI_API_KEY_3||env.GEMINI_API_KEY_4,url:"https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"},
  {id:"groq",key:enabled("groq")?env.GROQ_API_KEY:null,url:"https://api.groq.com/openai/v1/models"},
  {id:"openrouter",key:enabled("openrouter")?env.OPENROUTER_API_KEY:null,url:"https://openrouter.ai/api/v1/models"},
  ...require("./aksara-adaptive-mesh").NEW_PROVIDERS.map(p=>({id:p.id,key:enabled(p.id)?env[p.key]:null,url:p.url.replace(/\/chat\/completions$/,"/models")}))
 ];
 return Promise.all(specs.filter(s=>s.key).map(async spec=>{
  const fingerprint=require("node:crypto").createHash("sha256").update(String(spec.key)).digest("hex");
  const oldEntry=catalogCache.get(spec.id);
  const old=oldEntry?.fingerprint===fingerprint?oldEntry.row:null;
  if(old&&now>=old.checkedAt&&now-old.checkedAt<600000)return old;
  if(signal?.aborted)return {id:spec.id,status:"metadata_unavailable",models:[]};
  const failure=catalogFailures.get(spec.id);
  if(failure?.fingerprint===fingerprint&&now>=failure.at&&now-failure.at<30000)return failure.row;
  const pendingKey=spec.id+":"+fingerprint;
  if(catalogPending.has(pendingKey))return catalogPending.get(pendingKey);
  // Coalesce discovery across callers. One cancelled chat cannot invalidate
  // metadata requested by another; each lookup still has a short bound.
  const pending=(async()=>{
   const unavailable=()=>old?{...old,status:"metadata_stale"}:{id:spec.id,status:"metadata_unavailable",models:[]};
   try{
    const response=await fetchFn(spec.url,{headers:spec.id==="gemini"?{"x-goog-api-key":spec.key}:{Authorization:"Bearer "+String(spec.key).trim()},signal:AbortSignal.timeout(3000),redirect:"error",cache:"no-store"});
    if(!response.ok){const row={id:spec.id,status:"metadata_rejected",http:response.status,models:[]};catalogFailures.set(spec.id,{fingerprint,at:now,row});return row;}
    const data=await response.json(),list=spec.id==="gemini"?data.models:data.data;
    if(!Array.isArray(list))throw Error("catalog");
    const models=list.filter(m=>m&&typeof m==="object").map(m=>modelMetadata(spec.id,m)).filter(m=>/^[a-z0-9@._/:-]+$/i.test(m.id)).slice(0,150);
    const row={id:spec.id,status:"metadata_ready",models,checkedAt:now};catalogCache.set(spec.id,{fingerprint,row});catalogFailures.delete(spec.id);return row;
   }catch(_){const row=unavailable();catalogFailures.set(spec.id,{fingerprint,at:now,row});return row;}
  })();
  catalogPending.set(pendingKey,pending);
  try{return await pending;}finally{if(catalogPending.get(pendingKey)===pending)catalogPending.delete(pendingKey);}
 }));
}
async function embedPublic(q,sources,options={}){
 const ranked=sources;
 if(ranked.some(s=>Number.isFinite(s.rerankScore)))return ranked;
 const {env=Credentials.env(),signal,fetchFn=fetch}=options;
 if(!yes(env,"AKSARA_SEALION_EMBEDDINGS_ENABLED")||!yes(env,"AKSARA_FREE_FALLBACKS")||env.AKSARA_DISABLE_TOOLS==="true"||!configured(env,"SEALION_API_KEY")||!safePublicQuery(q)||signal?.aborted)return ranked;
 const list=ranked.slice(0,6);
 if(list.length<2||list.some(x=>!["search-snippet","tavily-search"].includes(x.kind)||!x.extract))return ranked;
 try{
  const input=[q,...list.map(x=>String(x.extract).slice(0,1200))];
  const timeout=signal?AbortSignal.any([signal,AbortSignal.timeout(2200)]):AbortSignal.timeout(2200);
  const res=await fetchFn("https://api.sea-lion.ai/v1/embeddings",{method:"POST",headers:{Authorization:"Bearer "+env.SEALION_API_KEY.trim(),"Content-Type":"application/json"},body:JSON.stringify({model:"aisingapore/SEA-LION-ModernBERT-Embedding-600M",input}),signal:timeout,redirect:"error"});
  if(!res.ok)return ranked;
  const data=await res.json();
  if(!Array.isArray(data.data)||data.data.length!==input.length)return ranked;
  const rows=[...data.data].sort((a,b)=>a.index-b.index);
  if(rows.some((row,i)=>row.index!==i||!Array.isArray(row.embedding)||row.embedding.length!==1024||row.embedding.some(n=>!Number.isFinite(n))))return ranked;
  const a=rows[0].embedding,normA=Math.hypot(...a);
  if(!normA||!Number.isFinite(normA))return ranked;
  const result=list.map((x,i)=>{const b=rows[i+1].embedding,normB=Math.hypot(...b);if(!normB||!Number.isFinite(normB))throw Error("invalid_vector");const score=a.reduce((sum,v,j)=>sum+(v/normA)*(b[j]/normB),0);return {...x,rerankScore:score,rerankProvider:"sealion"};});
  observe("sealion","embeddings",Date.now(),"aisingapore/SEA-LION-ModernBERT-Embedding-600M");
  return [...result.sort((a,b)=>b.rerankScore-a.rerankScore),...ranked.slice(6)];
 }catch(_){return ranked;}
}
const AUDIO_MODELS=Object.freeze({groq:{model:"whisper-large-v3",url:"https://api.groq.com/openai/v1/audio/transcriptions",key:"GROQ_API_KEY"}});
const AUDIO_EXT=Object.freeze({"audio/mpeg":"mp3","audio/wav":"wav","audio/mp4":"m4a","audio/ogg":"ogg","audio/webm":"webm"});
function audioRequest(r){
 const match=/^izin transkripsi groq\s*:?\s*$/i.exec(String(r.q||"").trim());
 return match&&r.purpose==="chat"&&!r.episode&&!r.doc&&!r.skillContext&&!r.files?.length&&!r.synthesis&&r.media?.length===1&&Object.hasOwn(AUDIO_EXT,r.media[0].mimeType)?{provider:"groq",audio:r.media[0]}:null;
}
async function transcribe(request,{env=Credentials.env(),signal,fetchFn=fetch}={}){
 const spec=AUDIO_MODELS[request?.provider],audio=request?.audio;
 if(!spec||!audio||!Object.hasOwn(AUDIO_EXT,audio.mimeType)||typeof audio.data!=="string"||audio.data.length>4800000||!/^[A-Za-z0-9+/]+={0,2}$/.test(audio.data))throw Object.assign(Error("Fail audio tidak sah."),{status:400});
 if(env.AKSARA_DISABLE_TOOLS==="true"||env.AKSARA_FREE_FALLBACKS!=="true"||!configured(env,spec.key)||env.GROQ_FREE_CONFIRMED!=="true")throw Object.assign(Error("Transkripsi provider belum tersedia."),{status:503});
 const body=new FormData();body.set("model",spec.model);body.set("file",new Blob([Buffer.from(audio.data,"base64")],{type:audio.mimeType}),"audio."+AUDIO_EXT[audio.mimeType]);
 const timeout=signal?AbortSignal.any([signal,AbortSignal.timeout(18000)]):AbortSignal.timeout(18000);
 const res=await fetchFn(spec.url,{method:"POST",headers:{Authorization:"Bearer "+env[spec.key].trim()},body,signal:timeout,redirect:"error"});
 if(!res.ok)throw Object.assign(Error("Transkripsi ditolak (HTTP "+res.status+")."),{status:res.status});
 const data=await res.json();
 if(typeof data.text!=="string"||!data.text.trim()||data.text.length>40000)throw Object.assign(Error("Transkripsi kosong atau tidak sah."),{status:502});
 observe(request.provider,"speechToText",Date.now(),spec.model);return {reply:data.text.trim(),provider:request.provider,model:spec.model,toolsUsed:["audio_transcription"],sources:[],researchStatus:"not_requested",reviewApplied:false};
}
function groqSources(data){
 const message=data?.choices?.[0]?.message,rows=[];
 for(const t of Array.isArray(message?.executed_tools)?message.executed_tools:[]){
  if(!/browser|search/i.test(String(t?.type||t?.name||"")))continue;
  const results=t?.search_results?.results;
  if(Array.isArray(results))for(const x of results.slice(0,12))rows.push({url:x?.url,title:x?.title});
 }
 for(const a of Array.isArray(message?.annotations)?message.annotations:[]){
  if(a?.type==="url_citation"){const x=a.url_citation||a;rows.push({url:x.url,title:x.title});}
 }
 const seen=new Set();
 return rows.flatMap(x=>{const url=Evidence.safeUrl(x.url);if(!url||seen.has(url))return [];seen.add(url);return [{url,title:String(x.title||new URL(url).hostname).slice(0,140)}];}).slice(0,6);
}
module.exports={mediaWire,mediaWireAdmission,selectedMediaModel,inlineMediaParts,inlineMediaProvider,inlineMediaModel,modelMetadata,modelOutputBudget,modelOutputDecision,evidence,nativeFunctionProvider,audioRequest,transcribe,imageProvider,groqSources,observe,embedPublic,imageConsent,discoverModels,functionTool,functionRequest,executeFunction,rerankPublic,manifest,wantsCode,geminiTools,codeEvidence,googleFallback,safePublicQuery,arithmetic,calculation,validJson};
