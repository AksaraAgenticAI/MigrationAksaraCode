"use strict";
// Exhaustively explore a finite abstract durable-task protocol. No production
// code is executed here; conformance must be checked separately.
const initial=()=>({epoch:0,owner:0,phase:"queued",cancelled:false,approved:false,revoked:false,finals:0,unsafe:false});
const events=["approve","revoke","claim","cancel","crash","recover","finish-1","finish-2"];
function transition(s,e,mutant="none"){
  const next={...s};
  switch(e){
    case "approve":
      if(!s.revoked&&!s.cancelled&&s.phase==="queued")next.approved=true;
      break;
    case "revoke":
      next.revoked=true;next.approved=false;
      if(s.phase==="running"){next.phase="queued";next.owner=0;}
      break;
    case "claim":
      if(s.phase==="queued"&&s.epoch<2&&s.approved&&!s.revoked&&!s.cancelled){
        next.epoch++;next.owner=next.epoch;next.phase="running";
      }
      break;
    case "cancel":
      if(s.phase!=="done"){next.cancelled=true;next.phase="cancelled";next.owner=0;}
      break;
    case "crash":
      if(s.phase==="running"){next.phase="interrupted";next.owner=0;}
      break;
    case "recover":
      if(s.phase==="interrupted"&&!s.cancelled)next.phase="queued";
      break;
    case "finish-1":case "finish-2":{
      const id=Number(e.slice(-1));
      const allowed=s.phase==="running"&&s.owner===id&&s.approved&&!s.revoked&&!s.cancelled;
      const accepted=allowed||(mutant==="stale-owner"&&s.phase==="running")||
        (mutant==="after-cancel"&&s.phase==="cancelled"&&s.epoch>0)||
        (mutant==="duplicate-final"&&s.phase==="done");
      if(accepted){next.unsafe=s.unsafe||!allowed;next.phase="done";next.owner=0;next.finals++;}
      break;
    }
    default:throw Error("unknown event");
  }
  return next;
}
function invariant(s){
  if(s.finals>1)return "at-most-once-finalization";
  if(s.unsafe)return "authorized-current-owner-only";
  if(s.cancelled&&s.phase==="done")return "cancelled-task-never-finalizes";
  if((s.phase==="running")!==(s.owner!==0))return "owner-phase-consistency";
  if(s.owner>s.epoch)return "owner-generation";
  if((s.phase==="done")!==(s.finals===1))return "durable-final-state-consistency";
  return null;
}
function check(mutant="none"){
  if(!["none","stale-owner","after-cancel","duplicate-final"].includes(mutant))throw Error("unknown mutant");
  const start=initial(),queue=[{s:start,trace:[]}],seen=new Set([JSON.stringify(start)]);
  let transitions=0,maxTrace=0;
  for(let i=0;i<queue.length;i++){
    const {s,trace}=queue[i];maxTrace=Math.max(maxTrace,trace.length);
    const broken=invariant(s);
    if(broken)return {passed:false,mutant,states:seen.size,transitions,invariant:broken,counterexample:trace};
    for(const e of events){
      const next=transition(s,e,mutant),key=JSON.stringify(next);transitions++;
      if(!seen.has(key)){seen.add(key);queue.push({s:next,trace:[...trace,e]});}
    }
    if(queue.length>10000)throw Error("state bound exceeded");
  }
  return {passed:true,mutant,states:seen.size,transitions,maxTrace,exhaustiveWithinModel:true,
    limitations:["Two owner generations and one task; atomic abstract events, not actual storage transactions.",
    "Safety only; no liveness/fairness, multi-task scheduling, or Android process-death proof."]};
}
if(require.main===module){
  const result=check(),mutants=["stale-owner","after-cancel","duplicate-final"].map(check);
  const commit=require("node:child_process").execFileSync("git",["rev-parse","HEAD"],{cwd:require("node:path").resolve(__dirname,".."),encoding:"utf8"}).trim();
  console.log(JSON.stringify({commit,...result,mutants},null,2));
  if(!result.passed||mutants.some(x=>x.passed))process.exitCode=1;
}
module.exports={initial,transition,invariant,check};
