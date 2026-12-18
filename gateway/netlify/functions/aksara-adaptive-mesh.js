"use strict";
// No extra model call: classify a turn locally, retain explicit deep requests.
const CHAT_PROVIDERS=Object.freeze(["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter"]);
const SEA_REASONING="aisingapore/Llama-SEA-LION-v3.5-70B-R";
const SEA_INSTRUCT="aisingapore/Qwen-SEA-LION-v4.5-27B-IT";
function seaModel(env=process.env){return env.SEALION_MODEL===SEA_INSTRUCT?SEA_INSTRUCT:SEA_REASONING;}
const NARA_MODELS=Object.freeze(["mistral-medium-free","glm-5.3-flash-free","muse-ember-1.1-free","subq-savant-1.4"]);
const NEW_PROVIDERS=Object.freeze([
 {id:"sealion",key:"SEALION_API_KEY",allow:null,url:"https://api.sea-lion.ai/v1/chat/completions",model:seaModel()},
 {id:"crowllm",key:"CROWLLM_API_KEY",allow:null,url:"https://crowllm.com/v1/chat/completions",model:"solar-mini4:free"},
 {id:"apisfreellm",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:null,url:"https://api.apisfreellm.com/v1/chat/completions",model:"free-ai"},
 {id:"nararouter",key:"NARA_API_KEY",allow:null,url:"https://router.bynara.id/v1/chat/completions",model:NARA_MODELS[0]}
]);
function effort(q,n={},purpose="chat"){
 if(purpose!=="chat")return n.effort||"low";
 q=String(q||"").trim();
 if(/^\/agent\b/i.test(q)||/\b(audit|debug|root cause|analisis mendalam|deep research|prove|buktikan|hipotesis|trade.?off)\b/i.test(q)||["critical","research"].includes(n.task)&&n.depth==="deep")return "high";
 if(n.task==="research"||n.task==="technical"||n.task==="critical"||n.depth==="deep"||q.length>220||/\b(kenapa|mengapa|bagaimana|macam mana|bandingkan|jelaskan|explain|why|how)\b/i.test(q))return "medium";
 return "low";
}
function budget(level,format="default",requested,depth="normal"){
 // Existing free access ceilings remain intact; depth can request a longer
 // visible response without artificially increasing reasoning effort.
 const cap=level==="high"||depth==="deep"?4400:level==="medium"?2500:1600;
 const limit=["one_sentence","two_sentences","three_sentences","concise"].includes(format)?Math.min(1000,cap):cap;
 return Number.isInteger(requested)?Math.max(400,Math.min(limit,requested)):limit;
}
function applyBody(id,body,level){
 if(id==="sealion"&&(!body.model||body.model===SEA_REASONING))body.chat_template_kwargs={thinking_mode:level==="high"?"on":"off"};
 return body;
}
// A :free suffix alone is not evidence of a zero price. Fail closed on unknown
// metadata, nonzero token ratios, fixed-price models or inaccessible pricing.
const CROW_TOOL_MODEL="caw/glm-5.3-flash:free";
const priceCache=new Map();
let pricePending=null;
function crowZeroPrice(payload,model){
 const list=Array.isArray(payload)?payload:Array.isArray(payload?.data)?payload.data:Array.isArray(payload?.data?.models)?payload.data.models:[];
 const row=list.find(r=>(r.model_name||r.model||r.id)===model);
 if(!row||!model.endsWith(":free"))return false;
 const numericZero=x=>x!==undefined&&x!==null&&x!==""&&Number(x)===0;
 if(row.quota_type!==undefined&&Number(row.quota_type)!==0)return false;
 if(row.model_price!==undefined&&Number(row.model_price)>0)return false;
 return numericZero(row.model_ratio);
}
async function crowFree(model,{fetchFn=fetch,signal,now=Date.now()}={}){
 if(![NEW_PROVIDERS.find(p=>p.id==="crowllm").model,CROW_TOOL_MODEL].includes(model))return false;
 const old=priceCache.get(model);if(old&&now>=old.at&&now-old.at<60000)return old.allowed;
 if(signal?.aborted)return false;
 // One public price document supplies both known aliases. Coalesce concurrent
 // callers; a single cancelled chat cannot cancel another caller's lookup.
 if(!pricePending){
  const pending=(async()=>{
   try{
    const response=await fetchFn("https://crowllm.com/api/pricing",{signal:AbortSignal.timeout(2500),redirect:"error"});
    if(!response.ok)return null;
    return await response.json();
   }catch(_){return null;}
  })();
  pricePending=pending;
  pending.then(payload=>{
   for(const id of [NEW_PROVIDERS.find(p=>p.id==="crowllm").model,CROW_TOOL_MODEL])
    priceCache.set(id,{at:now,allowed:crowZeroPrice(payload,id)});
   if(pricePending===pending)pricePending=null;
  });
 }
 await pricePending;
 return !signal?.aborted&&priceCache.get(model)?.allowed===true;
}
module.exports={NARA_MODELS,CROW_TOOL_MODEL,SEA_REASONING,SEA_INSTRUCT,seaModel,CHAT_PROVIDERS,NEW_PROVIDERS,effort,budget,applyBody,crowZeroPrice,crowFree};
