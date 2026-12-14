"use strict";
/* Native-only observed runtime. No Web quality registry or user text. */
function createRuntime(){
 const rows=new Map(),TTL=30*60*1000;
 let observations=0;
 function get(id,now=Date.now()){const x=rows.get(id);return x&&(now-x.at<TTL||x.until>now)?x:{ok:0,fail:0,ms:0,at:0,until:0};}
 function observe(id,ok,ms,status=0,now=Date.now(),retryAfterSeconds=0){
  observations++;
  const x=get(id,now),decay=x.ok+x.fail>=40?0.5:1;
  const hint=Math.max(0,Math.min(3600000,(Number(retryAfterSeconds)||0)*1000));
  const wait=ok?0:[402,429].includes(status)?Math.max(60000,hint):[400,401,403,404].includes(status)?Math.max(300000,hint):status>=500||[0,408].includes(status)?Math.max(15000,hint):hint;
  rows.set(id,{ok:Math.floor(x.ok*decay)+(ok?1:0),fail:Math.floor(x.fail*decay)+(ok?0:1),ms:ok&&Number.isFinite(ms)?Math.round(x.ms?0.8*x.ms+0.2*ms:ms):x.ms,at:now,until:now+wait,status:ok?200:status});
 }
 // Rank only admitted routes; no vendor-name prior or session affinity.
 // Unknown performance is neutral, not a measured zero. Periodically give
 // unmeasured routes a chance on ordinary requests, not extra inference.
 function order(ids,_effort,now=Date.now(),_preferred="",_task="general",{modelSelection=false}={}){
  const candidates=[...new Set(ids)].filter(id=>get(id,now).until<=now);
  if(!modelSelection)candidates.sort();
  if(!candidates.length)return [];
  const offset=modelSelection?0:((Math.floor(now)%candidates.length)+candidates.length)%candidates.length;
  const tie=new Map(candidates.map((_,i)=>[candidates[(i+offset)%candidates.length],i]));
  const explore=!modelSelection&&observations>0&&observations%8===0;
  const ranked=candidates.map(id=>({id,x:get(id,now)}));
  const score=({x})=>{
   const count=x.ok+x.fail;
   if(!count)return explore?-1:8;
   return 24*x.fail/count+(x.ms>0?Math.min(30,x.ms/500):8);
  };
  return ranked.sort((a,b)=>score(a)-score(b)||a.x.at-b.x.at||tie.get(a.id)-tie.get(b.id)).map(v=>v.id);
 }
 function diagnostics(now=Date.now()){return [...rows.keys()].map(id=>({id,...get(id,now)}));}
 return {get,observe,order,diagnostics};
}
// One observed native routing state per warm gateway process. Factory remains for isolated tests.
const sharedRuntime=require("./lib/adaptive-credentials").scoped(createRuntime);
module.exports={createRuntime,sharedRuntime};
