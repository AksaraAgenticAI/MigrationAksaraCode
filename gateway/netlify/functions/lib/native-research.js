"use strict";
const {say}=require("./app-language");
const Search=require("./search-guide");
// Public research: provider search, page reading and semantic ranking of topics.
const Cap=require("../aksara-capabilities");
const Credentials=require("./adaptive-credentials");
const Evidence=require("../aksara-evidence-audit");
const Potential=require("../aksara-native-provider-potential");
const PublicQuery=require("../aksara-public-query");
const Router=require("../aksara-native-provider-router");
const Runtime=require("../aksara-native-runtime-v5").sharedRuntime;
const WebReader=require("../aksara-native-web-reader");
const {requestControl,boundedText}=require("./aksara-transport");
const {createHash}=require("node:crypto");
const {PRIVATE}=require("./native-privacy");
const {fail}=require("./native-request");
const {Pool,providerWindow,gemini}=require("./native-gemini");

const topicVectors=new Map();
async function semanticRank(p,signal,fetchFn=fetch){
 const q=typeof p.semanticQuery==="string"?p.semanticQuery.trim():"";
 const topics=Array.isArray(p.semanticTopics)?p.semanticTopics:[];
 const blocked=/https?:\/\//i; // Other sensitive signals are classified by PRIVATE, not a second numeric veto.
 if(q.length<4||q.length>1000||PRIVATE.test(q)||blocked.test(q)||!topics.length||topics.length>16||
    topics.some(t=>typeof t!=="string"||t.length<2||t.length>80||PRIVATE.test(t)||blocked.test(t)))throw fail(400,say("This text cannot be used for semantic search.","Input semantik tidak layak."));
 if(Credentials.env().AKSARA_NATIVE_EMBEDDINGS!=="true")throw fail(503,say("Gemini Embedding is not turned on by the owner.","Gemini Embedding belum diaktifkan oleh pemilik."));
 const key=Credentials.env().GEMINI_API_KEY;if(!key)throw fail(503,say("Gemini Embedding is unavailable.","Gemini Embedding tidak tersedia."));
 const model="models/gemini-embedding-001";
 const control=requestControl(3500,signal);
 try{
  // Topic vectors are stable (RETRIEVAL_DOCUMENT), so only unseen topics are embedded per request.
  const missing=[...new Set(topics.filter(t=>!topicVectors.has(t)))];
  const requests=[q,...missing].map((text,i)=>({model,content:{parts:[{text}]},taskType:i===0?"RETRIEVAL_QUERY":"RETRIEVAL_DOCUMENT",outputDimensionality:256}));
  const res=await fetchFn("https://generativelanguage.googleapis.com/v1beta/"+model+":batchEmbedContents",{method:"POST",headers:{"Content-Type":"application/json","x-goog-api-key":key},body:JSON.stringify({requests}),signal:control.signal,redirect:"error"});
  if(!res.ok)throw fail(res.status,say("The embedding service is unavailable.","Embedding upstream tidak tersedia."));
  const data=await res.json(),v=data?.embeddings?.map(e=>e.values);
  if(!Array.isArray(v)||v.length!==requests.length||v.some(a=>!Array.isArray(a)||a.length!==256||a.some(n=>!Number.isFinite(n))))throw fail(502,say("The embedding is not valid.","Embedding tidak sah."));
  missing.forEach((t,i)=>{topicVectors.set(t,v[i+1]);while(topicVectors.size>512)topicVectors.delete(topicVectors.keys().next().value);});
  const matches=topics.map(topic=>({topic,similarity:cosine(v[0],topicVectors.get(topic))})).filter(x=>x.similarity>=0.62).sort((a,b)=>b.similarity-a.similarity).slice(0,2);
  Potential.observe("gemini","embeddings",Date.now(),"gemini-embedding-001");return {model:"gemini-embedding-001",matches};
 }finally{control.close();}
}
function cosine(a,b){
 const dot=a.reduce((s,x,i)=>s+x*b[i],0),na=Math.sqrt(a.reduce((s,x)=>s+x*x,0)),nb=Math.sqrt(b.reduce((s,x)=>s+x*x,0));
 return na&&nb?Math.max(-1,Math.min(1,dot/(na*nb))):0;
}
const publicResearchCache=new Map();
function publicResearchKey(r){return !r.privateContext&&r.search&&!r.url&&r.q.length<=240? createHash("sha256").update(r.q.trim().toLowerCase()).digest("hex"):null;}
function publicResearchRequest(r){
 // Use an allowlisted shape for every public tool path. Keep contextual
 // queries out of the shared cache unless explicitly isolated by the user.
 if(r.publicQuery)return {q:r.publicQuery,publicQuery:r.publicQuery,webQuery:r.publicQuery,search:true,url:null,crawl:false,privateContext:false};
 const query=r.webQuery||r.q;
 return {q:query,webQuery:query,search:r.search===true,url:r.url||null,crawl:r.crawl===true,privateContext:r.privateContext===true};
}
// Isolated public-only tool execution. Provider text alone is not a receipt.
// Several search calls of one turn (a comparison) run concurrently in the same research window.
async function researchAll(r,signal,deadline,ai){
 const queries=!r.url&&!r.publicQuery&&Array.isArray(r.webQueries)&&r.webQueries.length>1?r.webQueries:null;
 if(!queries)return nativeResearch(publicResearchRequest(r),signal,deadline,ai,r.providers);
 const settled=await Promise.allSettled(queries.map(webQuery=>nativeResearch({...publicResearchRequest({...r,webQuery}),routes:r.routes},signal,deadline,ai,r.providers)));
 if(signal?.aborted)throw new DOMException("Stopped","AbortError");
 const done=settled.filter(x=>x.status==="fulfilled"&&x.value).map(x=>x.value);
 if(!done.length)throw settled.find(x=>x.status==="rejected")?.reason||new Error("research_unavailable");
 const seen=new Set();
 const sources=done.flatMap(x=>x.sources||[]).filter(src=>{const key=src?.url||JSON.stringify(src);return !seen.has(key)&&seen.add(key);});
 const best=done.find(x=>x.sources?.length)||done[0];
 return {...best,sources,queries};
}
async function nativeResearch(r,signal,deadline,ai,authorized=r.providers||[]){
 const key=publicResearchKey({...r,q:r.publicQuery||r.webQuery||r.q}),now=Date.now();
 if(key&&publicResearchCache.has(key)){
  const entry=publicResearchCache.get(key);
  if(now-entry.at<60_000)return {...entry.result,cacheHit:true};
  publicResearchCache.delete(key);
 }
 let result=r.url?await WebReader.read(r.url,{crawl:r.crawl,signal}):{sources:[],status:"provider_research_required"};
 if(r.url||!r.search||r.crawl)return result;
 const query=r.publicQuery||r.webQuery||r.q;
 if(!PublicQuery.safeResearchQuery(query))return {sources:[],status:"public_query_not_admitted"};
 const available=Router.configured(ai).map(p=>p.id);
 const candidateIds=authorized.filter(id=>id==="gemini"?Pool.configured().length>0:available.includes(id));
 const routes=r.routes||Runtime;
 const order=routes.order(candidateIds,"low",Date.now(),"","research").filter(id=>id==="gemini"
  ?Credentials.env().AKSARA_GOOGLE_SEARCH_GROUNDING==="true"
  :Cap.offered(id,{question:query,search:true}).some(t=>t.type==="browser_search"||t.type==="openrouter:web_search"));
 const attempts=[];
 for(const [index,provider] of order.entries()){
  if(signal?.aborted||deadline-Date.now()<700)break;
  routes.asked(provider);
  const budget=providerWindow(deadline-Date.now(),order.length-index-1,5000);
  const rc=requestControl(budget,signal);
  try{
   if(provider==="gemini"){
    const found=await Potential.googleFallback(query,{signal:rc.signal,deadline:Math.min(deadline,Date.now()+budget)});
    if(found?.sources?.length){result={...found,researchProvider:provider};attempts.push({provider,status:"evidence_returned"});break;}
   }else{
    const found=await Router.complete({system:"Search the public web for the user query using only the supplied search tool. Return a concise source-grounded synthesis. Do not claim a search without tool evidence. "+Search.SOURCES+" "+Search.TELLING,question:query,history:[],only:[provider],cloudflareAI:ai,observeRuntime:false,deadline:Math.min(deadline,Date.now()+budget),timeoutMs:budget,signal:rc.signal,reasoningLevel:"low",task:"research",webIntent:{question:query,search:true,privateContext:false}});
    const sources=(found?.sources||[]).filter(s=>Evidence.safeUrl(s.url)).map(s=>({title:s.title,url:s.url,extract:"",kind:"provider-search",verifiedLive:false}));
    const tool=found?.toolsUsed?.find(t=>t==="browser_search"||t==="openrouter:web_search");
    if(found?.reply&&tool&&sources.length){result={sources,status:"provider-search",groundedSummary:found.reply,tool,researchProvider:provider};attempts.push({provider,status:"evidence_returned"});break;}
   }
   attempts.push({provider,status:"no_verified_evidence"});
  }catch(_){attempts.push({provider,status:"unavailable"});}
  finally{rc.close();}
 }
 if(!result.sources.length)result={sources:[],status:order.length?"research_no_verified_evidence":"no_configured_search_capability"};
 result={...result,researchAttempts:attempts};
 if(key&&result.sources.length){if(publicResearchCache.size>=32)publicResearchCache.delete(publicResearchCache.keys().next().value);publicResearchCache.set(key,{at:now,result});}
 return result;
}
function dedupeSources(rows){const seen=new Set();return rows.filter(s=>s&&typeof s.url==="string"&&!seen.has(s.url)&&seen.add(s.url));}
module.exports={semanticRank,dedupeSources,researchAll,nativeResearch,publicResearchRequest,cosine};
