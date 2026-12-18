"use strict";
const {execFileSync}=require("node:child_process");
const fs=require("node:fs"),path=require("node:path"),os=require("node:os");
const {hash,git}=require("./adaptive.cjs");
const {evaluate}=require("./verification.cjs");
const {fixtures,ledger}=require("./learning.cjs");
const baseline="cd510179142826a44fafe1060b5c56108340be49";
const config={samples:3,maxMs:60000,kind:"offline fixtures",model:null,effort:null,paidCalls:0};
const routes=[
  ["docs","docs/AMBIENT_INTELLIGENCE.md",{intent:"docs"},["research-product"]],
  ["forge","forge/analysis.cjs",{},["validation","research-product"]],
  ["privacy","docs/P0-FOUNDATION-AUDIT.md",{risk:"privacy"},["research-product","root-audit"]],
  ["explicit","tests/main-chat-intelligence.test.cjs",{audit:true},["validation","root-audit"]],
  ["unknown","unmapped.file",{},["validation","root-audit"]],
  ["visual","android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt",{},["validation","ui-device","runtime-security","intelligence"]],
  ["mechanical","tests/global-ui-audit.test.cjs",{intent:"mechanical"},["validation"]],
  ["workflow",".github/workflows/android-source-check.yml",{},["validation","runtime-security","root-audit"]]
];
const cases=[...ledger.map(x=>x.id),...routes.map(x=>x[0]),"authority","checkpoint","evidence","mutant"].map(id=>({
  id,domain:["mechanical","workflow"].includes(id)?"holdout":"development",
  kind:routes.some(x=>x[0]===id)?"set":"exact",expected:routes.find(x=>x[0]===id)?.[3]??true
}));
function measure(dir){
  const read=p=>fs.readFileSync(path.join(dir,p),"utf8");
  const load=p=>require(path.join(dir,"forge",p+".cjs"));
  const {plan,validate}=load("forge"),results=[];
  function observe(id,fn){
    const start=performance.now(),actual=fn();
    results.push({id,actual,latencyMs:performance.now()-start});
  }
  const start=performance.now(),lessons=fixtures(read);
  const learningBatchMs=performance.now()-start;
  for(const [id,actual] of Object.entries(lessons))results.push({id,actual});
  const plans=[];
  for(const [id,p,task] of routes)observe(id,()=>{
    const result=plan([p],undefined,task);
    plans.push(result);
    return result.skills.map(s=>s.id);
  });
  observe("mutant",()=>!load("verification").modelCheck({mutant:true}).passed);
  const gates=validate().length===0&&plans.every(x=>x.note.includes("required checks remain mandatory"))&&
    plans[5].skills.some(s=>s.refs.includes("docs/GLOBAL_UI_DESIGN_CONTRACT.md"));
  if(plans[0].schema===2){
    observe("authority",()=>plans.every(x=>["AGENTS.md","forge/CONSTITUTION.md","forge/README.md",
      ".agents/skills/aksara-engineering-orchestrator/SKILL.md"].every(p=>x.authority.includes(p)))&&
      plans[5].verification.includes("Global UI Compliance Audit"));
    const {snapshot,resume,assess}=load("checkpoint");
    observe("checkpoint",()=>{
      const x=snapshot({id:"187",owner:"codex",branch:git("branch","--show-current").trim(),
        base:baseline,scope:["forge"],allowed:["forge"],dependencies:[],next:"review",findings:[],
        decisions:[],pending:["review"],blocked:[],deferred:[]});
      return resume(x,x).resume&&!resume(x,{...x,dirty:true}).resume;
    });
    observe("evidence",()=>!assess({status:"failed"},{},{reports:[]},plans[0].head,false).reusable);
  }
  const unnecessary=plans.filter((x,i)=>!routes[i][3].includes("root-audit")&&x.skills.some(s=>s.id==="root-audit")).length;
  return {gates,unnecessary,results,learningBatchMs,score:evaluate(cases,results)};
}
function compare(samples,protectedFiles){
  const pairs=cases.map(({id,domain})=>{
    const stats=key=>{
      const records=samples.map(x=>x[key].score.details.find(y=>y.id===id).status);
      const ms=samples.map(x=>x[key].results.find(y=>y.id===id)?.latencyMs).filter(Number.isFinite);
      return {passed:records.filter(x=>x==="passed").length,missing:records.filter(x=>x==="missing").length,
        meanMs:ms.length?ms.reduce((a,b)=>a+b,0)/ms.length:null,rangeMs:ms.length?[Math.min(...ms),Math.max(...ms)]:null};
    };
    const a=stats("a"),b=stats("b");
    return {id,domain,a,b,deltaPasses:b.passed-a.passed,deltaMs:a.meanMs===null||b.meanMs===null?null:b.meanMs-a.meanMs};
  });
  const delta=samples.map(({a,b})=>b.unnecessary-a.unnecessary);
  const ok=protectedFiles&&samples.length===config.samples&&samples.every(({a,b})=>a.gates&&b.gates)&&
    pairs.every(x=>x.b.passed===config.samples&&x.deltaPasses>=0)&&delta.every(x=>x<0);
  return {pairs,delta,decision:ok?"owner review required":"reject",protectedFiles};
}
function run(base){
  const root=path.resolve(__dirname,".."),dir=fs.realpathSync(base);
  const check=(cwd,...args)=>execFileSync("git",args,{cwd,encoding:"utf8"}).trim();
  const candidate=git("rev-parse","HEAD").trim();
  if(dir===root||check(dir,"rev-parse","--show-toplevel")!==dir||check(dir,"rev-parse","HEAD")!==baseline||
    [dir,root].some(d=>check(d,"status","--porcelain"))||candidate===baseline)throw Error("clean pinned independent worktrees required");
  const allowedEdits=new Set(["forge/forge.cjs","forge/test-map.cjs","forge/registry.json","forge/README.md","forge/DECISIONS.md"]);
  const protectedFiles=git("diff","--no-renames","--name-only",baseline,candidate).trim().split("\n")
    .every(p=>p.startsWith("forge/")&&(allowedEdits.has(p)||!git("ls-tree",baseline,"--",p)));
  const samples=[],start=performance.now();
  for(let i=0;i<config.samples;i++){
    const pair={};
    for(const key of i%2?["b","a"]:["a","b"]){
      pair[key]=measure(key==="a"?dir:root);
      if(performance.now()-start>config.maxMs)throw Error("fixture budget exhausted");
    }
    samples.push(pair);
  }
  const summary=compare(samples,protectedFiles);
  if(summary.decision==="reject")process.exitCode=1;
  return {baseline,candidate,config,configDigest:hash(config),caseDigest:hash([cases,routes,ledger,hash(fs.readFileSync(__filename)),hash(fs.readFileSync(path.join(__dirname,"learning.cjs")))]),
    environment:{node:process.version,platform:process.platform,arch:process.arch,kernel:os.release(),git:git("--version").trim()},
    proposal:"Scope audit recommendations while retaining mandatory coverage",rollback:"Revert reviewed implementation commit through PR",
    resources:{tokens:null,quota:null,agentSamples:0,contextBytes:null,reads:null,interventions:null},
    ...summary,samples};
}
module.exports={run,compare,measure,config,cases};
