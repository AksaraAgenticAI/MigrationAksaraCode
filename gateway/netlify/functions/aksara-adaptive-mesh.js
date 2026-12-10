"use strict";
// No extra model call: classify a turn locally, retain explicit deep requests.
const CHAT_PROVIDERS=Object.freeze(["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","kilo"]);
// New anonymous routes are fallback-only and disabled until operator review and live probes.
const ANONYMOUS_FALLBACKS=Object.freeze([
 {id:"ovhcloud",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:"AKSARA_OVHCLOUD_ANONYMOUS_VERIFIED",url:"https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions",model:"gpt-oss-20b",fallbackOnly:true},
 {id:"pollinations",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:"AKSARA_POLLINATIONS_CLASSIC_VERIFIED",url:"https://text.pollinations.ai/v1/chat/completions",model:"openai-fast",fallbackOnly:true,maxInputChars:16000,maxOutputTokens:1500},
 {id:"grexlabs",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:"AKSARA_GREXLABS_ANONYMOUS_VERIFIED",url:"https://www.grexlabs.in/api/v1/chat/completions",model:"auto:free",fallbackOnly:true},
 // LLMFaucet's documented automatic upstream list includes restricted services.
 // Keep it a blocked candidate until an explicitly permitted upstream allowlist is proved.
 {id:"llmfaucet",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:"AKSARA_LLMFAUCET_ANONYMOUS_VERIFIED",url:"https://api.llmfaucet.dev/v1/chat/completions",model:"auto",fallbackOnly:true,blocked:true}
]);
const ALL_CHAT_PROVIDERS=Object.freeze([...CHAT_PROVIDERS,...ANONYMOUS_FALLBACKS.map(p=>p.id)]);
function fallbackOnly(id){return ANONYMOUS_FALLBACKS.some(p=>p.id===id);}
function orderFallbackLast(ids){return [...ids.filter(id=>!fallbackOnly(id)),...ids.filter(id=>fallbackOnly(id))];}
const SEA_REASONING="aisingapore/Llama-SEA-LION-v3.5-70B-R";
const SEA_INSTRUCT="aisingapore/Qwen-SEA-LION-v4.5-27B-IT";
function seaModel(env=process.env){return env.SEALION_MODEL===SEA_INSTRUCT?SEA_INSTRUCT:SEA_REASONING;}
const NEW_PROVIDERS=Object.freeze([
 {id:"sealion",key:"SEALION_API_KEY",allow:null,url:"https://api.sea-lion.ai/v1/chat/completions",model:seaModel()},
 {id:"crowllm",key:"CROWLLM_API_KEY",allow:null,url:"https://crowllm.com/v1/chat/completions",model:"solar-mini4:free"},
 {id:"apisfreellm",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:null,url:"https://api.apisfreellm.com/v1/chat/completions",model:"free-ai"},
 {id:"kilo",key:null,authMode:"anonymous",accessMode:"anonymous_free",allow:null,url:"https://ai-gateway.kilo.ai/api/v1/chat/completions",model:"kilo-auto/free"}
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
function prior(id,level,task){
 const table=level==="high"?["gemini","groq","workers_ai","sealion","apisfreellm","kilo","crowllm","openrouter"]:level==="medium"?["gemini","groq","sealion","workers_ai","apisfreellm","kilo","crowllm","openrouter"]:["groq","gemini","workers_ai","apisfreellm","kilo","sealion","crowllm","openrouter"];
 const i=table.indexOf(id);return (i<0?table.length:i)*4;
}
// A :free suffix alone is not evidence of a zero price. Fail closed on unknown
// metadata, nonzero token ratios, fixed-price models or inaccessible pricing.
const CROW_TOOL_MODEL="caw/glm-5.3-flash:free";
const priceCache=new Map();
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
 let allowed=false;
 try{
  const response=await fetchFn("https://crowllm.com/api/pricing",{signal:signal?AbortSignal.any([signal,AbortSignal.timeout(2500)]):AbortSignal.timeout(2500),redirect:"error"});
  if(response.ok)allowed=crowZeroPrice(await response.json(),model);
 }catch(_){}
 priceCache.set(model,{at:now,allowed});return allowed;
}
module.exports={CROW_TOOL_MODEL,SEA_REASONING,SEA_INSTRUCT,seaModel,CHAT_PROVIDERS,ALL_CHAT_PROVIDERS,ANONYMOUS_FALLBACKS,fallbackOnly,orderFallbackLast,NEW_PROVIDERS,effort,budget,applyBody,prior,crowZeroPrice,crowFree};
