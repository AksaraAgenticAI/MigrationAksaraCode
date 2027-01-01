"use strict";
// ILMU (Malaysia): the main provider, asked first whenever it is available. It is paid from the owner's credit, and in part by the
// monthly tokens of a free Claw plan.
// Its API key stays on the server. By the owner's decision nobody has to prove who they are, so anyone who reaches this
// gateway can use it: the shared ledger, which holds the daily, weekly and monthly limits and the number of requests at once, is
// what bounds the cost. Without the key, or once the limit is reached, Free Fallback answers alone.
// Model facts and prices: https://docs.ilmu.ai (read 2026-12-27).
const {createHmac,randomUUID}=require("node:crypto");
const Credentials=require("./adaptive-credentials"),Search=require("./search-guide"),Transport=require("./aksara-transport");

const ID="ilmu",FAST="ilmu-mini-v3.3",REASONING="ilmu-glm-5.3-flash",PLAN="ilmu-nemo-nano";
/** RM for one million tokens. [PLAN] belongs to the owner's Claw plan: ILMU takes its tokens from a monthly allowance, never from
 * the credit, and refuses it once they are gone. ILMU does not say whether it searches the web. */
const MODELS=Object.freeze({
 [FAST]:Object.freeze({input:.20,cached:.02,output:1.20,reasoning:false,forcedTools:true,json:true}),
 [REASONING]:Object.freeze({input:.55,cached:.10,output:1.85,reasoning:true,forcedTools:false,json:false,searches:true}),
 [PLAN]:Object.freeze({input:0,cached:0,output:0,reasoning:true,forcedTools:true,json:true,plan:true})
});
/** The ILMU models for one kind of work, best first. The next one is asked only when the allowance of the one before is used up.
 * The owner's questions belong to the reasoning model in every Thinking Mode: on 2026-12-28 the plan's model got sums, logic and
 * remembered facts wrong and said that it had done what it had not. The inner steps that need forced tools or JSON, which the
 * reasoning model does not document, use the plan first. A picture stays with the models it was tried on. The steps of a project keep
 * the fast model first: such a step counts only when it is complete, and within Netlify's 30 seconds a four-page report was ready after
 * 8 on it and never on the reasoning model (2026-12-27); the plan's model has not been timed. */
const modelsFor=({structured=false,project=false,picture=false}={})=>project?[FAST,PLAN]:picture?[structured?FAST:REASONING,PLAN]:
 structured?[PLAN,FAST]:[REASONING,PLAN];
const modelFor=kind=>modelsFor(kind)[0];
/** The models a project may go on with. It keeps its own; once the credit is empty the plan takes over, if the app can record that. */
const continuing=route=>[...new Set([route.model,...(route.provider===ID&&route.planTakeover===true?[PLAN]:[])])];
const PROVIDER=Object.freeze({id:ID,key:"ILMU_API_KEY",allow:null,url:"https://api.ilmu.ai/v1/chat/completions",model:FAST});
// ILMU's GLM Copilot example declares 128,000 output tokens. Keep its documented model ceiling here;
// the active gateway deadline, phone session envelope and the owner's spend ledger close a turn earlier when needed.
const MAX_OUTPUT_TOKENS=128000;
/** The monthly allowance of Claw Free. ILMU reports only what is left; a larger plan shows itself by a larger remainder. */
const PLAN_TOKENS=5e6;
/** ILMU's report may be this old when it is sent. */
const REPORT_LAG_MS=60000;
/** A report from another month of the plan says nothing about this one. */
const PLAN_MONTH_MS=31*86400000;
/** Takes over what ILMU reported to [hold]. Within a month of the plan the balance only falls, so of reports that may overlap the lower one
 * is right. One to a request that began well after the last accepted report is newer in any case, also when the plan has been renewed. */
