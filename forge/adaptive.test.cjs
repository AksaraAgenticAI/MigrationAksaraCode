"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {plan,validate}=require("./forge.cjs");
const registry=require("./registry.json");
const {context,hash,git}=require("./adaptive.cjs");
const {snapshot,resume,assess}=require("./checkpoint.cjs");
const {ledger,consolidate,timing,fixtures}=require("./learning.cjs");
const {compare,cases,config}=require("./engineering.cjs");
const docs=["docs/AMBIENT_INTELLIGENCE.md"];
const route=(opts={},paths=docs)=>plan(paths,registry,opts);
test("legacy registry is readable; inconsistent versions and unsafe compiler inputs fail closed",()=>{
  const legacy=structuredClone(registry);legacy.version=1;
  for(const s of legacy.skills)delete s.dependsOn;
  a.deepEqual(validate(legacy),[]);
  a.deepEqual(plan(docs,legacy).skills.map(x=>x.id),["research-product"]);
  for(const change of [
    r=>r.version=1,r=>r.version=3,r=>delete r.skills[0].dependsOn,
    r=>r.skills.push(r.skills[0]),r=>r.skills[1].dependsOn.push("unknown"),
    r=>r.skills[4].dependsOn.push("ui-device"),r=>r.skills[4].dependsOn.push("root-audit"),
    r=>r.skills[1].role="authority",r=>r.skills[2].refs.push(".git/config"),
    r=>r.skills[1].refs.push("../README.md"),r=>r.skills[1].refs.shift(),
    r=>r.skills[4].refs.push(".agents/skills/aksara-visual-refinement/SKILL.md")
  ]){
    const r=structuredClone(registry);change(r);a.ok(validate(r).length);a.throws(()=>plan(docs,r));
  }
  a.ok(validate(registry,p=>!p.endsWith("orchestrator/SKILL.md")).length);
});
test("risk, fallback, owner effort, budget and content reuse are advisory",()=>{
  const p=route({intent:"mechanical",budgetBytes:1,metrics:{reads:2}});
  a.equal(p.reasoning.effort,"Low");a.equal(p.visual,null);a.equal(p.metrics.inputTokens,null);
  a.equal(p.metrics.reads,2);a.equal(p.overBudget,true);a.ok(p.authority.includes("AGENTS.md"));
  a.deepEqual(p.skills.map(s=>s.id),["research-product"]);
  a.equal(route({previous:p.fingerprint,intent:"mechanical"}).reusable,!git("status","--porcelain"));
  a.equal(route({previous:p.fingerprint,intent:"fix"}).reusable,false);
  for(const t of [{risk:"privacy"},{risk:"concurrency"},{audit:true},{risk:"high"}]){
    const x=route({...t,ownerEffort:"Medium"});
    a.ok(x.reasons["root-audit"]);a.equal(x.reasoning.effort,"High");a.equal(x.reasoning.ownerEffort,"Medium");
  }
  a.equal(route({intent:"architecture",audit:true}).reasoning.effort,"Extra High");
  for(const paths of [[],["docs/"],["unknown"]])a.ok(route({},paths).reasons["root-audit"]);
  a.throws(()=>route({metrics:{reads:-1}}));a.throws(()=>route({risk:"unclear"}));
});
test("UI closure, distinct operational skill, provenance and required gate",()=>{
  const p=route({risk:"ui",reference:"approval-42"});
  a.deepEqual(p,route({risk:"ui",reference:"approval-42"}));
  a.ok(p.skills.findIndex(s=>s.id==="validation")<p.skills.findIndex(s=>s.id==="ui-device"));
  a.ok(p.authority.some(x=>x.includes("visual-refinement")));a.equal(p.visual.status,"unverified");
  a.equal(p.visual.approvedReference,"approval-42");a.ok(p.verification.includes("Global UI Compliance Audit"));
  a.equal(new Set(p.sources.map(s=>s.path)).size,p.sources.length);
  a.deepEqual(route({},["forge/CONSTITUTION.md"]).changedContracts,["forge/CONSTITUTION.md"]);
});
test("a change to the product asks for its description to be checked",()=>{
  const asks=p=>route({},[p]).verification.some(x=>x.includes("contracts/aksara-brain.json")&&x.includes("docs/FEATURES.md"));
  for(const p of ["android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt","gateway/netlify/functions/lib/aksara-ilmu.js","contracts/aksara-providers.json"])a.ok(asks(p),p);
  for(const p of [...docs,"forge/analysis.cjs","tests/global-ui-audit.test.cjs"])a.equal(asks(p),false,p);
});
test("skills read current sources, never the archive",()=>{
  for(const s of registry.skills)for(const p of s.refs)a.ok(!p.startsWith("docs/archive/"),s.id+" "+p);
});
test("selected engineering skills are safe fingerprinted references, not authority",()=>{
  const {reader,compile,resolve}=require("./adaptive.cjs");
  const paths=["aksara-ci-evidence","aksara-independent-review","aksara-upstream-adoption"]
    .map(name=>".agents/skills/"+name+"/SKILL.md");
  for(const p of paths){
    const result=route({},[p]);
    a.deepEqual(result.unmatched,[]);
    a.ok(result.skills.some(s=>s.id==="validation"));
    a.ok(result.skills.some(s=>s.id==="research-product"));
    a.equal(result.skills.some(s=>s.id==="runtime-security"),p.includes("upstream-adoption"));
    a.ok(result.relevant.includes(p));
    a.ok(!result.authority.includes(p));
    a.ok(result.changedContracts.includes(p));
    a.ok(result.verification.includes("node --test forge/*.test.cjs"));
    a.ok(result.sources.some(s=>s.path===p&&/^[a-f0-9]{64}$/.test(s.sha256)));
  }
  // No repository write: simulate changed instruction bytes behind the existing reader.
  const files=reader(),selected=paths[0],ordered=compile(registry,files.exists);
  const changed={...files,read:p=>p===selected?Buffer.concat([files.read(p),Buffer.from("\nchanged fixture")]):files.read(p)};
  const result=resolve([selected],registry,{},changed,require("./forge.cjs").safePath,ordered);
  a.notEqual(result.fingerprint,route({},[selected]).fingerprint);
  const ordinary=route();
  a.ok(paths.every(p=>!ordinary.relevant.includes(p)&&!ordinary.authority.includes(p)));
  const unregistered=structuredClone(registry);
  unregistered.routes=unregistered.routes.filter(r=>r.prefix!==selected);
  const unknown=plan([selected],unregistered);
  a.ok(unknown.unmatched.includes(selected));
  a.ok(!unknown.sources.some(s=>s.path===selected));
});
test("source candidates are bounded; stale reports excluded",()=>{
  const commit="abc",p="nested/path/A.kt",q="other/B.kt";
  const reports={graph:{commit,kotlin:{nodes:[p,q],edges:[{from:q,to:p}]}},
    index:{commit,functions:[{id:q+"#3",path:q,spanUtf16:10}],counts:{calls:{noNameCandidate:2}}},
    map:{commit,tests:[{path:"BTest.kt",candidates:[{source:q}]}]}};
  const x=context([p,"unknown"],reports,commit,false);
  a.deepEqual(x.tests,["BTest.kt"]);a.deepEqual(x.unknown,["unknown"]);a.equal(x.symbols.length,1);
  a.equal(x.unresolved.noNameCandidate,2);a.match(context([p],reports,"new",false).unresolved,/stale/);
  a.match(context([p],reports,commit,true).unresolved,/stale/);
});
const task={id:"187",owner:"codex",base:"a".repeat(40),branch:"forge/test",scope:["forge"],allowed:["forge"],dependencies:[],
  findings:[],decisions:[],pending:["review"],blocked:[],deferred:[],next:"review"};
