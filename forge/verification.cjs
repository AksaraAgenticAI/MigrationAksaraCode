"use strict";
const fs=require("node:fs");
function countPatterns(a){
  if(!Array.isArray(a.uiPatternCandidates))throw Error("audit report missing UI candidates");
  const m=new Map();
  for(const x of a.uiPatternCandidates){
    if(typeof x.path!=="string"||typeof x.rule!=="string")throw Error("invalid candidate");
    const k=JSON.stringify([x.path,x.rule]);m.set(k,(m.get(k)||0)+1);
  }
  return m;
}
function compare(before,after){
  if(!before.commit||!after.commit)throw Error("commit required on both reports");
  const a=countPatterns(before),b=countPatterns(after),changes=[];
  for(const k of new Set([...a.keys(),...b.keys()])){
    const prior=a.get(k)||0,current=b.get(k)||0;
    if(prior!==current){const [path,rule]=JSON.parse(k);changes.push({path,rule,prior,current,delta:current-prior});}
  }
  changes.sort((x,y)=>x.path.localeCompare(y.path)||x.rule.localeCompare(y.rule));
  const metrics={};
  for(const key of ["trackedBlobs","sourceBlobs"])if(Number.isFinite(before[key])&&Number.isFinite(after[key]))metrics[key]={prior:before[key],current:after[key],delta:after[key]-before[key]};
  return {before:before.commit,after:after.commit,metrics,changes,limitations:["Path/rule counts are candidates; moves and substitutions may conceal individual changes.","Reports must use compatible scanner versions. This is not the mandatory changed-source UI gate."]};
}
function uniqueMap(items,label){
  if(!Array.isArray(items))throw Error(label+" must be an array");
  const map=new Map();
  for(const x of items){if(!x||typeof x.id!=="string"||!x.id||map.has(x.id))throw Error("invalid/duplicate "+label+" id");map.set(x.id,x);}
  return map;
}
function evaluate(cases,results){
  const a=uniqueMap(cases,"case"),b=uniqueMap(results,"result"),groups=new Map(),details=[];
  if(!a.size)throw Error("empty evaluation dataset");
  for(const id of b.keys())if(!a.has(id))throw Error("unknown result id: "+id);
  for(const [id,c] of a){
    if(typeof c.domain!=="string"||!c.domain||!["exact","set","ordered"].includes(c.kind)||!Object.hasOwn(c,"expected"))throw Error("invalid case: "+id);
    const x=b.get(id),g=groups.get(c.domain)||{total:0,observed:0,passed:0,failed:0,missing:0,latencies:[]};g.total++;
    let status="missing";
    if(x){
      if(!Object.hasOwn(x,"actual"))throw Error("missing actual for "+id);
      if(x.latencyMs!==undefined&&(!Number.isFinite(x.latencyMs)||x.latencyMs<0))throw Error("invalid latency");
      let equal;
      if(c.kind==="exact"){
        if(!["string","number","boolean"].includes(typeof c.expected)&&c.expected!==null)throw Error("exact expected must be primitive");
        equal=Object.is(c.expected,x.actual);
      }else{
        if(!Array.isArray(c.expected)||!c.expected.every(v=>typeof v==="string"))throw Error("expected string array");
        equal=Array.isArray(x.actual)&&x.actual.every(v=>typeof v==="string");
        if(equal){
          const normalize=v=>c.kind==="set"?[...new Set(v)].sort():v;
          equal=JSON.stringify(normalize(c.expected))===JSON.stringify(normalize(x.actual));
        }
      }
      status=equal?"passed":"failed";g.observed++;g[status]++;
      if(x.latencyMs!==undefined)g.latencies.push(x.latencyMs);
    }else g.missing++;
    groups.set(c.domain,g);details.push({id,domain:c.domain,status});
  }
  const domains=Object.fromEntries([...groups].map(([k,g])=>{
    const {latencies,...counts}=g;latencies.sort((a,b)=>a-b);
    return [k,{...counts,passRate:counts.passed/counts.total,coverage:counts.observed/counts.total,p95LatencyMs:latencies.length?latencies[Math.ceil(latencies.length*.95)-1]:null,latencySamples:latencies.length}];
  }));
  return {domains,details,complete:[...groups.values()].every(g=>g.missing===0),limitations:["Deterministic fixture scoring only; not a general reasoning or factuality judge.","Results require trusted, version-bound execution outside this scorer. Missing cases count against pass rate. No raw prompts or answers in output."]};
}
// Bounded finite-state reference model, NOT the implementation or a proof of it.
// A permission/revocation model tests the specified safety property and
// queue ownership model tests at-most-once finalization across cancellation.
function transition(s,event,mutant){
  switch(event){
    case "approve": return s.revoked?s:{...s,approved:true};
    case "revoke": return {...s,approved:false,revoked:true};
    case "execute": return s.finalized||s.cancelled||(!mutant&&(!s.approved||s.revoked))?s:{...s,executed:true,unauthorized:s.unauthorized||!s.approved||s.revoked};
    case "cancel": return {...s,cancelled:true};
    case "finish": return s.executed&&!s.cancelled&&!s.finalized?{...s,finalized:true,finals:s.finals+1}:s;
    default:throw Error("unknown event");
  }
}
function modelCheck({depth=7,mutant=false}={}){
  if(!Number.isInteger(depth)||depth<1||depth>12)throw Error("depth out of bounds");
  const initial={approved:false,revoked:false,cancelled:false,executed:false,unauthorized:false,finalized:false,finals:0};
  const events=["approve","revoke","execute","cancel","finish"],queue=[{s:initial,trace:[]}],seen=new Set([JSON.stringify(initial)]);let transitions=0;
  for(let i=0;i<queue.length;i++){
    const {s,trace}=queue[i];
    if(s.unauthorized||s.finals>1)return {passed:false,states:seen.size,transitions,counterexample:trace,depth};
    if(trace.length>=depth)continue;
    for(const event of events){const next=transition(s,event,mutant),key=JSON.stringify(next);transitions++;if(!seen.has(key)){seen.add(key);queue.push({s:next,trace:[...trace,event]});}}
  }
  return {passed:true,states:seen.size,transitions,depth,limitations:["Bounded reference-model verification only; Kotlin runtime conformance is not established.","No concurrency, process death or asynchronous revocation timing in this model."]};
}
function run(command,args){
  const read=p=>JSON.parse(fs.readFileSync(p,"utf8"));
  if(command==="compare"&&args.length===2)return compare(read(args[0]),read(args[1]));
  if(command==="evaluate"&&args.length===2)return evaluate(read(args[0]),read(args[1]));
  if(command==="model-check"&&!args.length)return modelCheck();
  throw Error("invalid verification arguments");
}
module.exports={compare,evaluate,modelCheck,run};
