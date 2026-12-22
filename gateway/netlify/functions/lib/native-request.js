"use strict";
// The Android request protocol: validates every field into one internal request, and shapes and throttles responses.
// Native strategy is an untrusted, validated protocol, never an arbitrary system prompt.
const Brain=require("../aksara-shared-brain");
const Credentials=require("./adaptive-credentials");
const Intent=require("../aksara-native-intent");
const Mesh=require("../aksara-adaptive-mesh");
const Potential=require("../aksara-native-provider-potential");
const Upload=require("./aksara-large-upload");
const {boundedText,nativeReplyLimit}=require("./aksara-transport");
const {PROTECTED,PRIVATE}=require("./native-privacy");

const ORIGIN="https://aksara-native-gateway.netlify.app";
// The operator names the Gemini models through GEMINI_MODEL*; any well-formed Gemini model ID is usable,
// so a new model needs configuration, not a code change. The pattern only keeps the ID safe for the URL path.
const MODELS={has:value=>typeof value==="string"&&/^gemini-[a-z0-9][a-z0-9.-]{0,58}$/.test(value)};
const PROVIDERS=[...Mesh.CHAT_PROVIDERS];
const PURPOSES=new Set(["health","summary","reflection","chat","semantic","benchmark"]);
const TASKS=new Set(["health","summary","reflection","research","creative","technical","critical","general","semantic","benchmark"]);
const EFFORT=new Set(["low","medium","high"]);
const MIME=new Set(["application/pdf","image/jpeg","image/png","image/webp","image/gif","audio/mpeg","audio/wav","audio/mp4","audio/ogg","audio/webm","video/mp4","video/webm"]);
const rate=new Map();
function fail(status,message){return Object.assign(Error(message),{status});}
// Read-only Android receipts the originating Adaptive provider may reason over to compose its answer.
// Live facts are public timetable/forecast data the owner asked this provider about. Connector output,
// memory, workspace files, Studio history, task and media results stay on their own consent paths: for
// those the provider only learns that the call completed (or did not), never the content.
const replayable=new Set(["today.crypto","today.github","system.monitor","provider.health","system.registry","linux.inventory","linux.probe","live.weather","live.prayer"]);
// Bounded by the NATIVE_RESULTS envelope (150000 characters at 8000 per row), not by action type: the same
// read with different arguments (two places, two packages) is a legitimate comparison.
const MAX_NATIVE_RESULTS=16;
const WITHHELD={ok:"Completed on the owner's device; the result was shown to the owner directly and is not shared with you.",
 error:"Not completed on the owner's device; the owner sees the reason directly.",
 rejected:"Not executed: this call was not available, not valid or not authorized for this turn."};
