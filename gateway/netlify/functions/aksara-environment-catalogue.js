"use strict";
// Public health response: fixed allowlist of non-secret feature settings only.
// Never enumerate process.env or echo an unvalidated string, credential, ID or URL.
const rows=[
 ["Provider & Routing","AKSARA_FREE_FALLBACKS","false","native + web","Laluan provider sandaran percuma"],
 ["Provider & Routing","GROQ_FREE_CONFIRMED","false","native + web","Pengesahan kuota percuma Groq"],
 ["Provider & Routing","NVIDIA_FREE_CONFIRMED","false","native","Pengesahan kuota percuma NVIDIA"],
 ["Provider & Routing","AKSARA_NVIDIA_EXTENDED_FREE_CONFIRMED","false","native","Model NVIDIA Super VL untuk tool dan vision"],
 ["Provider & Routing","AKSARA_WORKERS_REST_ENABLED","true","native + web","Cloudflare Workers AI REST"],
 ["Provider & Routing","AKSARA_HYBRID_ROUTER","true","native + web","Hybrid provider routing"],
 ["Provider & Routing","AKSARA_V5_QUALITY_ROUTER","false","web","Pemilihan model berdasarkan penilaian kualiti"],
 ["Web Intelligence","AKSARA_DISABLE_RESEARCH","false","native + web","True mematikan research"],
 ["Web Intelligence","ENABLE_URL_CONTEXT","true","native + web","Gemini URL Context"],
 ["Web Intelligence","AKSARA_GOOGLE_SEARCH_GROUNDING","mixed","native + web","Google Search; native perlu true secara eksplisit"],
 ["Web Intelligence","AKSARA_GROQ_BROWSER_ENABLED","true","native + web","Groq Browser Search"],
 ["Web Intelligence","AKSARA_OPENROUTER_FETCH_ENABLED","true","native + web","OpenRouter web fetch"],
 ["Web Intelligence","AKSARA_OPENROUTER_PAID_SEARCH_ENABLED","false","native + web","Carian berbayar OpenRouter"],
 ["Web Intelligence","AKSARA_TAVILY_ENABLED","false","native + web","Tavily Search dan Extract"],
 ["Web Intelligence","AKSARA_WEB_SEARCH_ENABLED","false","native + web","Brave Search"],
 ["Tools & Intelligence","AKSARA_DISABLE_AI","false","native + web","True mematikan inferens"],
 ["Tools & Intelligence","AKSARA_DISABLE_TOOLS","false","native + web","True mematikan tools"],
 ["Tools & Intelligence","ENABLE_CODE_EXECUTION","true","native + web","Gemini Code Execution"],
 ["Tools & Intelligence","AKSARA_GROQ_CODE_ENABLED","true","native + web","Groq Code Interpreter"],
 ["Tools & Intelligence","AKSARA_GEMINI_FUNCTIONS_ENABLED","true","native + web","Gemini Function Calling"],
 ["Tools & Intelligence","AKSARA_IMAGE_FALLBACK_ENABLED","true","native","Benarkan fallback imej dengan izin khusus"],
 ["Tools & Intelligence","AKSARA_DISABLE_KNOWLEDGE","false","native + web","True mematikan knowledge / semantik"],
 ["Tools & Intelligence","AKSARA_NATIVE_EMBEDDINGS","false","native","Gemini semantic embeddings"],
 ["Tools & Intelligence","AKSARA_SEALION_EMBEDDINGS_ENABLED","false","native","SEA-LION public search embedding reranking"],
 ["Tools & Intelligence","AKSARA_NVIDIA_EMBEDDINGS_ENABLED","false","native","NVIDIA public embeddings"],
 ["Tools & Intelligence","AKSARA_WORKERS_RERANK_ENABLED","false","native + web","Cloudflare semantic reranking"],
 ["Tools & Intelligence","AKSARA_WORKERS_GATEWAY_ENABLED","false","web","Cloudflare AI Gateway opt-in"],
 ["Tools & Intelligence","AKSARA_DISABLE_REVIEW","false","native + web","True mematikan review"],
 ["Tools & Intelligence","AKSARA_CROSS_REVIEW","false","native","Semakan silang provider"],
 ["Tools & Intelligence","ENABLE_DUAL_REVIEW","true","web","Dual review"],
 ["Tools & Intelligence","ENABLE_PUBLIC_WORKS","true","web","Indeks karya awam"],
 ["Tools & Intelligence","AKSARA_PROMPT_OPTIMIZE","false","web","Pengoptimuman prompt"],
 ["Runtime & Budget","AKSARA_NATIVE_ALLOW_SYNTHETIC_PROBE","true","native","Probe sintetik semasa Refresh"],
 ["Runtime & Budget","AKSARA_TAVILY_LOCAL_BUDGET_ENABLED","false","native + web","Had kredit tambahan oleh pemilik"],
 ["Runtime & Budget","AKSARA_SHARED_CHAT_BUDGET","false","web","Bajet chat bersama"],
 ["Runtime & Budget","AKSARA_V6_TELEMETRY","false","web","Telemetri V6"],
 ["Runtime & Budget","AKSARA_V5_GLOBAL_GUARD","false","native + web","Kawalan kuota bersama"],
 ["Agent & Bot","AKSARA_AGENT_ENABLED","false","agent","Agent runtime"],
 ["Agent & Bot","AKSARA_TELEGRAM_ENABLED","false","telegram","Telegram bot"],
 ["Agent & Bot","AKSARA_TELEGRAM_PUBLIC_ENABLED","false","telegram","Telegram public mode"],
 ["Agent & Bot","AKSARA_TELEGRAM_PUBLIC_MEDIA_ENABLED","false","telegram","Lampiran Telegram public"]
];
const allowedModels=new Set(["gemini-3.6-flash","gemini-3.8-flash","gemini-3.5-flash-lite","gemini-3.1-flash-lite","gemini-2.5-flash","gemini-2.5-flash-lite"]);
const models=[
 ["GEMINI_MODEL","Model utama"],
 ["GEMINI_MODEL_FAST","Model fast"],
 ["GEMINI_MODEL_COMPLEX","Model complex / high"]
];
function readValue(env,key,defaultValue,allowed){
 const raw=env[key];
 if(raw===undefined||raw==="")return {value:defaultValue,source:"default"};
 if(typeof raw==="string"&&allowed.has(raw))return {value:raw,source:"explicit"};
 return {value:"invalid",source:"invalid"};
}
const budgets=[
 ["Runtime & Budget","AKSARA_TAVILY_MONTHLY_CREDITS","auto",0,100000,"native + web","Had kredit bulanan Tavily"],
 ["Runtime & Budget","AKSARA_CHAT_DAILY_REQUESTS","800",0,100000,"web","Bajet chat harian"],
 ["Agent & Bot","AKSARA_TELEGRAM_PUBLIC_DAILY","100",1,10000,"telegram","Kuota harian public bot"],
 ["Agent & Bot","AKSARA_TELEGRAM_PUBLIC_USER_DAILY","10",1,1000,"telegram","Kuota harian setiap pengguna"]
];
function boundedNumber(env,key,defaultValue,min,max){
 const raw=env[key];
 if(raw===undefined||raw==="")return {value:defaultValue,source:"default"};
 if(typeof raw==="string"&&/^[0-9]{1,6}$/.test(raw)&&Number(raw)>=min&&Number(raw)<=max)return {value:String(Number(raw)),source:"explicit"};
 return {value:"invalid",source:"invalid"};
}
function snapshot(env=process.env,now=Date.now()){
 const result=rows.map(([group,key,defaultValue,scope,description])=>({group,key,scope,description,...readValue(env,key,defaultValue,new Set(["true","false"]))}));
 for(const [group,key,defaultValue,min,max,scope,description] of budgets)result.push({group,key,scope,description,...boundedNumber(env,key,defaultValue,min,max)});
 for(const [key,description] of models)result.push({group:"Model Configuration",key,scope:"native + web",description,...readValue(env,key,"auto",allowedModels)});
 for(const [provider,key] of [["Z.AI","ZAI_API_KEY"],["Typhoon","TYPHOON_API_KEY"],["SEA-LION","SEALION_API_KEY"],["CrowLLM","CROWLLM_API_KEY"],["AI Horde","AIHORDE_API_KEY"]])result.push({group:"Provider & Routing",key:provider,scope:"native",description:"Status konfigurasi sahaja",value:env[key]?"configured":"not configured",source:"presence"});
 // Only known non-sensitive enum values, never custom origin, account identifiers,
 // secret names, unvalidated model names or internal rate-limit thresholds.
 result.push({group:"Runtime & Budget",key:"AKSARA_CLOUD_MIGRATION",scope:"web",description:"Cloudflare migration preview",...readValue(env,"AKSARA_CLOUD_MIGRATION","default",new Set(["preview"]))});
 return {revision:1,checkedAt:now,scope:"allowlisted_non_secret_function_environment",rows:result};
}
module.exports={snapshot};
