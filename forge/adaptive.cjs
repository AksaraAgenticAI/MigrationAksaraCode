"use strict";
const fs=require("node:fs"), path=require("node:path");
const {createHash}=require("node:crypto");
const root=path.resolve(__dirname,"..");
const git=(...args)=>require("node:child_process").execFileSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:64*1024*1024});
const hash=value=>createHash("sha256").update(Buffer.isBuffer(value)?value:JSON.stringify(value)).digest("hex");
const visual=".agents/skills/aksara-visual-refinement/SKILL.md";
const engineeringSkillPaths=[
  ".agents/skills/aksara-ci-evidence/SKILL.md",
  ".agents/skills/aksara-independent-review/SKILL.md",
  ".agents/skills/aksara-upstream-adoption/SKILL.md"
];
const mandatory=["AGENTS.md","forge/CONSTITUTION.md","forge/README.md",
  ".agents/skills/aksara-engineering-orchestrator/SKILL.md","forge/EVIDENCE.md","forge/EVALUATION.md","forge/CLOSURE.md"];
const uiContract="docs/GLOBAL_UI_DESIGN_CONTRACT.md";
// What Aksara tells people about itself lives apart from the code it describes, so a plan names it.
const described=/^(android-native\/app\/src\/(main|cortex)\/java\/|gateway\/(netlify|entrypoints)\/|contracts\/)/;
const productKnowledge="Product knowledge: compare contracts/aksara-brain.json and docs/FEATURES.md with the change, then run node --test tests/aksara-knowledge-sync.test.cjs";
function regularFile(file){
  try{return fs.realpathSync(file)===file&&fs.lstatSync(file).isFile();}catch{return false;}
}
function reader(){
  const tracked=new Set(git("ls-files","--stage","-z").split("\0")
    .filter(line=>/^100(644|755) [a-f0-9]+ 0\t/.test(line)).map(line=>line.slice(line.indexOf("\t")+1)));
  function exists(p){
    if(!tracked.has(p))return false;
    return regularFile(path.join(root,p));
  }
  function read(p){
    if(!exists(p))throw Error("unsafe or missing tracked reference: "+p);
    return fs.readFileSync(path.join(root,p));
  }
  return {exists,read};
}
function fields(o,allowed){
  if(!o||typeof o!=="object"||Array.isArray(o)||Object.keys(o).some(k=>!allowed.includes(k)))
    throw Error("unknown or conflicting metadata; review fields: "+allowed.join(", "));
}
function compile(r,exists){
  fields(r,["version","skills","routes"]);
  if(r.skills.length>64||r.routes.length>512)throw Error("registry exceeds bounds");
  for(const p of [...mandatory,visual,uiContract])if(!exists(p))throw Error("missing authority: "+p);
  for(const route of r.routes){
    fields(route,["prefix","skills"]);
    if(route.prefix.length>512||new Set(route.skills).size!==route.skills.length)throw Error("invalid route metadata");
  }
  const byId=new Map(),ordered=[],active=new Set(),done=new Set();
  for(const s of r.skills){
    fields(s,["id","path","refs","domains",...(r.version===2?["dependsOn"]:[])]);
    if(!/^[a-z][a-z0-9-]{0,63}$/.test(s.id)||s.path!=="forge/skills/"+s.id+"/SKILL.md"||
       s.refs.length>128||s.path.length>256||s.refs.some(p=>p.length>512)||s.domains.length>128||s.refs.some(p=>p.startsWith(".agents/"))||
       (r.version===2&&(!Array.isArray(s.dependsOn)||new Set(s.dependsOn).size!==s.dependsOn.length)))
      throw Error("invalid skill schema: "+s.id);
    byId.set(s.id,s);
  }
  function visit(id){
    if(done.has(id))return;
    if(active.has(id))throw Error("dependency cycle: "+id);
    const skill=byId.get(id);
    if(!skill)throw Error("unknown dependency: "+id);
    active.add(id);
    for(const dep of skill.dependsOn||[]){
      if(dep==="root-audit")throw Error("conflicting unconditional audit dependency");
      visit(dep);
    }
    active.delete(id);done.add(id);ordered.push(skill);
  }
  for(const id of ["validation","root-audit","ui-device"])visit(id);
  for(const id of byId.keys())visit(id);
  if(!byId.get("ui-device").refs.includes(uiContract))throw Error("missing UI contract");
  return ordered;
}
function context(paths,reports,head,dirty){
  if(!reports)return {status:"absent",unresolved:"No reports supplied"};
  const {graph,index,map}=reports;
  if(!graph||!index||!map||[graph,index,map].some(x=>x.commit!==head)||dirty)
    return {status:"stale",unresolved:"Incomplete or stale reports; refresh against clean HEAD"};
  const {affected,unknown}=require("./analysis.cjs").impact(graph.kotlin,paths);
  const scope=[...new Set([...paths,...affected.map(x=>x.path)])];
  const tests=require("./test-map.cjs").candidates(map,scope);
  const selected=new Set(scope);
  const symbols=index.functions.filter(x=>selected.has(x.path)).map(({id,spanUtf16})=>({id,spanUtf16}));
  return {status:"candidate",unknown,affected:affected.slice(0,30),symbols:symbols.slice(0,30),tests:tests.slice(0,30).map(t=>t.path),
    totals:[affected.length,symbols.length,tests.length],unresolved:index.counts.calls};
}
function resolve(paths,r,task,files,safePath,ordered){
  fields(task,["risk","intent","audit","reports","previous","ownerEffort","reference","metrics","budgetBytes"]);
  if(task.reference!=null&&(typeof task.reference!=="string"||!/^[a-zA-Z0-9_.-]{1,80}$/.test(task.reference))||
    task.ownerEffort!=null&&!["Low","Medium","High","Extra High"].includes(task.ownerEffort)||
    task.budgetBytes!=null&&(!Number.isSafeInteger(task.budgetBytes)||task.budgetBytes<0))throw Error("invalid task metadata");
  const {risk="ordinary",intent="edit",audit=false}=task;
  if(!["ordinary","high","privacy","concurrency","security","ui"].includes(risk)||
     !["edit","docs","mechanical","fix","architecture","ui"].includes(intent)||typeof audit!=="boolean"||
     !Array.isArray(paths))throw Error("invalid task envelope");
  const head=git("rev-parse","HEAD").trim();
  const reasons=new Map(),unmatched=[];
  function add(id,reason){
    if(!reasons.has(id))reasons.set(id,new Set());
    reasons.get(id).add(reason);
  }
  for(const p of paths){
    if(typeof p!=="string"||!safePath(p.replace(/\/$/,"")))throw Error("invalid repository path");
    const matches=r.routes.filter(x=>x.prefix.endsWith("/")?p.startsWith(x.prefix):p===x.prefix);
    if(!matches.length||p.endsWith("/")||!files.exists(p))unmatched.push(p);
    for(const m of matches)for(const id of m.skills)if(id!=="root-audit")add(id,m.prefix);
    if(p===visual||p===uiContract||/^android-native\/app\/src\/[^/]+\/res\//.test(p))add("ui-device",p);
  }
  const replica=paths.some(p=>p.startsWith("forge/replica/")||p==="forge/replica.test.cjs"||/^\.agents\/skills\/replica-[a-z-]+\/SKILL\.md$/.test(p));
  const uncertain=!paths.length||!!unmatched.length;
  const critical=(paths.some(p=>p.startsWith("gateway/"))&&paths.some(p=>p.startsWith("android-native/")))||["high","privacy","security","concurrency"].includes(risk)||intent==="architecture"||
    paths.some(p=>mandatory.includes(p)||p===visual||p.startsWith(".github/workflows/")||p.startsWith("contracts/"));
  if(uncertain)add("validation","resolve unknown scope first");
  if(uncertain||critical||audit)add("root-audit",audit?"explicit authorization":critical?"critical scope or risk":"conditional fallback after scope inspection");
  if(intent==="ui"||risk==="ui")add("ui-device","visual task");
  for(const skill of [...ordered].reverse())if(reasons.has(skill.id))
    for(const dep of skill.dependsOn||[])add(dep,"dependency of "+skill.id);
  const ui=reasons.has("ui-device"),skills=ordered.filter(s=>reasons.has(s.id));
  const authority=[...mandatory,...(ui?[uiContract,visual]:[])];
  // Explicit Replica workflow inputs are references, never mandatory authority.
  // Fingerprint the selected skill and guide so a changed instruction invalidates
  // a checkpoint even when the underlying Forge domain route is unchanged.
  const replicaRefs=replica?["forge/replica/README.md",
    ...paths.filter(p=>/^\.agents\/skills\/replica-[a-z-]+\/SKILL\.md$/.test(p)&&
      !unmatched.includes(p))].filter(p=>files.exists(p)):[];
  // These owner-approved operational skills are explicit opt-in references too.
  // Never infer authority from arbitrary .agents files or load an unmatched path.
  const engineeringRefs=paths.filter(p=>engineeringSkillPaths.includes(p)&&!unmatched.includes(p));
  const relevant=[...new Set([...skills.map(s=>s.path),...skills.flatMap(s=>s.refs),...replicaRefs,...engineeringRefs])].filter(p=>!authority.includes(p));
  const sources=[...authority,...relevant].map(p=>{
    const bytes=files.read(p);
    return {path:p,sha256:hash(bytes),bytes:bytes.length};
  });
  const dirty=!!git("status","--porcelain");
  const evidence=context(paths,task.reports,head,dirty);
  const fingerprint=hash([head,r,paths,intent,risk,audit,sources,evidence,task.reference]);
  const metrics={},keys=["inputTokens","outputTokens","reads","repeatedChecks","interventions","contextBytes","calls","commits"];
  fields(task.metrics??{},keys);
  for(const key of keys){
    const n=task.metrics?.[key]??null;
    if(n!==null&&(!Number.isSafeInteger(n)||n<0))throw Error("invalid measurement");
    metrics[key]=n;
  }
  const plannedBytes=sources.reduce((sum,x)=>sum+x.bytes,0);
  const effort=intent==="architecture"&&audit?"Extra High":uncertain||critical||audit?"High":
    !ui&&["docs","mechanical"].includes(intent)?"Low":"Medium";
  return {schema:2,head,dirty,paths,unmatched,skills,uncertain,intent,risk,audit,
    reasons:Object.fromEntries([...reasons].map(([id,why])=>[id,[...why]])),
    authority,relevant,sources,fingerprint,reusable:!uncertain&&task.previous===fingerprint&&!dirty&&evidence.status!=="stale",
    changedContracts:paths.filter(p=>authority.includes(p)||p.startsWith("contracts/")||relevant.includes(p)),
    evidence,optional:ordered.filter(s=>!reasons.has(s.id)).map(s=>({path:s.path,trigger:s.id==="root-audit"?"approval or systemic risk":s.domains})),
    reasoning:{effort,ownerEffort:task.ownerEffort??null,why:[intent,risk,uncertain?"resolve scope":critical?"critical dependency":"bounded scope"],
      escalate:"Unresolved dependencies, repeated failures or new risk",reduce:"After resolving uncertainty; respect owner settings"},
    visual:ui?{approvedReference:task.reference??null,review:["source","compile","render","physical device"],status:"unverified"}:null,
    verification:["All mandatory CI and affected tests",...(replica||engineeringRefs.length||paths.some(p=>p.startsWith("forge/"))?["node forge/forge.cjs validate","node --test forge/*.test.cjs"]:[]),
      ...(replica?["python3 -B -m unittest discover -s forge/replica/tests","Review forge/replica/README.md and licence provenance"]:[]),
      ...(paths.some(p=>described.test(p))?[productKnowledge]:[]),
      ...(paths.some(p=>p.endsWith(".md"))?["node --test tests/documentation.test.cjs"]:[]),
      ...(ui?["Global UI Compliance Audit","Manual UI evidence and founder review"]:[])],
    metrics,plannedBytes,overBudget:task.budgetBytes!=null&&plannedBytes>task.budgetBytes,
    note:"Recommendations only; required checks remain mandatory. Inspect unknown scope before deep audit. Lexical candidates cannot prove dispatch, coverage or runtime."};
}
module.exports={regularFile,context,reader,compile,resolve,git,hash,fields};
