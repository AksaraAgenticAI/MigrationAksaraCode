"use strict";
/* Native-only observed runtime. No Web quality registry or user text. */
// The same scale the app uses to compare its own routes: a wait of SCALE_MS halves the value of an answer.
const SCALE_MS=4000,NEUTRAL_MS=2500,HALF_LIFE_MS=60*60*1000,MEMORY_MS=24*60*60*1000;
// Routes this close are about as good. A first estimate, to be corrected with measurements from real use.
const COMPARABLE=0.8;
const PATIENCE=Object.freeze({low:{speed:1,quality:1},medium:{speed:.7,quality:1.5},high:{speed:.35,quality:2.5}});
function createRuntime({ttl:TTL=30*60*1000}={}){
 const rows=new Map(),profiles=new Map(),lastAsked=new Map(),qualities=new Map();
 // Only bounded, runtime-observed task classes and effort; never user content.
 const profileKey=(effort,task)=>["low","medium","high"].includes(effort)&&typeof task==="string"&&/^[a-z][a-z_]{0,31}$/.test(task)?effort+":"+task:null;
 function profile(id,effort,task,now){const x=profiles.get(id)?.get(profileKey(effort,task));return x&&now-x.at>=0&&now-x.at<TTL?x:null;}
 function observeProfile(id,ok,ms,now,meta){
  const key=profileKey(meta?.effort,meta?.task);if(!key)return;
  let entries=profiles.get(id);if(!entries){entries=new Map();profiles.set(id,entries);}
  const old=profile(id,meta.effort,meta.task,now);
  const model=ok&&typeof meta.model==="string"?meta.model.slice(0,140):"";
  // Don't transfer exact-model evidence to a newly observed model.
  const x=old&&(!model||!old.model||old.model===model)?old:{ok:0,fail:0,ms:0,firstMs:undefined,reasoning:0,controls:0,model:""};
  const decay=x.ok+x.fail>=40?.5:1;
  if(!entries.has(key)&&entries.size>=64){const oldest=[...entries].sort((a,b)=>a[1].at-b[1].at)[0];entries.delete(oldest[0]);}
  entries.set(key,{ok:Math.floor(x.ok*decay)+(ok?1:0),fail:Math.floor(x.fail*decay)+(ok?0:1),ms:ok&&Number.isFinite(ms)?Math.round(x.ms?0.8*x.ms+0.2*ms:ms):x.ms,firstMs:ok&&Number.isFinite(meta.firstTokenMs)&&meta.firstTokenMs>=0?Math.round(x.firstMs?0.8*x.firstMs+0.2*meta.firstTokenMs:meta.firstTokenMs):x.firstMs,reasoning:Math.floor(x.reasoning*decay)+(ok&&Number.isFinite(meta.reasoningTokens)&&meta.reasoningTokens>0?1:0),controls:Math.floor(x.controls*decay)+(ok&&meta.reasoningControlAccepted===true?1:0),model:model||x.model,at:now});
 }
 function get(id,now=Date.now()){const x=rows.get(id);return x&&(now-x.at<TTL||x.until>now)?x:{ok:0,fail:0,ms:0,at:0,until:0};}
 function observe(id,ok,ms,status=0,now=Date.now(),retryAfterSeconds=0,meta){
  const x=get(id,now),decay=x.ok+x.fail>=40?0.5:1;
  const hint=Math.max(0,Math.min(3600000,(Number(retryAfterSeconds)||0)*1000));
  // One 400 is usually one person's oversized or unsupported question, and this memory is shared by everybody the
  // instance serves. Only a provider that says it twice in a row, with no answer in between, is set aside for longer.
  const refused=status===400&&!ok;
  const wait=ok?0:refused&&!x.refused?Math.max(15000,hint):[402,429].includes(status)?Math.max(60000,hint):[400,401,403,404].includes(status)?Math.max(300000,hint):status>=500||[0,408].includes(status)?Math.max(15000,hint):hint;
  rows.set(id,{refused,ok:Math.floor(x.ok*decay)+(ok?1:0),fail:Math.floor(x.fail*decay)+(ok?0:1),ms:ok&&Number.isFinite(ms)?Math.round(x.ms?0.8*x.ms+0.2*ms:ms):x.ms,firstMs:ok&&Number.isFinite(meta?.firstTokenMs)&&meta.firstTokenMs>=0?Math.round(x.firstMs?0.8*x.firstMs+0.2*meta.firstTokenMs:meta.firstTokenMs):x.firstMs,at:now,until:ok?0:now+wait,status:ok?200:status});
  if(meta)observeProfile(id,ok,ms,now,meta);
 }
 /** Noted when a request really goes out, so a provider whose answer teaches nothing still gives up its turn. */
 function asked(id,now=Date.now()){lastAsked.set(id,now);}
 const fresh=(at,now)=>Math.pow(.5,Math.max(0,now-at)/HALF_LIFE_MS);
 // Old failures fade, and a slow measurement drifts back to neutral, so nobody is judged for ever by one bad hour.
 function value(x,effort,quality,now){
  const patience=PATIENCE[effort]||PATIENCE.low,old=fresh(x.at,now),seen=x.firstMs||x.ms||NEUTRAL_MS;
  const ms=seen>NEUTRAL_MS?NEUTRAL_MS+(seen-NEUTRAL_MS)*old:seen;
  return (x.ok+2.5)/(x.ok+x.fail*old+2.5)*Math.pow(SCALE_MS/(SCALE_MS+ms),patience.speed)*Math.pow(quality,patience.quality);
 }
 // Rank only admitted routes; no vendor-name prior or session affinity. One route nobody has tried yet goes first, so
 // each is measured once instead of the first lucky one keeping the lead. Then routes about as good as the best share
 // the work, the one asked longest ago first; a clearly better route always wins.
 function order(ids,effort,now=Date.now(),_preferred="",task="general"){
  const candidates=[...new Set(ids)].filter(id=>get(id,now).until<=now);
  candidates.sort();
  if(!candidates.length)return [];
  const offset=((Math.floor(now)%candidates.length)+candidates.length)%candidates.length;
  const tie=new Map(candidates.map((_,i)=>[candidates[(i+offset)%candidates.length],i]));
  const untried=[],known=[];
  for(const id of candidates){
   const x=get(id,now),turn=Math.max(lastAsked.get(id)||0,x.at),quality=qualities.get(id)??1;
   if(!(x.ok+x.fail)&&(!turn||now-turn>=TTL)){untried.push(id);continue;}
   const p=profile(id,effort,task,now),overall=value(x,effort,quality,now),n=p?p.ok+p.fail:0,weight=n?Math.min(.8,n/(n+2)):0;
   known.push({id,turn,score:weight?(1-weight)*overall+weight*value(p,effort,quality,now):overall});
  }
  untried.sort((a,b)=>tie.get(a)-tie.get(b));
  const near=Math.max(...known.map(v=>v.score))*COMPARABLE;
  known.sort((a,b)=>(b.score>=near)-(a.score>=near)||(a.score>=near?a.turn-b.turn:0)||b.score-a.score||tie.get(a.id)-tie.get(b.id));
  return [...untried.slice(0,1),...known.map(v=>v.id),...untried.slice(1)];
 }
 // An instance forgets when it stops, so the app keeps these numbers and sends them back. They count for that one
 // request only: what a caller claims never changes how anybody else is served.
 function turn(ids,memory=[]){
  const own=createRuntime({ttl:MEMORY_MS}),now=Date.now(),told=new Map(memory.map(row=>[row.provider,row]));
  own.adopt([...new Set(ids)].map(id=>{
   const here=rows.get(id)?get(id,now):null,row=told.get(id),newer=row&&row.at>(here?.at||0)?row:here;
   return {id,row:newer,asked:Math.max(lastAsked.get(id)||0,row?.asked||0),quality:row?.quality};
  }),profiles);
  // [observeOwn] is for a refusal that concerns this caller alone.
  return {...own,observeOwn:own.observe,observe(...a){observe(...a);own.observe(...a);},asked(...a){asked(...a);own.asked(...a);}};
 }
 function adopt(list,evidence){
  for(const {id,row,asked:at,quality} of list){
   if(row&&row.at)rows.set(id,{ok:row.ok,fail:row.fail,ms:row.ms,firstMs:row.firstMs,at:row.at,until:row.until,refused:row.refused});
   if(at)lastAsked.set(id,at);
   if(quality)qualities.set(id,quality);
  }
  for(const [id,entries] of evidence)profiles.set(id,new Map(entries));
 }
 // Ages instead of times: the clocks of the app and of this instance need not agree.
 function snapshot(ids,now=Date.now()){
  return ids.flatMap(id=>{
   const x=get(id,now),last=lastAsked.get(id)||0;
   if(!x.at&&!last)return [];
   return [{provider:id,ok:x.ok,fail:x.fail,ms:x.ms||0,firstMs:x.firstMs||0,refused:x.refused===true,
    ...(x.at?{age:Math.max(0,now-x.at)}:{}),...(last?{askedAge:Math.max(0,now-last)}:{}),...(x.until>now?{wait:x.until-now}:{})}];
  });
 }
 // What an order was based on, for the owner's inspector: public provider names and numbers only.
 function explain(ids,effort,task="general",now=Date.now()){
  return ids.slice(0,6).map(id=>{const x=get(id,now),p=profile(id,effort,task,now),ms=p?.firstMs||p?.ms||x.firstMs||x.ms;
   return {provider:id,tries:x.ok+x.fail,failed:x.fail,...(ms>0?{responseMs:Math.round(ms)}:{})};});
 }
 function diagnostics(now=Date.now()){return [...rows.keys()].map(id=>({id,...get(id,now)}));}
 return {get,observe,asked,order,explain,turn,adopt,snapshot,diagnostics};
}
// One observed native routing state per warm gateway process. Factory remains for isolated tests.
const sharedRuntime=require("./lib/adaptive-credentials").scoped(createRuntime,{observations:true});
/** What the app remembered. Anything malformed is left out; numbers are bounded and only known providers count. */
function readMemory(list,known,now=Date.now()){
 if(!Array.isArray(list)||list.length>32)return [];
 const number=(value,max)=>Number.isFinite(value)&&value>=0?Math.min(value,max):0;
 return list.flatMap(row=>{
  if(!row||typeof row!=="object"||!known.includes(row.provider))return [];
  const aged=value=>Number.isFinite(value)&&value>=0&&value<MEMORY_MS?now-value:0,at=aged(row.age);
  return [{provider:row.provider,ok:Math.floor(number(row.ok,40)),fail:Math.floor(number(row.fail,40)),ms:number(row.ms,600000),
   firstMs:number(row.firstMs,600000)||undefined,refused:row.refused===true,at,asked:aged(row.askedAge),
   until:at&&number(row.wait,3600000)?now+number(row.wait,3600000):0,
   ...(Number.isFinite(row.quality)&&row.quality>0&&row.quality<1?{quality:Math.max(.05,row.quality)}:{})}];
 });
}
module.exports={createRuntime,sharedRuntime,readMemory};