function reported(row,hold,now){
 const known=row.plan;
 if(hold.why==="absent")delete row.plan;
 else if(hold.why){row.plan={left:0,of:Math.max(PLAN_TOKENS,known?.of||0),at:now};}
 else if(!known||hold.left<=known.left||hold.at>=known.at+REPORT_LAG_MS)row.plan={left:hold.left,of:Math.max(PLAN_TOKENS,known?.of||0,hold.left),at:now};
}
const MAX_LEASE_MS=120000,MICRO=1e6;
const number=(value,fallback,min,max)=>{const n=Number(value);return value===undefined||value===""||!Number.isFinite(n)?fallback:Math.max(min,Math.min(max,n));};
// Missing environment variables fall back to the owner's current production budget.
// Explicit values remain under the owner's control in Netlify.
const limitMyr=(env=process.env)=>number(env.ILMU_MONTHLY_LIMIT_MYR,80,0,10000);
const weeklyMyr=(env=process.env)=>number(env.ILMU_WEEKLY_LIMIT_MYR,50,0,10000);
const dailyMyr=(env=process.env)=>number(env.ILMU_DAILY_LIMIT_MYR,20,0,10000);
const perIpMyr=(env=process.env)=>number(env.ILMU_DAILY_LIMIT_PER_IP_MYR,20,0,10000);
// Each kind of work has its own room. An open microphone holds its place for as long as it listens, so it may not take the
// place of an answer, nor of the speech that reads the answer aloud. The money is still one ledger for all of them.
const LANES=Object.freeze({"ilmu-asr-v4.2":"asr","ilmu-tts-v2.1":"tts"}),laneOf=model=>LANES[model]||"chat";
const maxConcurrent=(lane="chat",env=process.env)=>Math.floor(lane==="asr"?number(env.ILMU_MAX_CONCURRENT_ASR,12,1,50):
 lane==="tts"?number(env.ILMU_MAX_CONCURRENT_TTS,6,1,50):number(env.ILMU_MAX_CONCURRENT,6,1,50));
/** Microphones one installation may hold open: the one in use, and one that still closes after a reconnect. */
const ASR_PER_CALLER=2;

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
 body.max_tokens=Math.min(Number.isSafeInteger(body.max_tokens)&&body.max_tokens>0?body.max_tokens:MAX_OUTPUT_TOKENS,MAX_OUTPUT_TOKENS);
 // Reasoning is counted as output, so a short answer still needs room for it.
 if(model.reasoning)Object.assign(body,{reasoning_effort:effort,max_tokens:Math.max(body.max_tokens,8192)});
 else delete body.reasoning_effort;
 if(body.tool_choice==="required"&&!model.forcedTools)body.tool_choice="auto";
 if(body.response_format&&!model.json)delete body.response_format;
 // A PDF travels in the same content part as a picture.
 const rule=search?OWN_SEARCH:NO_SEARCH;
 if(model.searches)body.messages=body.messages.map((message,i)=>i||message.role!=="system"||message.content.endsWith(rule)?message:{...message,content:message.content+rule});
 body.messages=body.messages.map(message=>!Array.isArray(message.content)?message:{...message,
  content:message.content.map(part=>part.type==="file"?{type:"image_url",image_url:{url:part.file.file_data}}:part)});
 return body;
}
/** What is paid for in one way and runs out together. */
const poolOf=model=>MODELS[model]?.plan?"plan":"paid";
// Speech is PAYG, not a language-model token allowance. Micro-MYR rates from
// https://docs.ilmu.ai/docs/models/pricing (2026-12-30).
const SPEECH_RATES=Object.freeze({"ilmu-asr-v4.2":200,"ilmu-tts-v2.1":80});
const speechCost=(model,units)=>Object.hasOwn(SPEECH_RATES,model)&&Number.isFinite(units)&&units>=0?Math.ceil(units*SPEECH_RATES[model]):null;
/** Aksara's own limits and ILMU's empty balance or allowance: these close one pool, and the other can still answer. */
const IP_LIMIT="ip_daily_limit",CLOSED=new Set(["monthly_limit","weekly_limit","daily_limit",IP_LIMIT,"paid_quota_exhausted","plan_unavailable"]);
/** How long a pool that ILMU itself refused is left alone. ILMU does not say when the plan starts again. */
const CLOSED_SECONDS=Object.freeze({paid:900,plan:3600});
/** What a refusal says about the pool of [model]: "used_up", "absent" when the account has no such plan, or "" when it says nothing.
 * A rate limit, a rejected key and any other refusal are not about the pool. The dots of [code] may have been removed. */
