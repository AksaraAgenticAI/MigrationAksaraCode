"use strict";
const {say}=require("./app-language");
// Provider diagnostics: connection probes, cached health rows and the owner's model benchmark.
const Cap=require("../aksara-capabilities");
const Ilmu=require("./aksara-ilmu");
const Credentials=require("./adaptive-credentials");
const Environment=require("../aksara-environment-catalogue");
const Horde=require("./aksara-horde-queue");
const Mesh=require("../aksara-adaptive-mesh");
const Potential=require("../aksara-native-provider-potential");
const Router=require("../aksara-native-provider-router");
const Runtime=require("../aksara-native-runtime-v5").sharedRuntime;
const {requestControl}=require("./aksara-transport");
const {fail,PROVIDERS}=require("./native-request");
const {IDENTITY_REVISION}=require("./native-prompt");
const {gemini,Pool,modelFor}=require("./native-gemini");

const recent=Credentials.scoped(()=>new Map());
async function modelBenchmark(r,signal,deadline,ai,{geminiCall=gemini,routerCall=Router.complete}={}){
 const provider=r.benchmarkProvider;
 if(!Mesh.CHAT_PROVIDERS.includes(provider))throw fail(400,say("This provider is not supported for the text benchmark.","Provider benchmark teks tidak disokong."));
 const system="Ikut format jawapan secara tepat; tiada penerangan.";
 const cases=[
  {name:"Arithmetic exact",question:"Balas hanya nombor: 37 darab 24.",check:x=>x.trim()==="888"},
  {name:"Structured JSON",question:"Balas objek JSON sahaja dengan medan ok bernilai true dan count bernilai 3.",check:x=>{try{const v=JSON.parse(x.trim());return v.ok===true&&v.count===3&&Object.keys(v).length===2;}catch(_){return false;}}}
 ];
 const checks=[];let model="";
 for(const c of cases){
  if(signal.aborted||deadline-Date.now()<3000)break;
  const result=provider==="gemini"
   ?await geminiCall({purpose:"benchmark",history:[],files:[],media:[],effort:"low",format:"default",outputBudget:512},system,c.question,[],{signal,deadline})
   :await routerCall({system,history:[],question:c.question,maxTokens:512,only:[provider],cloudflareAI:ai,deadline,timeoutMs:Math.min(10000,Math.max(1,deadline-Date.now())),signal,reasoningLevel:"low",synthetic:true});
  if(result?.provider!==provider||typeof result.model!=="string"||!result.model.trim()||typeof result.reply!=="string"||!result.reply.trim()||(model&&model!==result.model))break;
  model=result.model;checks.push({name:c.name,pass:c.check(result.reply)});
 }
 return {provider,model,checks,passed:checks.filter(c=>c.pass).length,total:cases.length,completed:checks.length===cases.length,scope:"live_exact_contract_not_general_intelligence"};
}
function healthProbeResult(id,result,start,now=Date.now(),error=null){
 const reply=typeof result?.reply==="string"?result.reply.trim():"";
 // Router.complete already validates a non-empty chat response for this exact provider.
 // Free-tier models may return a natural-language acknowledgement instead of literal "OK".
 if(reply&&result.provider===id){
  const usage=require("./aksara-provider-usage").normalize(id,id==="gemini"?result.data?.usageMetadata:result.usage);
  return {id,status:"online",model:result.model,reason:id==="apisfreellm"?"anonymous_free_inference_verified":"synthetic_inference_verified",http:200,latencyMs:now-start,checkedAt:now,...(usage?{usage}:{})};
 }
 const failure=result?.attempts?.find(a=>a.provider===id);
 const code=Number(error?.status||failure?.status)||0;
 const failureReason=String(failure?.reason||"").toLowerCase();
 const reason=error?.name==="AbortError"||error?.name==="TimeoutError"||failureReason==="timeout"?"probe_timeout":
  code===429?"probe_rate_limit":code===401?"probe_auth_rejected":code===403?"probe_access_denied":code?"probe_rejected":
  failureReason==="upstream"?"probe_upstream_unavailable":failureReason==="empty_output"?"probe_empty_output":
  failureReason==="request_failed"?"probe_transport_error":result?.reply?"probe_inconclusive":
  failure||error?"probe_transport_or_no_output":"probe_not_attempted";
 return {id,status:code?"offline":reason==="probe_timeout"?"timeout":"unverified",reason,...(code>=100&&code<=599?{http:code}:{}),...(failure?.retryAfterSeconds?{retryAfterSeconds:failure.retryAfterSeconds}:{}),latencyMs:now-start,checkedAt:now};
}
function resolveProviderHealth({id,enabled,old,observed,cooldown,pool=[],probe,now,model}){
 const inferenceRecent=observed.at>0&&now-observed.at<90000;
 const realSuccess=old&&now-old.at<90000&&old.at>=observed.at;
 const allSlotsBad=id==="gemini"&&pool.length>0&&pool.every(p=>p.status==="offline"||p.status==="degraded");
 const extra={...(id==="gemini"?{pool}:{}),...(observed.at?{lastInference:{http:observed.status,checkedAt:observed.at,latencyMs:observed.ms}}:{}),...(probe?{connectionProbe:{http:probe.http,reason:probe.reason,checkedAt:probe.checkedAt,latencyMs:probe.latencyMs,model:probe.model,...(probe.usage?{usage:probe.usage}:{})}}:{})};
 if(!enabled)return {id,status:"off",reason:"not_configured",...extra};
 if(cooldown)return {id,status:"offline",model,reason:observed.status===429?"rate_limit":"cooldown",retryAfterSeconds:cooldown,...(observed.status>=400?{http:observed.status}:{}),...extra};
 if(probe?.http>=400&&(!realSuccess||Number(probe.checkedAt||0)>old.at))return {...probe,...extra};
 if(realSuccess)return {id,status:"online",model:old.model,reason:"recent_reply",http:200,latencyMs:observed.ms||undefined,...extra};
 if(inferenceRecent&&observed.status>=400)return {id,status:"degraded",model,reason:"recent_inference_failure",http:observed.status,...extra};
 if(allSlotsBad)return {id,status:"degraded",model,reason:"gemini_slots_degraded",...extra};
 if(probe)return {...probe,...extra};
 return {id,status:"ready",model,reason:"native_gateway_configured",...extra};
}
function statusSnapshot(ai,freeModels=null,probes=[]){
 const configuredProviders=Router.configured(ai);
 const available=configuredProviders.map(p=>p.id);
 const pool=Pool.snapshot(Credentials.env(),modelFor("low"));
 const now=Date.now(),routerHealth=Router.availability(ai);
 const providers=PROVIDERS.map(id=>({...resolveProviderHealth({
  id,enabled:id==="gemini"?pool.length>0:available.includes(id),old:recent.get(id),observed:Runtime.get(id,now),
  cooldown:Math.max(0,Math.ceil((Runtime.get(id,now).until-now)/1000),routerHealth.find(p=>p.provider===id)?.retryAfterSeconds||0),
  pool,probe:probes.find(p=>p.id===id),now,model:id==="gemini"?modelFor("low"):recent.get(id)?.model||configuredProviders.find(p=>p.id===id)?.model
 }),credentialRevision:Credentials.revision(id)}));
 return {ok:true,providers,adaptiveCredentialRevision:1,checkedAt:Date.now(),capabilities:Cap.manifest(),environmentCatalogue:Environment.snapshot(),providerPotential:Potential.manifest({providers:Router.configured(ai),model:modelFor("high"),freeModels:freeModels?.models||[]}),nativeCore:true,nativeRevision:5,nativePatch:"adaptive-mesh-v1-v5",identityRevision:IDENTITY_REVISION,providerHealthRevision:3,nativeParityRevision:3,postForgeRepairRevision:1,freeModels:freeModels||{status:"unavailable",models:[],total:0},runtime:Runtime.diagnostics()};
}
const healthProbes=Credentials.scoped(()=>({at:0,rows:[],pending:null}));
const providerProbePending=Credentials.scoped(()=>new Map());
function freshProbeRows(now=Date.now()){return healthProbes.rows.filter(row=>now-row.checkedAt>=0&&now-row.checkedAt<healthProbeCacheTtl());}
function probeIds(ids,target=""){return [...new Set(ids)].filter(id=>PROVIDERS.includes(id)&&(!target||id===target));}
function healthProbeCacheTtl(){return 90000;}
function healthProbeCacheFresh(now=Date.now(),force=false){
 return !force&&healthProbes.at>0&&now-healthProbes.at<healthProbeCacheTtl();
}
function healthProbeBudget(id){return id==="openrouter"?15000:11000;}
const manualProbeAllowed=env=>env.AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE!=="false";
// A connection check is deliberately not generateContent: Refresh must not spend
// Gemini generation quota or change the chat credential pool / cooldown.
async function probeGeminiConnection({signal,fetchFn=fetch,env=Credentials.env(),now=Date.now}={}){
 const start=now(),model=modelFor("low"),slot=Pool.configured(env)[0];
 if(!slot)return null;
 try{
  const response=await fetchFn("https://generativelanguage.googleapis.com/v1beta/models/"+encodeURIComponent(model),{method:"GET",headers:{"x-goog-api-key":slot.apiKey},signal,redirect:"error"});
  const http=response.status;
  if(response.body?.cancel)await response.body.cancel().catch(()=>{});
  return {id:"gemini",status:response.ok?"ready":"offline",model,reason:response.ok?"model_metadata_verified":http===429?"metadata_rate_limit":"metadata_rejected",http,latencyMs:now()-start,checkedAt:now()};
 }catch(_){
  return {id:"gemini",status:"ready",model,reason:"metadata_inconclusive",latencyMs:now()-start,checkedAt:now()};
 }
}
async function probeOneProvider(ai,id){
 if(providerProbePending.has(id))return providerProbePending.get(id);
 const pending=(async()=>{
   const start=Date.now();
   if(Runtime.get(id,start).until>start)return null;
   const routerWait=Router.availability(ai).find(p=>p.provider===id)?.retryAfterSeconds||0;
   if(routerWait>0)return null;
   const budget=healthProbeBudget(id);
   const control=requestControl(budget);
   try{
    if(id==="gemini")return await probeGeminiConnection({signal:control.signal});
    if(id===Ilmu.ID)return await Ilmu.probe({signal:control.signal});
    if(id==="ai_horde")return await Horde.probe({signal:control.signal});
    const question="Balas dengan perkataan OK sahaja.";
    const system="Ujian sambungan sintetik. Balas OK sahaja.";
    const attempt=async timeoutMs=>{
     try{
      const result=await Router.complete({system,history:[],question,maxTokens:512,only:[id],cloudflareAI:ai,deadline:start+budget-500,timeoutMs,signal:control.signal,reasoningLevel:"low",synthetic:true});
      const verified=healthProbeResult(id,result,start);
      if(verified.status==="online")Potential.observe(id,"chat",verified.checkedAt,result.modelReported===false?"":verified.model);
      return verified;
     }catch(error){return healthProbeResult(id,null,start,Date.now(),error);}
    };
    return await attempt(budget-1000);
   }catch(error){
    return healthProbeResult(id,null,start,Date.now(),error);
   }finally{control.close();}
 })();
 providerProbePending.set(id,pending);
 try{return await pending;}finally{if(providerProbePending.get(id)===pending)providerProbePending.delete(id);}
}
async function probeProviders(ai,{force=false,target=""}={}){
 const now=Date.now();
 const ids=probeIds(["gemini",...Router.configured(ai).map(p=>p.id)].filter(id=>id!=="gemini"||Pool.configured().length>0),target);
 if(target){
  if(!ids.length)return [];
  const row=await probeOneProvider(ai,target);
  const previous=freshProbeRows().filter(item=>item.id!==target);
  healthProbes.rows=[...previous,...(row?[row]:[])];
  return row?[row]:[];
 }
 if(healthProbeCacheFresh(now,force))return freshProbeRows();
 if(healthProbes.pending)return healthProbes.pending;
 healthProbes.pending=(async()=>{
  const rows=(await Promise.all(ids.map(id=>probeOneProvider(ai,id)))).filter(Boolean);
  healthProbes.at=Date.now();healthProbes.rows=rows;return rows;
 })();
 try{return await healthProbes.pending;}finally{healthProbes.pending=null;}
}
module.exports={manualProbeAllowed,healthProbeCacheFresh,providerProbePending,healthProbes,probeProviders,freshProbeRows,statusSnapshot,recent,modelBenchmark,probeIds,probeGeminiConnection,resolveProviderHealth,healthProbeResult,healthProbeCacheTtl,healthProbeBudget};
