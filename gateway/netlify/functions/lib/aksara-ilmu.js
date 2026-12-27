"use strict";
// ILMU AI (Malaysia): the paid main provider, asked first whenever it is available.
// Its API key stays on the server. By the owner's decision nobody has to prove who they are, so anyone who reaches this
// gateway can use it: the shared ledger, which holds the daily and monthly limits and the number of requests at once, is
// what bounds the cost. Without the key, or once the limit is reached, Free Fallback answers alone.
// Model facts and prices: https://docs.ilmu.ai (read 2026-12-27).
const {createHmac,randomUUID}=require("node:crypto");
const Credentials=require("./adaptive-credentials"),Search=require("./search-guide");

const ID="ilmu",FAST="ilmu-mini-v3.3",REASONING="ilmu-glm-5.3-flash";
/** RM for one million tokens. */
const MODELS=Object.freeze({
 [FAST]:Object.freeze({input:.20,cached:.02,output:1.20,reasoning:false,forcedTools:true,json:true}),
 [REASONING]:Object.freeze({input:.55,cached:.10,output:1.85,reasoning:true,forcedTools:false,json:false,searches:true})
});
/** Every Thinking Mode is answered by the reasoning model, at its own depth. The fast one does the inner steps that need forced
 * tools or JSON, which the other does not document, and the steps of a project: such a step counts only when it is complete, and
 * within Netlify's 30 seconds a four-page report was ready after 8 on the fast model and never on the other (2026-12-27). */
const modelFor=({structured=false,project=false}={})=>structured||project?FAST:REASONING;
const PROVIDER=Object.freeze({id:ID,key:"ILMU_API_KEY",allow:null,url:"https://api.ilmu.ai/v1/chat/completions",model:FAST});
// More than ILMU can write before a function has to end (measured: up to some 230 tokens a second). It is not a limit
// on answers, but an interrupted answer is booked at this size.
const MAX_OUTPUT_TOKENS=16384;
const MAX_LEASE_MS=120000,MICRO=1e6;
const number=(value,fallback,min,max)=>{const n=Number(value);return value===undefined||value===""||!Number.isFinite(n)?fallback:Math.max(min,Math.min(max,n));};
const limitMyr=(env=process.env)=>number(env.ILMU_MONTHLY_LIMIT_MYR,10,0,10000);
const dailyMyr=(env=process.env)=>number(env.ILMU_DAILY_LIMIT_MYR,5,0,10000);
const perIpMyr=(env=process.env)=>number(env.ILMU_DAILY_LIMIT_PER_IP_MYR,5,0,10000);
const maxConcurrent=(env=process.env)=>Math.floor(number(env.ILMU_MAX_CONCURRENT,6,1,50));

const state=(env=process.env)=>String(env.ILMU_API_KEY||"").trim()?"ready":"server_not_configured";
const ready=()=>state()==="ready";
const unanswered=new WeakSet();
/** ILMU gave this request nothing: refused, broken, silent or empty. One question has several steps, and none of the later
 * ones waits for ILMU, or pays it, a second time. */
const gaveNothing=()=>{const event=Credentials.event();if(event)unanswered.add(event);};
/** The person stopped the question, which says nothing about ILMU. */
const stopped=()=>Credentials.event()?.signal?.aborted===true;
/** How long everybody leaves ILMU alone after it stayed silent once, twice, or more often in a row. The first time only the
 * caller waits. Every rest ends by itself, the next question then goes to ILMU, and one answer clears the count. */
const SILENT_REST_MS=[0,60000,300000],INCIDENT_MS=30*60000;
/** The longest a phone waits before it asks again whether ILMU can answer, also when a limit was raised meanwhile. */
const RECHECK_SECONDS=900;
const failedHere=()=>unanswered.has(Credentials.event());
/** The main provider goes first unless it cools down. The others are ordered without it, exactly as they are when it is absent. */
const leading=routes=>({...routes,order(ids,...how){
 const free=routes.order(ids.filter(id=>id!==ID),...how);
 return !ids.includes(ID)||failedHere()&&free.length?free:[...routes.order([ID],...how),...free];
}});

/** ILMU gives this model a web search of its own, on every request and without a switch. It costs RM0.04 each time, and the
 * query goes to a search company. The model may use it for the owner's questions, by the owner's decision; an inner step that
 * must stay with the text it was given is told not to. ILMU reports neither the search nor its sources, so the answer names them. */