const current={schema:1,task,head:"b".repeat(40),contracts:"digest",tracked:["forge/a"],dirty:false,evidence:[]};
test("resume never erases work; handoffs reject overlap, stale base and dependencies",()=>{
  a.equal(resume(current,current).next,"review");
  for(const edit of [{dirty:true},{head:"new"},{contracts:"new"},{task:{...task,id:"188"}},{task:{...task,branch:"other"}},{evidence:[{reusable:false}]}])
    a.equal(resume({...current,...edit},current).resume,false);
  const peer={...current,task:{...task,owner:"reviewer",scope:["docs"],allowed:["docs"]}};
  a.ok(resume(current,current,[peer]).resume);
  for(const edit of [{base:"c".repeat(40)},{scope:["forge/sub"],allowed:["forge/sub"]},{dependencies:["forge/forge.cjs"]}])
    a.equal(resume(current,current,[{...peer,task:{...peer.task,...edit}}]).resume,false);
  a.throws(()=>snapshot({...task,allowed:["android-native"]}));
  a.throws(()=>snapshot({...task,findings:["raw private logs"]}));
});
test("only comparable verified passing evidence with known inputs is eligible",()=>{
  const head=current.head,manifest={commit:head,reports:[{name:"graph.json"}]};
  const expected={impact:"known",command:"graph",version:"1",environment:"node22-linux",type:"source",level:"E2",
    origin:"branch",artifact:"graph.json",inputs:["a"],config:["b"],tools:["c"]};
  const record={...expected,head,status:"passed",manifestDigest:hash(manifest.reports),digests:{a:hash("a"),b:hash("b"),c:hash("c")}};
  const check=(diff={},want=expected)=>assess({...record,...diff},want,manifest,head,false,{read:p=>p});
  a.ok(check().reusable);a.equal(check().requiredGates,"run");
  for(const diff of [{head:"old"},{origin:"merge-ref"},{type:"device"},{environment:"other"},{digests:{}},{manifestDigest:"stale"},
    ...["failed","skipped","pending"].map(status=>({status}))])a.equal(check(diff).reusable,false);
  for(const diff of [{type:"device",level:"E6"},{impact:"unknown"},{inputs:[]}])a.equal(check(diff,{...expected,...diff}).reusable,false);
});
test("curated lessons reject raw entries, duplicate incidents collapse and negative fixtures are killed",()=>{
  a.equal(consolidate([...ledger,...ledger]).length,5);a.throws(()=>consolidate([{...ledger[0],log:"raw"}]));
  a.throws(()=>timing([{environment:"one",ms:2},{environment:"two",ms:4}],1));
  a.deepEqual(fixtures(p=>require("node:fs").readFileSync(require("node:path").resolve(__dirname,"..",p),"utf8")),
    Object.fromEntries(ledger.map(r=>[r.id,true])));
});
test("offline review rejects gate loss, missing holdout, budget mismatch and absent improvement",()=>{
  const score={details:cases.map(({id})=>({id,status:"passed"}))};
  const aRun={score,results:[],gates:true,unnecessary:1},b={...aRun,unnecessary:0};
  const pairs=Array.from({length:config.samples},()=>({a:aRun,b}));
  a.equal(compare(pairs,true).decision,"owner review required");
  a.equal(compare(pairs,false).decision,"reject");a.equal(compare(pairs.slice(1),true).decision,"reject");
  b.gates=false;a.equal(compare(pairs,true).decision,"reject");b.gates=true;
  b.unnecessary=1;a.equal(compare(pairs,true).decision,"reject");b.unnecessary=0;
  b.score=structuredClone(score);b.score.details.find(x=>x.id==="workflow").status="missing";
  a.equal(compare(pairs,true).decision,"reject");
});
test("reject file and ancestor symlinks before loading references",t=>{
  const fs=require("node:fs"),{regularFile}=require("./adaptive.cjs");
  const dir=fs.mkdtempSync(require("node:path").join(require("node:os").tmpdir(),"forge-ref-"));
  t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  fs.mkdirSync(dir+"/real");fs.writeFileSync(dir+"/real/file","fixture");
  fs.symlinkSync(dir+"/real",dir+"/alias","dir");
  fs.symlinkSync(dir+"/real/file",dir+"/link");
  a.equal(regularFile(dir+"/alias/file"),false);a.equal(regularFile(dir+"/link"),false);
});
