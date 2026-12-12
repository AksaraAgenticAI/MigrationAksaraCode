"use strict";
/* Native-only observed runtime. No Web quality registry or user text. */
const Mesh=require("./aksara-adaptive-mesh");
function createRuntime(){
 const rows=new Map(),TTL=30*60*1000;
 function get(id,now=Date.now()){const x=rows.get(id);return x&&(now-x.at<TTL||x.until>now)?x:{ok:0,fail:0,ms:0,at:0,until:0};}
 function observe(id,ok,ms,status=0,now=Date.now(),retryAfterSeconds=0){
  const x=get(id,now),decay=x.ok+x.fail>=40?0.5:1;
  const hint=Math.max(0,Math.min(3600000,(Number(retryAfterSeconds)||0)*1000));
  const wait=ok?0:[402,429].includes(status)?Math.max(60000,hint):[400,401,403,404].includes(status)?Math.max(300000,hint):status>=500||[0,408].includes(status)?Math.max(15000,hint):hint;
  rows.set(id,{ok:Math.floor(x.ok*decay)+(ok?1:0),fail:Math.floor(x.fail*decay)+(ok?0:1),ms:ok&&Number.isFinite(ms)?Math.round(x.ms?0.8*x.ms+0.2*ms:ms):x.ms,at:now,until:now+wait,status:ok?200:status});
 }
 function order(ids,effort,now=Date.now(),preferred="",task="general"){
  return ids.filter(id=>get(id,now).until<=now).map((id,i)=>({id,i,x:get(id,now)})).sort((a,b)=>{
   const score=v=>Mesh.prior(v.id,effort,task)-(v.id===preferred?3:0)+(v.x.ok+v.x.fail>0?(v.x.fail/(v.x.ok+v.x.fail))*24+(v.x.ms?Math.min(30,v.x.ms/500):0):0);
   return score(a)-score(b);
  }).map(v=>v.id);
 }
 function diagnostics(now=Date.now()){return [...rows.keys()].map(id=>({id,...get(id,now)}));}
 return {get,observe,order,diagnostics};
}
// One observed native routing state per warm gateway process. Factory remains for isolated tests.
const sharedRuntime=require("./lib/adaptive-credentials").scoped(createRuntime);
module.exports={createRuntime,sharedRuntime};
