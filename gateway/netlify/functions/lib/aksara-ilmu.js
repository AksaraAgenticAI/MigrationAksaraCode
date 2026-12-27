"use strict";
// ILMU AI (Malaysia): a paid provider for the owner's personal trial, and the first one asked when it is available.
// Its API key stays on the server. A request may use it only when it carries the owner token; every other request keeps
// the ordinary Free Fallback providers. A shared monthly ledger holds the spending limit and the number of requests at once.
// Model facts and prices: https://docs.ilmu.ai (read 2026-12-27).
const {createHash,randomUUID,timingSafeEqual}=require("node:crypto");
const Credentials=require("./adaptive-credentials");

const ID="ilmu",FAST="ilmu-mini-v3.3",REASONING="ilmu-glm-5.3-flash";
/** RM for one million tokens. */
const MODELS=Object.freeze({
 [FAST]:Object.freeze({input:.20,cached:.02,output:1.20,reasoning:false,forcedTools:true,json:true}),
 [REASONING]:Object.freeze({input:.55,cached:.10,output:1.85,reasoning:true,forcedTools:false,json:false})
});
const PROVIDER=Object.freeze({id:ID,key:"ILMU_API_KEY",allow:null,url:"https://api.ilmu.ai/v1/chat/completions",model:FAST});
const MAX_OUTPUT_TOKENS=32768,MAX_LEASE_MS=120000,MICRO=1e6;
const digest=value=>createHash("sha256").update(value).digest();
const number=(value,fallback,min,max)=>{const n=Number(value);return value===undefined||value===""||!Number.isFinite(n)?fallback:Math.max(min,Math.min(max,n));};
const limitMyr=(env=process.env)=>number(env.ILMU_MONTHLY_LIMIT_MYR,10,0,10000);
const maxConcurrent=(env=process.env)=>Math.floor(number(env.ILMU_MAX_CONCURRENT,6,1,50));

/** One shared secret for the owner's devices. A missing or short server value never admits anybody. */
function ownerToken(token,env=process.env){
 const expected=String(env.ILMU_OWNER_TOKEN||"").trim();
 return expected.length>=32&&typeof token==="string"&&timingSafeEqual(digest(token),digest(expected));
}
function state(env=process.env){
 if(!String(env.ILMU_API_KEY||"").trim()||String(env.ILMU_OWNER_TOKEN||"").trim().length<32)return "server_not_configured";
 const token=Credentials.ownerToken();
 return !token?"owner_token_required":ownerToken(token,env)?"ready":"owner_token_rejected";
}
const ready=()=>state()==="ready";
/** The main provider goes first when the ordinary order still contains it: configured, admitted and not cooling down. */
const first=ids=>ids.includes(ID)?[ID,...ids.filter(id=>id!==ID)]:ids;
const leading=routes=>({...routes,order:(...args)=>first(routes.order(...args))});
const modelFor=effort=>effort==="medium"||effort==="high"?REASONING:FAST;

/** Turns the shared request body into what the chosen ILMU model documents. */
function shape(body,effort){
 const model=MODELS[body.model];
 if(!model)throw Object.assign(Error("Unknown ILMU model"),{status:400});
 body.max_tokens=Math.min(body.max_tokens||MAX_OUTPUT_TOKENS,MAX_OUTPUT_TOKENS);
 // Reasoning is counted as output, so a short answer still needs room for it.
 if(model.reasoning)Object.assign(body,{reasoning_effort:effort,max_tokens:Math.max(body.max_tokens,8192)});
 if(body.tool_choice==="required"&&!model.forcedTools)body.tool_choice="auto";
 if(body.response_format&&!model.json)delete body.response_format;
 // A PDF travels in the same content part as a picture.
 body.messages=body.messages.map(message=>!Array.isArray(message.content)?message:{...message,
  content:message.content.map(part=>part.type==="file"?{type:"image_url",image_url:{url:part.file.file_data}}:part)});
 return body;
}
/** What a refused request says: an empty balance or allowance does not come back within a minute, a rate limit does. */
function refusal(error,response){
 const code=String(response.headers?.get?.("x-ilmu-error-code")||error.errorType||"");
 if(response.status===402||/(?:no_allocation|quota_exhausted)$/.test(code))
  Object.assign(error,{status:402,reason:"paid_quota_exhausted",retryAfterSeconds:900});
 return error;
}

const size=value=>Buffer.byteLength(typeof value==="string"?value:JSON.stringify(value??""),"utf8");
/** What a request is held for before it is sent, in millionths of a ringgit. Text is an upper bound, because no token is
 * shorter than a byte, and output is limited by the request. ILMU documents no size for a picture or PDF in tokens, so that
 * part is an estimate; the real cost is recorded afterwards even when it is higher. */