const SEARCH_MYR=.04;
const OWN_SEARCH="\nYour service gives you a web_search of its own, and you may use it in this turn whenever the answer depends on current or public facts that are not supplied above. What it returns counts as a result obtained in this turn, also where the rules above speak of offered actions. Weather and prayer times still come from their own actions, and the web.search action remains the better choice when the user wants sources to open, because Aksara lists them under the answer. Search for the public subject only: never put the user's name, saved memory, documents, private data or credentials in a query. "+Search.QUERY+" "+Search.SOURCES+" After searching, name the sites you relied on, and write a link only if the search returned it. Do not say that you searched when you did not. "+Search.TELLING;
const NO_SEARCH="\nWeb search is off for this step: do not use the web_search of your own service, and work with the text supplied here.";
/** Turns the shared request body into what the chosen ILMU model documents. */
function shape(body,effort,search=false){
 const model=MODELS[body.model];
 if(!model)throw Object.assign(Error("Unknown ILMU model"),{status:400});
 body.max_tokens=Math.min(body.max_tokens||MAX_OUTPUT_TOKENS,MAX_OUTPUT_TOKENS);
 // Reasoning is counted as output, so a short answer still needs room for it.
 if(model.reasoning)Object.assign(body,{reasoning_effort:effort,max_tokens:Math.max(body.max_tokens,8192)});
 if(body.tool_choice==="required"&&!model.forcedTools)body.tool_choice="auto";
 if(body.response_format&&!model.json)delete body.response_format;
 // A PDF travels in the same content part as a picture.
 const rule=search?OWN_SEARCH:NO_SEARCH;
 if(model.searches)body.messages=body.messages.map((message,i)=>i||message.role!=="system"||message.content.endsWith(rule)?message:{...message,content:message.content+rule});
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
 * part is an estimate, and so is one web search for a model that has it; the real cost is recorded afterwards even when it is higher. */
function reservation(body){
 let bytes=size(body),files=0;
 for(const message of body.messages){
  if(Array.isArray(message.content))for(const part of message.content)if(part.type!=="text"){bytes-=size(part);files++;}
 }
 const price=MODELS[body.model];
 return Math.ceil((bytes+files*20000)*price.input+body.max_tokens*price.output+(price.searches?SEARCH_MYR*MICRO:0));
}
/** Text of a request without files, in bytes; 0 when it has files, whose tokens cannot be told from their size. */
const textBytes=body=>body.messages.some(message=>Array.isArray(message.content)&&message.content.some(part=>part.type!=="text"))?0:size(body);
/** The reported cost, or null when the provider reported none. ILMU charges its own web search without reporting it. The results are
 * counted as input, so an input far above what was sent (measured: 3.6 to 4.1 bytes a token) is booked as one search. */
function cost(model,usage,sent=0){
 const input=usage?.prompt_tokens,output=usage?.completion_tokens;
 if(!Number.isSafeInteger(input)||!Number.isSafeInteger(output)||input<0||output<0)return null;
 const cached=Math.min(input,Math.max(0,Number(usage.prompt_tokens_details?.cached_tokens)||0)),price=MODELS[model];
 const searched=price.searches&&sent>0&&input*2.5>sent?SEARCH_MYR*MICRO:0;
 return Math.ceil((input-cached)*price.input+cached*price.cached+output*price.output+searched);
}

/** Only this caller's share is used up: ILMU still answers everybody else. */
const IP_LIMIT="ip_daily_limit";
const refuse=(status,reason,retryAfterSeconds)=>Object.assign(Error("ILMU "+reason),{status,reason,retryAfterSeconds,preAdmissionHttp:true});
const ledger={
 // Netlify packs a module function without the packages that only a require() names, so the streaming function
 // imports the library itself and puts it here.
 library:()=>require("@netlify/blobs"),
 store(){
  const {getStore}=ledger.library(),event=Credentials.event(),options={name:"aksara-ilmu-spend-v1",consistency:"strong"};
  // A Lambda-style function receives its storage access in the event. The library's connectLambda leaves out the uncached
  // address, without which every strongly consistent read is refused.
  if(event?.blobs){
   const access=JSON.parse(Buffer.from(event.blobs,"base64").toString("utf8"));
   Object.assign(options,{siteID:event.headers["x-nf-site-id"],token:access.token,edgeURL:access.url,uncachedEdgeURL:access.url_uncached});
  }
  return getStore(options);
 }
};
// Months follow Malaysia time, like the provider's own billing.
const local=now=>new Date(now+8*3600000).toISOString(),day=now=>local(now).slice(0,10),month=now=>"month/"+local(now).slice(0,7);
const untilTomorrow=now=>86400-Math.floor((now+8*3600000)/1000)%86400;
/** Counts a cost in the month and in the day on which it became known. */
function spend(row,amount,now,ip){
 const today=day(now);
 if(row.day!==today)Object.assign(row,{day:today,today:0,ips:{}});
 row.today+=amount;row.spent+=amount;if(amount)row.ips[ip]=(row.ips[ip]||0)+amount;
}
/** The caller's network for one day, as a keyed hash: the address itself is never stored. IPv6 counts by its /64. */
function network(now){
 const ip=String(Credentials.event()?.headers?.["x-nf-client-connection-ip"]||"unknown").split(",")[0].trim().toLowerCase();
 let place=ip;
 if(ip.includes(":")&&!ip.includes(".")){
  const [head,tail]=ip.split("::"),left=head?head.split(":"):[],right=tail?tail.split(":"):[];
  place=[...left,...(tail===undefined?[]:Array(Math.max(0,8-left.length-right.length)).fill("0")),...right].slice(0,4).map(part=>part.replace(/^0+(?=.)/,"")).join(":");
 }
 return createHmac("sha256",String(process.env.ILMU_API_KEY||"")).update(day(now)+" "+place).digest("base64url").slice(0,16);
}
async function change(key,action){
 const store=ledger.store();
 for(let attempt=0;attempt<8;attempt++){
  const entry=await store.getWithMetadata(key,{type:"json",consistency:"strong"});
  const row=entry?.data||{spent:0,held:{}},result=action(row);
  if((await store.setJSON(key,row,entry?{onlyIfMatch:entry.etag}:{onlyIfNew:true})).modified)return result;
 }
 throw refuse(503,"spending_ledger_busy",5);
}
/** The library retries a failing storage for many seconds. A question must not wait for that: Free Fallback can answer it. */
const LEDGER_WAIT_MS=2500;
async function within(work){
 let timer;
 try{return await Promise.race([work,new Promise((_,reject)=>{timer=setTimeout(()=>reject(refuse(503,"spending_ledger_unavailable",60)),LEDGER_WAIT_MS);})]);}
 finally{clearTimeout(timer);}
}
/** Refuses when [amount] more would pass a limit. */
function admit(row,amount,ip,now){
 if(row.rest>now)throw refuse(503,"resting_after_failure",Math.ceil((row.rest-now)/1000));
 // A request whose end was never recorded may have been charged, so its hold counts as spent.
 for(const [held,value] of Object.entries(row.held))if(value.until<=now){spend(row,value.amount,now,value.ip);delete row.held[held];}
 const held=Object.values(row.held),today=row.day===day(now),micro=myr=>Math.round(myr*MICRO);
 if(held.length>=maxConcurrent())throw refuse(503,"too_many_at_once",5);
 const more=held.reduce((sum,value)=>sum+value.amount,0)+amount;
 if(row.spent+more>micro(limitMyr()))throw refuse(402,"monthly_limit",RECHECK_SECONDS);
 if((today?row.today:0)+more>micro(dailyMyr()))throw refuse(402,"daily_limit",Math.min(RECHECK_SECONDS,untilTomorrow(now)));
 const own=held.reduce((sum,value)=>sum+(value.ip===ip?value.amount:0),0)+amount;
 if((today?row.ips[ip]||0:0)+own>micro(perIpMyr()))throw refuse(402,IP_LIMIT,Math.min(RECHECK_SECONDS,untilTomorrow(now)));
}
/** Holds the reservation of one request. Without a working ledger nothing is spent. */
async function reserve(body,now=Date.now()){
 const id=randomUUID(),amount=reservation(body),ip=network(now),key=month(now);
 const hold={id,key,ip,amount,sent:textBytes(body),model:body.model,at:now,usage:null,charged:true};
 let late=false;
 const work=(async()=>change(key,row=>{
  if(late)throw refuse(503,"spending_ledger_unavailable",60);
  admit(row,amount,ip,now);
  row.held[id]={amount,ip,until:now+MAX_LEASE_MS};
 }))();
 try{await within(work);}
 catch(error){
  late=true;
  // A hold that is written after all belongs to a request that was never sent.
  void work.then(()=>settle({...hold,charged:false})).catch(()=>{});
  throw error.preAdmissionHttp?error:Object.assign(refuse(503,"spending_ledger_unavailable",60),{errorType:String(error.code||error.name).slice(0,45)});
 }
 return hold;
}
/** Why ILMU would not answer this caller now, for any instance of the gateway, or null when it can. Sends nothing to ILMU. */
async function resting(now=Date.now()){
 try{
  const row=(await within((async()=>ledger.store().getWithMetadata(month(now),{type:"json",consistency:"strong"}))()))?.data||{spent:0,held:{}};
  admit(row,TASK,network(now),now);return null;
 }catch(error){return error.reason||"spending_ledger_unavailable";}
}
/** Room that one step of a connector task needs, in millionths of a ringgit. */
const TASK=30000;
/** Replaces the hold with the reported cost. A refused request costs nothing; an unknown one keeps its reservation. */
async function settle(hold,now=Date.now()){
 const amount=hold.charged?cost(hold.model,hold.usage,hold.sent)??hold.amount:0;
 // An unrecorded end is safe: the hold itself counts once it expires.
 // [rest] is how long ILMU itself said, or implied, that it will refuse everybody.
 await within((async()=>change(hold.key,row=>{
  if(hold.rest)row.rest=now+hold.rest*1000;
  else if(hold.silent){
   // Requests that were already on their way when it was counted belong to the same failure.
   if(hold.at>=(row.silentAt||0)){
    row.silent=now-(row.silentAt||0)<INCIDENT_MS?(row.silent||0)+1:1;row.silentAt=now;
    row.rest=Math.max(row.rest||0,now+SILENT_REST_MS[Math.min(row.silent,SILENT_REST_MS.length)-1]);
   }
  }else if(hold.usage){delete row.rest;delete row.silent;delete row.silentAt;}
  if(!row.held[hold.id])return;
  delete row.held[hold.id];spend(row,amount,now,hold.ip);
 }))()).catch(()=>{});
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
module.exports={ID,IP_LIMIT,MODELS,PROVIDER,FAST,REASONING,state,ready,leading,gaveNothing,stopped,failedHere,modelFor,shape,refusal,reservation,cost,ledger,reserve,settle,resting,probe};
