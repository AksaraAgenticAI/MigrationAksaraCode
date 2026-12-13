"use strict";
const {git,hash,reader,fields}=require("./adaptive.cjs");
const {safePath,plan}=require("./forge.cjs");
const {isDeepStrictEqual:equal}=require("node:util");
const id=s=>typeof s==="string"&&/^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,79}$/.test(s);
const paths=a=>Array.isArray(a)&&a.length&&a.every(p=>safePath(p)&&!p.startsWith(".git/")&&p.trim()===p);
const sha=s=>typeof s==="string"&&/^[a-f0-9]{40}$/.test(s);
const contains=(p,q)=>p===q||q.startsWith(p+"/");
const overlap=(a,b)=>a.some(p=>b.some(q=>contains(p,q)||contains(q,p)));
function checkTask(t){
  const lists=["findings","decisions","pending","blocked","deferred"];
  fields(t,["id","owner","branch","base","scope","allowed","dependencies","next",...lists]);
  if(!id(t.id)||!id(t.owner)||!id(t.next)||!sha(t.base)||!safePath(t.branch)||
     !paths(t.scope)||!paths(t.allowed)||!t.allowed.every(q=>t.scope.some(p=>contains(p,q)))||
     !Array.isArray(t.dependencies)||(t.dependencies.length&&!paths(t.dependencies))||
     lists.some(k=>!Array.isArray(t[k])||!t[k].every(id)))throw Error("invalid task or ownership scope; supply public record IDs only");
}
function conflicts(record,peers){
  const issues=[];
  for(const peer of peers){
    checkTask(peer.task);
    if(peer.dirty!==false)issues.push("dirty peer");
    if(peer.schema!==1||peer.task.base!==record.task.base||peer.head!==record.head)issues.push("stale base/head");
    if(overlap(record.task.scope,peer.task.scope))issues.push("ownership overlap");
    if(overlap(record.task.allowed,peer.task.dependencies)||overlap(peer.task.allowed,record.task.dependencies))issues.push("dependency conflict");
  }
  return issues;
}
function snapshot(task,evidence=[]){
  checkTask(task);
  const head=git("rev-parse","HEAD").trim(),branch=git("branch","--show-current").trim();
  if(task.branch!==branch||git("merge-base",task.base,head).trim()!==task.base)throw Error("branch or base conflict");
  const changes=git("status","--porcelain=v1","-z","--untracked-files=all");
  const tracked=git("diff","--no-renames","--name-only","-z",task.base,head).split("\0").filter(Boolean);
  const manifest=plan(tracked.length?tracked:task.scope);
  return {schema:1,task,head,tracked,dirty:!!changes,contracts:manifest.fingerprint,
    skills:manifest.skills.map(x=>x.id),authority:manifest.authority,evidence};
}
function resume(saved,current,peers=[]){
  const issues=conflicts(current,peers);
  for(const key of ["schema","task","head","tracked","contracts","skills","authority","evidence"])
    if(!equal(saved[key],current[key]))issues.push("changed "+key);
  if(saved.dirty!==false||current.dirty)issues.push("dirty checkout");
  if(current.tracked.some(q=>!current.task.allowed.some(p=>contains(p,q))))issues.push("outside allowed changes");
  if(current.evidence.some(e=>!e.reusable))issues.push("stale or incomplete evidence");
  return {issues,resume:!issues.length,next:issues.length?null:current.task.next};
}
// Recompute dependency bytes at the checkout. The caller owns completeness and
// provenance of the declared test environment. Never promote this to a gate.
function assess(record,expected,manifest,head,dirty,files=reader()){
  const keys=["impact","command","version","environment","type","level","origin","artifact","inputs","config","tools"];
  fields(expected,keys);
  fields(record,[...keys,"head","status","digests","manifestDigest"]);
  const issues=[];
  if(expected.impact!=="known")issues.push("unknown impact");
  // Historical Forge archives only contain source analyses and bounded models.
  if(expected.type!=="source"||!["E2","E3"].includes(expected.level))issues.push("unsupported evidence class");
  if(record.status!=="passed"||record.head!==head||manifest.commit!==head||dirty)issues.push("status or revision");
  if(!["branch","merge-ref"].includes(expected.origin)||
     !["command","version","environment"].every(k=>id(expected[k]))||
     !manifest.reports.some(r=>r.name===expected.artifact)||record.manifestDigest!==hash(manifest.reports)||
     keys.some(k=>!equal(record[k],expected[k])))issues.push("identity, environment or artifact");
  const digests=Object.create(null);
  for(const k of ["inputs","config","tools"]){
    if(!paths(expected[k])){issues.push("unknown "+k);continue;}
    for(const p of expected[k])digests[p]=hash(files.read(p));
  }
  if(!equal({...digests},record.digests))issues.push("dependency digest");
  return {identity:hash([record,expected]),issues,reusable:issues.length===0,requiredGates:"run"};
}
function validate({task,saved,peers=[],checks=[]},dir){
  if(!Array.isArray(checks)||!Array.isArray(peers))throw Error("invalid handoff lists");
  const current=snapshot(task);
  if(checks.length){
    const manifest=require("./evidence-manifest.cjs").run("verify-evidence",[dir]);
    current.evidence=checks.map(({record,expected})=>{
      const result=assess(record,expected,manifest,current.head,current.dirty);
      return {...result,artifact:expected.artifact,level:expected.level,type:expected.type,origin:expected.origin};
    });
  }
  return {current,...resume(saved??current,current,peers)};
}
module.exports={snapshot,resume,assess,validate};
