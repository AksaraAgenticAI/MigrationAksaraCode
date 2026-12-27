"use strict";
/* Native-only observed runtime. No Web quality registry or user text. */
function createRuntime(){
 const rows=new Map(),profiles=new Map(),TTL=30*60*1000;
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
 let observations=0, selections=0;
 function get(id,now=Date.now()){const x=rows.get(id);return x&&(now-x.at<TTL||x.until>now)?x:{ok:0,fail:0,ms:0,at:0,until:0};}
 function observe(id,ok,ms,status=0,now=Date.now(),retryAfterSeconds=0,meta){
  observations++;
  const x=get(id,now),decay=x.ok+x.fail>=40?0.5:1;
  const hint=Math.max(0,Math.min(3600000,(Number(retryAfterSeconds)||0)*1000));
  // One 400 is usually one person's oversized or unsupported question, and this memory is shared by everybody the
  // instance serves. Only a provider that says it twice in a row, with no answer in between, is set aside for longer.
  const refused=status===400&&!ok;
  const wait=ok?0:refused&&!x.refused?Math.max(15000,hint):[402,429].includes(status)?Math.max(60000,hint):[400,401,403,404].includes(status)?Math.max(300000,hint):status>=500||[0,408].includes(status)?Math.max(15000,hint):hint;
  rows.set(id,{refused,ok:Math.floor(x.ok*decay)+(ok?1:0),fail:Math.floor(x.fail*decay)+(ok?0:1),ms:ok&&Number.isFinite(ms)?Math.round(x.ms?0.8*x.ms+0.2*ms:ms):x.ms,firstMs:ok&&Number.isFinite(meta?.firstTokenMs)&&meta.firstTokenMs>=0?Math.round(x.firstMs?0.8*x.firstMs+0.2*meta.firstTokenMs:meta.firstTokenMs):x.firstMs,at:now,until:ok?0:now+wait,status:ok?200:status});
  if(meta)observeProfile(id,ok,ms,now,meta);
 }
 // Rank only admitted routes; no vendor-name prior or session affinity.
 // Unknown performance is neutral, not a measured zero. Periodically give
 // unmeasured routes a chance on ordinary requests, not extra inference.
 function order(ids,effort,now=Date.now(),_preferred="",task="general",{modelSelection=false}={}){
  const candidates=[...new Set(ids)].filter(id=>get(id,now).until<=now);
  candidates.sort();
  if(!candidates.length)return [];
  const offset=((Math.floor(now)%candidates.length)+candidates.length)%candidates.length;
  const tie=new Map(candidates.map((_,i)=>[candidates[(i+offset)%candidates.length],i]));
  // Count actual routing decisions, not only completed inferences. Otherwise a
  // warm function with one successful provider can starve every unused route.
  // Model ordering is a separate decision and must not consume exploration.
  const explore=observations>0&&observations%8===0||!modelSelection&&++selections%8===0;
  const ranked=candidates.map(id=>({id,x:get(id,now),p:profile(id,effort,task,now)}));
  const observedScore=x=>24*x.fail/(x.ok+x.fail)+((x.firstMs??x.ms)>0?Math.min(30,(x.firstMs??x.ms)/500):8);
  const score=({x,p})=>{
   const count=x.ok+x.fail;
   if(!count)return explore?-1:8;
   const global=observedScore(x);
   if(!p||!p.ok&&!p.fail)return global;
   const n=p.ok+p.fail,weight=Math.min(.8,n/(n+2));
   // Reasoning telemetry is diagnostic only; it is not evidence of answer quality.
   return (1-weight)*global+weight*observedScore(p);
  };
  return ranked.sort((a,b)=>score(a)-score(b)||a.x.at-b.x.at||tie.get(a.id)-tie.get(b.id)).map(v=>v.id);
 }
 // What an order was based on, for the owner's inspector: public provider names and numbers only.
 function explain(ids,effort,task="general",now=Date.now()){
  return ids.slice(0,6).map(id=>{const x=get(id,now),p=profile(id,effort,task,now),ms=p?.firstMs||p?.ms||x.firstMs||x.ms;
   return {provider:id,tries:x.ok+x.fail,failed:x.fail,...(ms>0?{responseMs:Math.round(ms)}:{})};});
 }
 function diagnostics(now=Date.now()){return [...rows.keys()].map(id=>({id,...get(id,now)}));}
 return {get,observe,order,explain,diagnostics};
}
// One observed native routing state per warm gateway process. Factory remains for isolated tests.
const sharedRuntime=require("./lib/adaptive-credentials").scoped(createRuntime,{observations:true});
module.exports={createRuntime,sharedRuntime};