function emptied(model,status,code){
 if(status===402||/(?:no_allocation|quota_exhausted)$/.test(code))return "used_up";
 return poolOf(model)==="plan"&&[403,404].includes(status)&&/(?:model_not_allowed|model_not_found|service_error_403)$/.test(code)?"absent":"";
}
/** The same for a response. ILMU names the reason in a header, in the body, or both; the body stays readable for whoever comes next. */
async function closes(model,response){
 if(response.ok)return "";
 let code=String(response.headers?.get?.("x-ilmu-error-code")||"");
 if(!code&&[403,404,429].includes(response.status))code=String((await Transport.readBoundedJson(response.clone(),65536).catch(()=>null))?.error?.code||"");
 return emptied(model,response.status,code);
}
/** Closes the pool of a request that was refused for it. */
const shut=(hold,why)=>Object.assign(hold,{closed:CLOSED_SECONDS[poolOf(hold.model)],why});

const size=value=>Buffer.byteLength(typeof value==="string"?value:JSON.stringify(value??""),"utf8");
/** Measure the wire envelope without serializing the media itself. Each non-text part occupies a four-byte null
 * placeholder; subtract those bytes to preserve the existing estimate (the surrounding array punctuation remains).
 * The request is not mutated. For text-only bodies the same byte count also drives search-cost detection. */
function measure(body){
 let messages,files=0,removed=0;
 for(const [index,message] of body.messages.entries()){
  if(!Array.isArray(message.content))continue;
  let parts;
  for(const [i,part] of message.content.entries()){
   if(part.type==="text")continue;
   if(!parts)parts=message.content.slice();
   parts[i]=null;files++;removed+=4;
   // Preserve the old raw-string byte estimate even for a non-object content part.
   if(typeof part==="string")removed-=size(JSON.stringify(part))-size(part);
  }
  if(parts){
   if(!messages)messages=body.messages.slice();
   messages[index]={...message,content:parts};
  }
 }
 return {bytes:size(messages?{...body,messages}:body)-removed,files};
}
/** What a request is held for before it is sent, in millionths of a ringgit. Text is an upper bound, because no token is
 * shorter than a byte, and output is limited by the request. ILMU documents no size for a picture or PDF in tokens, so that
 * part is an estimate, and so is one web search for a model that has it; the real cost is recorded afterwards even when it is higher. */
function estimatedCost(body,{bytes,files}){
 const price=MODELS[body.model];
 return Math.ceil((bytes+files*20000)*price.input+body.max_tokens*price.output+(price.searches?SEARCH_MYR*MICRO:0));
}
const reservation=body=>estimatedCost(body,measure(body));
/** The reported cost, or null when the provider reported none. ILMU charges its own web search without reporting it. The results are
 * counted as input, so an input far above what was sent (measured: 3.6 to 4.1 bytes a token) is booked as one search. */