function reservation(body){
 let bytes=size(body),files=0;
 for(const message of body.messages){
  if(Array.isArray(message.content))for(const part of message.content)if(part.type!=="text"){bytes-=size(part);files++;}
 }
 const price=MODELS[body.model];
 return Math.ceil((bytes+files*20000)*price.input+body.max_tokens*price.output);
}
/** The reported cost, or null when the provider reported none. */
function cost(model,usage){
 const input=usage?.prompt_tokens,output=usage?.completion_tokens;
 if(!Number.isSafeInteger(input)||!Number.isSafeInteger(output)||input<0||output<0)return null;
 const cached=Math.min(input,Math.max(0,Number(usage.prompt_tokens_details?.cached_tokens)||0)),price=MODELS[model];
 return Math.ceil((input-cached)*price.input+cached*price.cached+output*price.output);
}

const refuse=(status,reason,retryAfterSeconds)=>Object.assign(Error("ILMU "+reason),{status,reason,retryAfterSeconds,preAdmissionHttp:true});
const ledger={
 store(){
  const {connectLambda,getStore}=require("@netlify/blobs"),event=Credentials.event();
  if(event?.blobs)connectLambda(event);
  return getStore({name:"aksara-ilmu-spend-v1",consistency:"strong"});
 }
};
// Months follow Malaysia time, like the provider's own billing.
const month=now=>"month/"+new Date(now+8*3600000).toISOString().slice(0,7);
async function change(key,action){
 const store=ledger.store();
 for(let attempt=0;attempt<8;attempt++){
  const entry=await store.getWithMetadata(key,{type:"json",consistency:"strong"});
  const row=entry?.data||{spent:0,held:{}},result=action(row);
  if((await store.setJSON(key,row,entry?{onlyIfMatch:entry.etag}:{onlyIfNew:true})).modified)return result;
 }
 throw refuse(503,"spending_ledger_busy",5);
}
/** Holds the reservation of one request. Without a working ledger nothing is spent. */
async function reserve(body,now=Date.now()){
 const id=randomUUID(),amount=reservation(body),key=month(now),limit=Math.round(limitMyr()*MICRO);
 try{
  await change(key,row=>{
   // A request whose end was never recorded may have been charged, so its hold counts as spent.
   for(const [held,value] of Object.entries(row.held))if(value.until<=now){row.spent+=value.amount;delete row.held[held];}
   const held=Object.values(row.held);
   if(held.length>=maxConcurrent())throw refuse(503,"too_many_at_once",5);
   if(row.spent+held.reduce((sum,value)=>sum+value.amount,0)+amount>limit)throw refuse(402,"monthly_limit",3600);
   row.held[id]={amount,until:now+MAX_LEASE_MS};
  });
 }catch(error){throw error.preAdmissionHttp?error:refuse(503,"spending_ledger_unavailable",60);}
 return {id,key,amount,model:body.model,usage:null,charged:true};
}
/** Replaces the hold with the reported cost. A refused request costs nothing; an unknown one keeps its reservation. */
async function settle(hold){
 const amount=hold.charged?cost(hold.model,hold.usage)??hold.amount:0;
 // An unrecorded end is safe: the hold itself counts once it expires.
 await change(hold.key,row=>{if(!row.held[hold.id])return;delete row.held[hold.id];row.spent+=amount;}).catch(()=>{});
}
/** For the owner's own status page only. */
async function budget(now=Date.now()){
 try{
  const entry=await ledger.store().getWithMetadata(month(now),{type:"json",consistency:"strong"});
  return {spentMyr:Math.round((entry?.data?.spent||0)/1e4)/100,limitMyr:limitMyr()};
 }catch(_){return {limitMyr:limitMyr()};}
}
/** Checks the key against the model list, which runs no model and costs nothing. */
async function probe({signal,fetchFn=fetch}={}){
 const start=Date.now(),row=(status,reason,more={})=>({id:ID,status,model:FAST,reason,latencyMs:Date.now()-start,checkedAt:Date.now(),...more});
 try{
  const response=await fetchFn("https://api.ilmu.ai/v1/models",{headers:{Authorization:"Bearer "+process.env.ILMU_API_KEY.trim()},signal,redirect:"error"});
  void response.body?.cancel?.().catch(()=>{});
  return response.ok?row("ready","model_metadata_verified"):row("offline",response.status===401?"probe_auth_rejected":"metadata_rejected",{http:response.status});
 }catch(_){return row("unverified","metadata_inconclusive");}
}
module.exports={ID,MODELS,PROVIDER,FAST,REASONING,ownerToken,state,ready,first,leading,modelFor,shape,refusal,reservation,cost,ledger,reserve,settle,budget,probe};