function nativeResults(p,providers){
 const rows=p.nativeResults;
 if(!Array.isArray(rows)||!rows.length||rows.length>MAX_NATIVE_RESULTS||!providers.includes(p.nativeRecipient))throw fail(400,"Invalid native result scope.");
 const ids=new Set();
 return rows.map((row,index)=>{
  if(!row||typeof row!=="object"||Array.isArray(row)||Object.keys(row).some(k=>!["id","action","prompt","content","error","withheld"].includes(k)))
   throw fail(400,"Invalid native result.");
  // A call the device did not execute carries only its id: the provider learns it did not run.
  if(row.action===undefined){
   if(row.error!==true||typeof row.id!=="string"||!/^[A-Za-z0-9_.:-]{1,200}$/.test(row.id)||Object.keys(row).some(k=>!["id","error"].includes(k))||ids.has(row.id))
    throw fail(400,"Invalid native result.");
   ids.add(row.id);
   return {id:row.id,error:true,content:WITHHELD.rejected};
  }
  if(!Intent.ACTIONS.has(row.action)||row.action==="chat"||
     row.id!==undefined&&(typeof row.id!=="string"||!/^[A-Za-z0-9_.:-]{1,200}$/.test(row.id))||
     row.prompt!==undefined&&(typeof row.prompt!=="string"||row.prompt.length>850||PROTECTED.test(row.prompt))||
     row.error!==undefined&&typeof row.error!=="boolean"||row.withheld!==undefined&&row.withheld!==true)
   throw fail(400,"Invalid native result.");
  const id=row.id||"result-"+index;
  if(ids.has(id))throw fail(400,"Invalid native result scope.");
  ids.add(id);
  const base={id,action:row.action,...(row.prompt?{prompt:row.prompt}:{}),...(row.error?{error:true}:{})};
  // Private or side-effect results never travel: a fixed status replaces the content.
  if(row.withheld===true||!replayable.has(row.action)){
   if(row.content!==undefined&&row.content!=="")throw fail(400,"Invalid native result.");
   return {...base,content:row.error?WITHHELD.error:WITHHELD.ok};
  }
  if(typeof row.content!=="string"||!row.content.trim()||row.content.length>8000||PROTECTED.test(row.content))
   throw fail(400,"Invalid native result.");
  return {...base,content:row.content};
 });
}
function validate(p){
 if(!p||p.nativeProtocol!==1||!p.nativePlan||typeof p.nativePlan!=="object")throw fail(400,"Native protocol tidak disokong.");
 const n=p.nativePlan;
 if(!PURPOSES.has(n.purpose)||!TASKS.has(n.task)||!EFFORT.has(n.effort))throw fail(400,"Native plan tidak sah.");
 const purpose=p.nativeBenchmark===true?"benchmark":typeof p.semanticQuery==="string"?"semantic":p.providerStatus===true||p.probe===true?"health":p.summarize===true?"summary":n.purpose==="reflection"?"reflection":"chat";
 if(n.purpose!==purpose||purpose!=="chat"&&n.task!==purpose)throw fail(400,"Native purpose tidak sepadan.");
 const benchmarkProvider=purpose==="benchmark"?(p.benchmarkProvider===undefined?"gemini":p.benchmarkProvider):null;
 if(purpose==="benchmark"&&!Mesh.CHAT_PROVIDERS.includes(benchmarkProvider))throw fail(400,"Provider benchmark teks tidak disokong.");
 const rawQ=typeof p.question==="string"?p.question.trim():"";
 const visionSearchRequested=p.cameraVisionSearch===true||rawQ.startsWith("CAMERA_VISION_SEARCH:");
 const cameraQuestion=rawQ.replace(/^CAMERA_VISION_SEARCH:\s*/i,"").trim();
 const q=cameraQuestion;
 if(q.length>32000||!["health","summary","semantic","benchmark"].includes(purpose)&&!q)throw fail(400,"Soalan tidak sah.");
 if(p.history!=null&&!Array.isArray(p.history))throw fail(400,"Sejarah tidak sah.");
 const raw=Array.isArray(p.history)?p.history:[];
 if(raw.length>24||raw.some(m=>!m||!["user","assistant"].includes(m.role)||typeof m.content!=="string"||m.content.length>32000)||raw.reduce((a,m)=>a+m.content.length,0)>120000)throw fail(400,"Had konteks native dilanggar.");
 // Preserve the exact native-selected order. Never call Web Context.selectHistory.
 const history=raw.map(m=>({role:m.role,content:m.content}));
 if(p.media!=null&&!Array.isArray(p.media))throw fail(400,"Media tidak sah.");
 const media=p.media||[];
 if(media.length>4||media.some(m=>!m||!MIME.has(m.mimeType)||typeof m.data!=="string"||m.data.length<4||m.data.length>5200000||!/^[A-Za-z0-9+/]+={0,2}$/.test(m.data))||media.reduce((a,m)=>a+m.data.length,0)>5133332)throw fail(400,"Had media native dilanggar.");
 let files;try{files=Upload.parseReceipts(p.fileUploads);}catch(_){throw fail(400,"Resit lampiran besar tidak sah.");}
 const notes=boundedText(p.memoryNotes,8000),summary=boundedText(p.summary,4000),doc=boundedText(p.documentText,40000);
 // Chat Skill Plugins are retired: no skill guidance is accepted or injected into a provider prompt.
 if(p.skillContext!=null&&p.skillContext!=="")throw fail(400,"Skill Plugins telah dihentikan dalam Chat.");
 const episode=boundedText(p.episodicContext,4500);
 const priorImagePrompt=p.nativeIntentOnly===true&&typeof p.nativeIntentImageContext==="string"&&p.nativeIntentImageContext.length<=850&&!PRIVATE.test(p.nativeIntentImageContext)?p.nativeIntentImageContext.trim():"";
 const documentName=boundedText(p.documentName,200);
 if(episode&&(purpose!=="chat"||!/^rujuk sesi lama:/i.test(q)))throw fail(400,"Rujukan episodik memerlukan permintaan eksplisit.");
 const ideas=Array.isArray(p.thoughtLedger)?p.thoughtLedger.slice(-8).map(x=>boundedText(x?.idea,170)).filter(Boolean):[];
 const taskInference=p.adaptiveTaskInference===true;
 const modernPoolRequested=p.equalProviderPool===true&&purpose==="chat"&&(p.nativeSynthesis!==true||taskInference);
 const legacyScopedGrant=!Object.hasOwn(p,"equalProviderPool")&&purpose==="chat"&&p.nativeSynthesis!==true&&p.contextFallback===true&&n.contextFallback===true&&!!(episode)&&!PROTECTED.test(q)&&(!episode||!PROTECTED.test(episode))&&(!doc||p.documentFallbackConsent===true&&!PROTECTED.test(doc))&&(!(media.length||files.length)||p.imageFallbackConsent===true);
 const equalPool=modernPoolRequested&&n.equalProviderPool===true||legacyScopedGrant;
 // Definition-only exception for ordinary inference; public/connector and synthesis checks are unchanged.
 const credentialDefinition=/^(?:apa itu|apakah maksud|what is|what are|explain|terangkan|jelaskan)\s+(?:(?:a|an)\s+)?(?:api keys?|passwords?|kata laluan|private keys?|access keys?|seed phrases?|recovery codes?|credentials?|otp|pin number)[?.!]*$/i;
 const modelBlocked=PROTECTED.test(q)&&!(equalPool&&credentialDefinition.test(q.trim()));
 const inferenceBlocked=equalPool?modelBlocked:PRIVATE.test(q);
 const privateContext=n.private===true||PRIVATE.test(q)||!!(history.length||priorImagePrompt||episode||notes||summary||doc||ideas.length||media.length||files.length||purpose==="summary"||purpose==="reflection"||purpose==="semantic"||purpose==="benchmark");
 const visionSearch=visionSearchRequested&&purpose==="chat"&&n.visionSearch===true&&media.length>=1&&media.length<=3&&media.every(m=>["image/jpeg","image/png","image/webp"].includes(m.mimeType))&&!files.length&&!doc&&!PRIVATE.test(q);
 if(visionSearchRequested&&!visionSearch)throw fail(400,"Camera Vision Search memerlukan satu hingga tiga imej yang sah tanpa dokumen atau konteks peribadi.");
 const requested=Array.isArray(n.providers)?[...new Set(n.providers.filter(x=>Mesh.CHAT_PROVIDERS.includes(x)))]:[];
 // Full text context requires explicit consent from the updated client. Older clients retain reduced-context behavior. Private context stays excluded from public tools and cross-review.
 const textContextGrant=p.contextFallback===true&&n.contextFallback===true&&purpose==="chat"&&p.nativeSynthesis!==true&&!inferenceBlocked&&!episode&&!doc&&!media.length&&!files.length;
 const imageFallback=Potential.imageConsent({question:q,purpose,media,files,doc,episode,synthesis:p.nativeSynthesis===true,sensitive:inferenceBlocked,format:visionSearch?"default":n.format,consent:p.imageFallbackConsent===true});
 const documentFallback=p.documentFallbackConsent===true&&purpose==="chat"&&p.nativeSynthesis!==true&&!inferenceBlocked&&!episode&&!media.length&&!files.length&&!!doc&&typeof p.documentText==="string"&&p.documentText.length<=40000&&!(equalPool?PROTECTED.test(doc):PRIVATE.test(doc));

 if(modernPoolRequested&&!equalPool)throw fail(400,"Equal provider pool protocol mismatch.");
 const maintenancePool=p.maintenancePool===true&&n.maintenancePool===true&&["summary","reflection"].includes(purpose)&&
    !doc&&!media.length&&!files.length&&!episode;
 if(p.maintenancePool===true&&!maintenancePool)throw fail(400,"Invalid maintenance pool scope.");
 // Independent input grants compose; none grants authority for another scope.
 // A modern admitted request is delivered intact to its compatible provider.
 const extraContext=!!(history.length||priorImagePrompt||episode||notes||summary||ideas.length);
 const ordinaryContext=!!(history.length||priorImagePrompt||notes||summary||ideas.length);
 const fullContextConsent=p.contextFallback===true&&n.contextFallback===true;
 const modernAdmission=equalPool&&!modelBlocked&&(!ordinaryContext||fullContextConsent)&&
    (!episode||/^rujuk sesi lama:/i.test(q)&&!PROTECTED.test(episode))&&
    (!doc||p.documentFallbackConsent===true&&typeof p.documentText==="string"&&p.documentText.length<=40000&&!PROTECTED.test(p.documentText))&&
    (!(media.length||files.length)||p.imageFallbackConsent===true||imageFallback);
 if(equalPool&&!modernAdmission)throw fail(403,"Adaptive context is not authorized for the provider pool. Enable Context Sharing or use an explicitly selected provider / local mode.");
 const scopedTextGrant=modernAdmission&&!doc&&!media.length&&!files.length&&!!episode;
 const nativeMediaGrant=modernAdmission&&!!(media.length||files.length);
 const contextFallback=equalPool?modernAdmission&&fullContextConsent:textContextGrant;
 const protectedRoute=privateContext&&!contextFallback&&!documentFallback;
 const pinnedMemoryProvider=typeof p.memoryProposalProvider==="string"?p.memoryProposalProvider:"";
 const memoryProposalPool=p.memoryProposalPool===true&&n.memoryProposalPool===true;
 if((p.memoryProposalPool===true||n.memoryProposalPool===true)&&
    !(memoryProposalPool&&!pinnedMemoryProvider&&purpose==="chat"&&p.nativeSynthesis===true&&!modelBlocked&&!extraContext&&!doc&&!media.length&&!files.length&&
      p.nativeIntentOnly!==true&&p.contextFallback!==true&&n.contextFallback!==true&&n.format==="json"&&requested.length>0))
   throw fail(400,"Invalid cooperative memory proposal scope.");
 if(pinnedMemoryProvider&&!(purpose==="chat"&&p.nativeSynthesis===true&&!modelBlocked&&!extraContext&&!doc&&!media.length&&!files.length&&requested.length===1&&requested[0]===pinnedMemoryProvider))throw fail(400,"Invalid isolated memory proposal route.");
 // Benchmarks select their own explicit test recipient; embeddings retain their actual wire contract.
 // Unnegotiated protected legacy clients keep only their historical authorized recipient, never silently inject one.
 let providers=pinnedMemoryProvider?[pinnedMemoryProvider]:memoryProposalPool?requested:maintenancePool?requested:equalPool?requested:purpose==="benchmark"?[benchmarkProvider]:purpose==="semantic"?requested.filter(id=>id==="gemini"):imageFallback?requested:protectedRoute?requested.filter(id=>id==="gemini"):requested;
 if(!providers.length)throw fail(400,equalPool?"No authorized and capable Adaptive provider is available.":protectedRoute?"No authorized provider for this protected context.":"Tiada provider native dipilih.");
 const taskRoute=p.adaptiveTaskRoute??null;
 if(taskRoute&&!taskInference||taskInference&&(purpose!=="chat"||pinnedMemoryProvider||memoryProposalPool||maintenancePool||p.nativeIntentOnly===true||visionSearch||media.length||files.length))
  throw fail(400,"Invalid project inference scope.");
 if(taskRoute){
  if(typeof taskRoute!=="object"||!providers.includes(taskRoute.provider)||typeof taskRoute.model!=="string"||!/^[A-Za-z0-9@._:/-]{1,140}$/.test(taskRoute.model)||taskRoute.provider==="gemini"&&!MODELS.has(taskRoute.model))
   throw fail(403,"Project model is not admitted.");
  providers=[taskRoute.provider];
 }
 const semanticWeb=equalPool&&p.nativeIntentRouting===true&&!p.nativeIntentResolved&&!p.nativeSynthesis;
 let observations=null;
 if(Object.hasOwn(p,"nativeResults")){
  if(!semanticWeb||!contextFallback||taskInference||episode||doc||media.length||files.length||
     p.publicEvidence||p.nativeIntentOnly||p.calculatorOnly||p.inlineMemoryNonce||visionSearch)
   throw fail(400,"Native result requires authorized Adaptive chat.");
  observations=nativeResults(p,providers);
  providers=[p.nativeRecipient];
 }
 const priorResearchStatus=contextFallback&&semanticWeb&&typeof p.priorResearchStatus==="string"&&new Set(["not-configured-or-ineligible","not-eligible","research_unavailable","research_no_verified_evidence","no_configured_search_capability","provider_research_required","public_query_not_admitted","native_unavailable","grounded-search","provider-search","search-snippets","page-read","web_search","research_partial","upstream-timeout"]).has(p.priorResearchStatus)?p.priorResearchStatus:"";
 const webSearchEnabled=p.webSearchEnabled!==false;
 // Research, page reads and crawls are never inferred from the wording of the message. The selected
 // provider either uses its own native web tool or proposes web.search / web.read / web.crawl through the
 // structured intent call; the proposal is validated after inference (see the decision handling below).
 // The only client-side grant is the explicit `/umum` command (publicEvidence): one isolated public query,
 // carrying no history, memory, attachment or guide. It is a protocol flag, never inferred from wording.
 const publicQuery=p.publicEvidence===true&&webSearchEnabled&&purpose==="chat"&&p.nativeSynthesis!==true&&!PRIVATE.test(q)&&
    !history.length&&!episode&&!doc&&!media.length&&!files.length&&q.length>=4&&q.length<=180?q:null;
 const url=null,crawl=false,search=!!publicQuery;
 const webQuery=publicQuery||q.slice(0,180);
 // This only affects answer planning after actual admission; never a grant
 // for attachments, tools, web access or a second inference recipient.
 const providerContextAnswer=equalPool&&modernAdmission&&n.contextAnswerMode==="provider"&&
    purpose==="chat"&&!!(doc||media.length||files.length)&&!episode&&!visionSearch&&
    (!doc||p.documentFallbackConsent===true)&&(!(media.length||files.length)||p.imageFallbackConsent===true)&&
    p.nativeSynthesis!==true&&p.nativeIntentOnly!==true&&p.calculatorOnly!==true&&!q.startsWith("/");
 const task=(providerContextAnswer||semanticWeb)&&!search&&!visionSearch?"general":n.task==="research"&&!url&&!search&&!visionSearch?"general":n.task;
 const effort=(providerContextAnswer||semanticWeb)&&EFFORT.has(n.effort)?n.effort:Mesh.effort(q,{...n,task},purpose);
 const reasoning=!providerContextAnswer&&["direct","repair","continuity","analysis"].includes(n.reasoning)?n.reasoning:"direct";
 const format=!providerContextAnswer&&["json","one_sentence","two_sentences","three_sentences","concise","default"].includes(n.format)?n.format:"default";
 const preferred=history.length&&providers.includes(n.preferredProvider)?n.preferredProvider:"";
 const synthesis=p.nativeSynthesis===true;
 const providerManagedOutput=purpose==="chat"&&!synthesis&&p.nativeIntentOnly!==true&&p.calculatorOnly!==true&&!visionSearch&&n.outputBudgetMode==="provider";
 const outputBudget=providerManagedOutput?null:Mesh.budget(effort,format,n.outputBudget);
 return {q,purpose,observations,replyLimit:nativeReplyLimit(p.nativeReplyEnvelope),knowledgeIds:Brain.validIds(p.knowledgeIds),benchmarkProvider,task,effort,mode:p.thoughtMode==="gelap"?"gelap":"cahaya",history,media,files,notes,summary,doc,documentName,episode,ideas,priorImagePrompt,privateContext,equalPool,maintenancePool,scopedTextGrant,nativeMediaGrant,contextFallback,imageFallback,documentFallback,providers,url:synthesis?null:url,crawl:!synthesis&&crawl,webQuery,publicQuery:synthesis?null:publicQuery,reasoning,format,preferred,outputBudget,search:!synthesis&&search,webSearchEnabled,semanticWeb,priorResearchStatus,visionSearch,taskInference,taskRoute};
}
function response(status,data){return {statusCode:status,headers:{"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Access-Control-Allow-Origin":Credentials.env().ALLOWED_ORIGIN||ORIGIN,"Access-Control-Allow-Methods":"POST, OPTIONS","Access-Control-Allow-Headers":"Content-Type"},body:status===204?"":JSON.stringify({...data,nativeProtocol:1})};}
function throttle(ip,purpose="chat",now=Date.now(),buckets=rate){
 const lane=purpose==="chat"?"chat":purpose==="health"?"health":"aux";
 const key=lane+":"+ip,limit=lane==="chat"?12:lane==="health"?3:4;
 for(const [k,v] of buckets)if(now-v.start>=60000)buckets.delete(k);
 if(buckets.size>=4500&&!buckets.has(key))return true;
 const slot=buckets.get(key)||{start:now,count:0};slot.count++;buckets.set(key,slot);return slot.count>limit;
}
module.exports={fail,MODELS,response,PROVIDERS,throttle,ORIGIN,validate,MAX_NATIVE_RESULTS,replayable};