function cost(model,usage,sent=0){
 if(Object.hasOwn(SPEECH_RATES,model))return speechCost(model,model==="ilmu-asr-v4.2"?usage?.seconds:usage?.input_characters);
 const input=usage?.prompt_tokens,output=usage?.completion_tokens;
 if(!Number.isSafeInteger(input)||!Number.isSafeInteger(output)||input<0||output<0)return null;
 const cached=Math.min(input,Math.max(0,Number(usage.prompt_tokens_details?.cached_tokens)||0)),price=MODELS[model];
 const searched=price.searches&&sent>0&&input*2.5>sent?SEARCH_MYR*MICRO:0;
 return Math.ceil((input-cached)*price.input+cached*price.cached+output*price.output+searched);
}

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
/** Weeks begin on Monday and are named by that day. */
const weekday=now=>(new Date(now+8*3600000).getUTCDay()+6)%7,week=now=>day(now-weekday(now)*86400000);
const untilNextWeek=now=>untilTomorrow(now)+(6-weekday(now))*86400;
const untilNextMonth=now=>{const [year,index]=local(now).split("-").map(Number);return Math.ceil((Date.UTC(year,index,1)-8*3600000-now)/1000);};
/** A legacy record may know only its most recent day. */
const thisWeek=(row,now)=>row.week===week(now)?row.weekly:row.week===undefined&&row.day===day(now)?row.today:0;
async function read(store,key,now){
 const entry=await store.getWithMetadata(key,{type:"json",consistency:"strong"});
 const nearRollover=now!==undefined&&Number(day(now).slice(-2))<=7;
 if(entry?.data&&!nearRollover)return {entry,row:entry.data};
 const [year,index]=key.slice(6).split("-").map(Number),before="month/"+new Date(Date.UTC(year,index-2,1)).toISOString().slice(0,7);
 const previous=(await store.getWithMetadata(before,{type:"json",consistency:"strong"}))?.data||{};
 const {plan,closed}=previous;
 const row=entry?.data||{spent:0,held:{},liveWeekCarry:true,...(plan?{plan}:{}),...(closed?{closed}:{})};
 if(!nearRollover)return {entry,row};
 // The old month's settlements can change after this month is first written.
 // Re-read its contribution so a late completion replaces the held amount.
 const priorHolds=Object.values(previous.held||{});
 const active={};
 for(const value of priorHolds)if(value.until>now){const lane=value.lane||"chat";active[lane]=(active[lane]||0)+1;}
 const weekHeld=priorHolds.reduce((sum,value)=>sum+(week(value.at??value.until-MAX_LEASE_MS)===week(now)?value.amount:0),0);
 // Older rows already copied a snapshot. Add only settlements explicitly recorded late by this version.
 const carried=row.liveWeekCarry?thisWeek(previous,now):(previous.lateWeekly?.[week(now)]||0);
 return {entry,row,previousMonth:{active,weekly:carried+weekHeld}};
}
/** Counts a cost in the month, the week and the day on which it became known. */
function spend(row,amount,now,ip){
 const today=day(now);
 Object.assign(row,{weekly:thisWeek(row,now)+amount,week:week(now)});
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
 return keyed(now,place);
}
const keyed=(now,value)=>createHmac("sha256",String(process.env.ILMU_API_KEY||"")).update(day(now)+" "+value).digest("base64url").slice(0,16);
async function change(key,action,now){
 const store=ledger.store();
 for(let attempt=0;attempt<8;attempt++){
  const {entry,row,previousMonth}=await read(store,key,now),result=action(row,previousMonth);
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
/** What each request still has to write. An answer does not wait for its bookkeeping, but the next step of the question does. */
const pending=new WeakMap();
const written=()=>Promise.all(pending.get(Credentials.event())||[]);
/** Runs a request and lets nothing end before its ledger is written, unless [event.afterAnswer] takes that over to deliver the answer first. */
async function finishing(event,block){
 pending.set(event,[]);
 try{return await block();}
 finally{
  const work=Promise.all(pending.get(event));
  if(event.afterAnswer)event.afterAnswer(work);else await work;
 }
}
/** Records how [holds] ended. */
async function finish(holds){
 if(!holds.length)return;
 const work=settle(holds),list=pending.get(Credentials.event());
 if(list)list.push(work);else await work;
}
/** A request whose end was never recorded may have been charged, so its hold counts as spent. */
function expire(row,now){
 for(const [held,value] of Object.entries(row.held))if(value.until<=now){spend(row,value.amount,now,value.ip);delete row.held[held];}
}
/** Refuses when [model] cannot be asked now, or when [amount] more would pass a limit. The limits are about money, so the plan has none. */
function admit(row,model,amount,ip,now,previousMonth,caller=""){
 if(row.rest>now)throw refuse(503,"resting_after_failure",Math.ceil((row.rest-now)/1000));
 expire(row,now);
 const held=Object.values(row.held),today=row.day===day(now),micro=myr=>Math.round(myr*MICRO),pool=poolOf(model);
 const lane=laneOf(model),here=held.filter(value=>(value.lane||"chat")===lane);
 if(lane==="asr"&&caller&&here.filter(value=>value.caller===caller).length>=ASR_PER_CALLER)throw refuse(503,"voice_sessions_open",5);
 if(here.length+(previousMonth?.active?.[lane]||0)>=maxConcurrent(lane))throw refuse(503,"too_many_at_once",5);
 if(row.closed?.[pool]>now)throw refuse(402,pool==="plan"?"plan_unavailable":"paid_quota_exhausted",Math.ceil((row.closed[pool]-now)/1000));
 if(pool==="plan")return;
 const more=held.reduce((sum,value)=>sum+value.amount,0)+amount;
 if(row.spent+more>micro(limitMyr()))throw refuse(402,"monthly_limit",RECHECK_SECONDS);
 if(thisWeek(row,now)+(previousMonth?.weekly||0)+more>micro(weeklyMyr()))throw refuse(402,"weekly_limit",Math.min(RECHECK_SECONDS,untilNextWeek(now)));
 if((today?row.today:0)+more>micro(dailyMyr()))throw refuse(402,"daily_limit",Math.min(RECHECK_SECONDS,untilTomorrow(now)));
 const own=held.reduce((sum,value)=>sum+(value.ip===ip?value.amount:0),0)+amount;
 if((today?row.ips[ip]||0:0)+own>micro(perIpMyr()))throw refuse(402,IP_LIMIT,Math.min(RECHECK_SECONDS,untilTomorrow(now)));
}
/** Holds the reservation of one request. Without a working ledger nothing is spent. */
async function reserve(body,now=Date.now(),deadline){
 const measured=measure(body);
 const hold=await reserveAmount(body.model,estimatedCost(body,measured),measured.files?0:measured.bytes,now,deadline);
 // Only for a stream that ends without a receipt. Text was measured at 3.6 to 4.1 bytes a token.
 hold.inputTokens=Math.ceil(measured.bytes/3)+measured.files*20000;
 return hold;
}
async function reserveSpeech(model,units,deadline,now=Date.now(),caller=""){
 const amount=speechCost(model,units);
 if(amount===null||amount<=0||!Number.isSafeInteger(amount))throw refuse(400,"invalid_speech_usage",0);
 // A nearly depleted paid budget may still fund a short ASR session.
 // Its relay cannot submit more audio than this atomically admitted amount.
 return reserveAmount(model,amount,0,now,deadline,model==="ilmu-asr-v4.2",caller&&keyed(now,caller));
}
async function reserveAmount(model,amount,sent,now,deadline,partialAsr=false,caller=""){
 const id=randomUUID(),ip=network(now),key=month(now);
 const until=Math.max(now+MAX_LEASE_MS,Number.isSafeInteger(deadline)?deadline+30000:0);
 const hold={id,key,ip,amount,sent,model,at:now,usage:null,charged:true};
 let late=false;
 const work=(async()=>change(key,(row,previousMonth)=>{
  if(late)throw refuse(503,"spending_ledger_unavailable",60);
  let admittedAmount=amount;
  if(partialAsr){
   expire(row,now);
   const held=Object.values(row.held),sum=held.reduce((n,h)=>n+h.amount,0),own=held.reduce((n,h)=>n+(h.ip===ip?h.amount:0),0),today=row.day===day(now);
   const remaining=Math.floor(Math.min(
    Math.round(limitMyr()*MICRO)-row.spent-sum,
    Math.round(weeklyMyr()*MICRO)-thisWeek(row,now)-(previousMonth?.weekly||0)-sum,
    Math.round(dailyMyr()*MICRO)-(today?row.today:0)-sum,
    Math.round(perIpMyr()*MICRO)-(today?row.ips[ip]||0:0)-own));
   // Minimum ASR turn is 100 ms = 20 micro-MYR. If it doesn't fit,
   // let the normal admission logic report the actual limiting reason.
   if(remaining>=20)admittedAmount=Math.min(amount,remaining);
  }
  admit(row,model,admittedAmount,ip,now,previousMonth,caller);
  hold.amount=admittedAmount;
  const lane=laneOf(model);
  row.held[id]={amount:admittedAmount,ip,at:now,until,...(lane==="chat"?{}:{lane}),...(caller?{caller}:{})};
 },now))();
 try{await within(work);}
 catch(error){
  late=true;
  // A hold that is written after all belongs to a request that was never sent.
  void work.then(()=>settle({...hold,charged:false})).catch(()=>{});
  throw error.preAdmissionHttp?error:Object.assign(refuse(503,"spending_ledger_unavailable",60),{errorType:String(error.code||error.name).slice(0,45)});
 }
 return hold;
}
/** Keeps the place of a session that is still open. One whose server died is not renewed, and its place returns by itself. */
async function renew(hold,now=Date.now()){
 await within((async()=>change(hold.key,row=>{const held=row.held[hold.id];if(held)held.until=Math.max(held.until,now+MAX_LEASE_MS+30000);}))());
}
/** The first refusal that says when this caller can come back: the limits on money belong to a day, week or month, the plan does not. */
const telling=refusals=>refusals.find(error=>error.reason!=="plan_unavailable")||refusals[0];
/** Asks the models in order until one is not refused for an empty pool, and returns its answer. Such a refusal comes before any answer
 * and costs nothing, so nothing is repeated. [holds] receives every reservation; [send] posts [body] as it then stands. */
async function ask(body,models,{effort,planEffort=effort,search=false,holds,deadline,stopped=()=>false,send}){
 const plain={...body},refusals=[];
 await written();
 for(const model of models){
  for(const name of Object.keys(body))delete body[name];
  shape(Object.assign(body,plain,{model}),model===PLAN?planEffort:effort,search);
  let hold;
  try{hold=await reserve(body,Date.now(),deadline);}
  catch(error){if(!CLOSED.has(error.reason))throw error;refusals.push(error);continue;}
  holds.push(hold);
  hold.search=search&&MODELS[model].searches===true;
  if(stopped()){hold.charged=false;throw new DOMException("Dihentikan","AbortError");}
  // A slow reservation can commit after the active month has changed.
  if(hold.key!==month(Date.now())){
   hold.charged=false;
   throw refuse(503,"spending_ledger_busy",5);
  }
  const response=await send(),pool=poolOf(model);
  const why=await closes(model,response);
  if(!why){
   hold.admitted=response.ok;
   const left=response.headers?.get?.("x-ilmu-token-balance");
   if(response.ok&&pool==="plan"&&/^\d+$/.test(left||""))hold.left=Number(left);
   return response;
  }
  void response.body?.cancel?.().catch(()=>{});
  shut(hold,why).charged=false;
  refusals.push(refuse(402,pool==="plan"?"plan_unavailable":"paid_quota_exhausted",hold.closed));
 }
 // Work that is bound to one pool says nothing about ILMU for the other kinds.
 throw Object.assign(telling(refusals),{onePool:new Set(models.map(poolOf)).size===1});
}
/** The first ILMU model for [kind] that would answer this caller now, for any instance of the gateway, or else why none does.
 * Sends nothing to ILMU. */
async function open(kind,now=Date.now()){
 const refusals=[];
 await written();
 try{
  const {row,previousMonth}=await within((async()=>read(ledger.store(),month(now),now))());
  for(const model of modelsFor(kind))try{admit(row,model,TASK,network(now),now,previousMonth);return {model};}catch(error){refusals.push(error);}
  return {reason:telling(refusals).reason};
 }catch(error){return {reason:error.reason||"spending_ledger_unavailable"};}
}
const resting=async(now=Date.now())=>(await open({},now)).reason||null;
/** What is left of the limits for this caller, in whole percent and never in ringgit, or null when the record cannot be read.
 * Requests that are still running count with the amount they hold, because that much cannot be spent by anybody else.
 * Today is the tighter of the limit for everybody and the one for this network. The plan appears once ILMU has reported it. */
async function usage(now=Date.now()){
 await written();
 try{
  const {row,previousMonth}=await within((async()=>read(ledger.store(),month(now),now))());
  expire(row,now);
  // Less than one small step can use counts as nothing.
  const share=(spent,myr)=>myr*MICRO-spent<=TASK?0:Math.max(1,Math.min(100,Math.floor(100-spent*100/(myr*MICRO)))),today=row.day===day(now);
  const held=Object.values(row.held),holding=own=>held.reduce((sum,value)=>sum+(own&&value.ip!==ip?0:value.amount),0),ip=network(now);
  const paid=!(row.closed?.paid>now),plan=now-row.plan?.at<PLAN_MONTH_MS?row.plan:null,open=!(row.closed?.plan>now);
  return {paid,
   today:{left:Math.min(share((today?row.today:0)+holding(),dailyMyr()),share((today?row.ips[ip]||0:0)+holding(true),perIpMyr())),resetSeconds:untilTomorrow(now)},
   week:{left:share(thisWeek(row,now)+(previousMonth?.weekly||0)+holding(),weeklyMyr()),resetSeconds:untilNextWeek(now)},
   month:{left:share(row.spent+holding(),limitMyr()),resetSeconds:untilNextMonth(now)},
   ...(plan?{plan:{left:open&&plan.left>0?Math.max(1,Math.min(100,Math.floor(plan.left*100/plan.of))):0}}:{})};
 }catch(_){return null;}
}
/** Room that one step of a connector task needs, in millionths of a ringgit. */
const TASK=30000;
/** Replaces each hold with its reported cost, in one write. A refused request costs nothing; an unknown one keeps its reservation. */
async function settle(holds,now=Date.now()){
 const all=[holds].flat();
 // An unrecorded end is safe: the hold itself counts once it expires.
 await Promise.all([...new Set(all.map(hold=>hold.key))].map(key=>within((async()=>change(key,row=>{
  for(const hold of all)if(hold.key===key)record(row,hold,now);
 }))()).catch(()=>{})));
}
/** Output tokens a second that no answer is assumed to exceed. ILMU does not show its reasoning, so time has to bound it. */
const UNSEEN_TOKENS_PER_SECOND=150;
/** What a stream cost that ILMU accepted but never reported, because the person stopped it or the connection broke. The hold is for
 * the largest possible answer, which such a stream did not give; it stays the upper limit. Null without an accepted stream: then nothing
 * is known, and the whole hold counts. */
function unreported(hold,now){
 if(!hold.admitted||!Number.isSafeInteger(hold.outputBytes)||!hold.inputTokens)return null;
 const price=MODELS[hold.model],seconds=Math.max(0,now-hold.at)/1000;
 const output=Math.max(hold.outputBytes/2,seconds*UNSEEN_TOKENS_PER_SECOND);
 return Math.min(hold.amount,Math.ceil(hold.inputTokens*price.input+output*price.output+(hold.search?SEARCH_MYR*MICRO:0)));
}
function record(row,hold,now){
 const amount=hold.charged?cost(hold.model,hold.usage,hold.sent)??unreported(hold,now)??hold.amount:0,pool=poolOf(hold.model);
 // [closed] is about one pool. An answer that was already on its way when the pool closed does not open it again.
 if(hold.closed)row.closed={...row.closed,[pool]:now+hold.closed*1000};
 else if(hold.usage&&!hold.estimated&&hold.at>row.closed?.[pool]-CLOSED_SECONDS[pool]*1000)delete row.closed[pool];
 if(pool==="plan"&&(hold.why||hold.left!==undefined))reported(row,hold,now);
 // [rest] is how long ILMU itself said, or implied, that it will refuse everybody.
 if(hold.rest)row.rest=now+hold.rest*1000;
 else if(hold.silent){
  // Requests that were already on their way when it was counted belong to the same failure.
  if(hold.at>=(row.silentAt||0)){
   row.silent=now-(row.silentAt||0)<INCIDENT_MS?(row.silent||0)+1:1;row.silentAt=now;
   row.rest=Math.max(row.rest||0,now+SILENT_REST_MS[Math.min(row.silent,SILENT_REST_MS.length)-1]);
  }
 }else if(hold.usage&&!hold.estimated){delete row.rest;delete row.silent;delete row.silentAt;}
 if(!row.held[hold.id])return;
 delete row.held[hold.id];
 const crossedMonth=hold.key!==month(now);
 const bookedAt=crossedMonth?hold.at:now;
 if(crossedMonth&&week(bookedAt)===week(now)){
  row.lateWeekly={ [week(now)]:(row.lateWeekly?.[week(now)]||0)+amount };
 }
 spend(row,amount,bookedAt,hold.ip);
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
module.exports={ID,IP_LIMIT,MODELS,PROVIDER,FAST,REASONING,PLAN,state,ready,leading,gaveNothing,stopped,failedHere,modelsFor,modelFor,continuing,shape,emptied,closes,shut,reservation,cost,ledger,reserve,reserveSpeech,renew,speechCost,settle,finish,finishing,ask,open,resting,usage,probe};
