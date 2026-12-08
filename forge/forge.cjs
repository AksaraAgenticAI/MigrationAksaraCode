"use strict";
const fs=require("node:fs");
const path=require("node:path");
const {execFileSync}=require("node:child_process");
const root=path.resolve(__dirname,"..");
const registry=require("./registry.json");
const git=(...args)=>execFileSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:64*1024*1024});
function safePath(p){
  return typeof p==="string" && p.length>0 && !p.startsWith("/") && !p.includes("\\") && !p.split("/").some(x=>x===".."||x==="."||x==="");
}
function validate(r=registry,exists=p=>fs.existsSync(path.join(root,p))){
  const errors=[],ids=new Set(),domains=new Set(),prefixes=new Set();
  if(r.version!==1||!Array.isArray(r.skills)||!Array.isArray(r.routes))return ["invalid registry shape"];
  for(const s of r.skills){
    if(!s||typeof s.id!=="string"||ids.has(s.id)){errors.push("invalid or duplicate skill");continue;}
    ids.add(s.id);
    if(!safePath(s.path)||!s.path.startsWith("forge/skills/")||!exists(s.path))errors.push("missing skill: "+s.id);
    if(!Array.isArray(s.domains)||!s.domains.length||!Array.isArray(s.refs)||!s.refs.length){errors.push("missing domain or refs: "+s.id);continue;}
    for(const d of s.domains){if(typeof d!=="string"||!d||domains.has(d))errors.push("invalid or duplicate domain: "+d);domains.add(d);}
    for(const p of s.refs)if(!safePath(p)||!exists(p))errors.push("missing reference: "+p);
  }
  for(const route of r.routes){
    if(!route||typeof route.prefix!=="string"||!safePath(route.prefix.replace(/\/$/,""))||prefixes.has(route.prefix)){errors.push("invalid or duplicate route");continue;}
    prefixes.add(route.prefix);
    if(!Array.isArray(route.skills)||!route.skills.length||route.skills.some(id=>!ids.has(id)))errors.push("invalid route skills: "+route.prefix);
  }
  for(const id of ids)if(!r.routes.some(x=>Array.isArray(x?.skills)&&x.skills.includes(id)))errors.push("unreachable skill: "+id);
  for(const p of ["forge/README.md","forge/CONSTITUTION.md","forge/EVIDENCE.md","forge/ROOT_AUDIT.md","forge/DECISIONS.md","forge/CAPABILITIES.md","AGENTS.md"])if(!exists(p))errors.push("missing foundation: "+p);
  return errors;
}
function plan(paths,r=registry){
  const ids=new Set(["root-audit"]),unmatched=[];
  for(const p of paths){
    if(typeof p!=="string"||!safePath(p.endsWith("/")?p.slice(0,-1):p))throw Error("invalid repository path: "+p);
    const matches=r.routes.filter(x=>x.prefix.endsWith("/")?p.startsWith(x.prefix):p===x.prefix);
    if(!matches.length){unmatched.push(p);ids.add("validation");}
    for(const m of matches)for(const id of m.skills)ids.add(id);
  }
  return {paths,unmatched,skills:r.skills.filter(s=>ids.has(s.id)),note:"Recommendations only; required checks remain mandatory."};
}
function parseTree(raw){
  return raw.split("\0").filter(Boolean).map(row=>{
    const i=row.indexOf("\t"),m=/^(\d+) (\w+) ([a-f0-9]+)\s+(\d+|-)$/.exec(row.slice(0,i));
    if(i<0||!m)throw Error("unexpected git tree row");
    return {mode:m[1],type:m[2],sha:m[3],size:m[4]==="-"?null:Number(m[4]),path:row.slice(i+1)};
  }).filter(x=>x.type==="blob");
}
function source(p){return /\.(kt|kts|java|rs|c|cc|cpp|h|hpp|js|mjs|cjs|ts|tsx|py|sh)$/.test(p)&&!/(^|\/)(vendor|third_party|stockfish|node_modules|generated|build)(\/|$)/.test(p);}
function inventory(entries){
  const groups={},same=new Map();
  for(const e of entries){
    const group=e.path.split("/")[0];groups[group]=(groups[group]||0)+1;
    if(source(e.path)&&e.size>0){const list=same.get(e.sha)||[];list.push(e.path);same.set(e.sha,list);}
  }
  return {trackedBlobs:entries.length,groups,sourceBlobs:entries.filter(e=>source(e.path)).length,
    largeSourceCandidates:entries.filter(e=>source(e.path)&&e.size>=30000).sort((a,b)=>b.size-a.size||a.path.localeCompare(b.path)).map(({path,size})=>({path,bytes:size})),
    identicalSourceBlobCandidates:[...same.values()].filter(x=>x.length>1).map(x=>x.sort()).sort((a,b)=>a[0].localeCompare(b[0]))};
}
function audit(){
  const commit=git("rev-parse","HEAD").trim(),entries=parseTree(git("ls-tree","-r","-l","-z",commit));
  const {violations}=require("../scripts/global-ui-audit.cjs");
  const uiPatternCandidates=[];
  for(const e of entries.filter(e=>/^android-native\/app\/src\/(?:main|cortex|noCortex)\/java\/.*\.kt$/.test(e.path))){
    const content=git("cat-file","blob",e.sha);
    content.split("\n").forEach((line,i)=>{for(const rule of violations(e.path,line))uiPatternCandidates.push({path:e.path,line:i+1,rule});});
  }
  return {commit,...inventory(entries),uiPatternCandidates,limitations:["Tracked HEAD only; no uncommitted changes.","Exact blob equality is not semantic clone detection.","Size and UI regex hits are investigation candidates, not proven defects.","No runtime, reachability, history, visual or dependency proof. No source text or secret values in report."]};
}
module.exports={safePath,validate,plan,parseTree,inventory};
if(require.main===module){
  try{
    const [command,...args]=process.argv.slice(2);
    if(command==="validate"){const errors=validate();if(errors.length){console.error(errors.join("\n"));process.exitCode=1;}else console.log("Forge registry and referenced paths valid.");}
    else if(command==="plan")console.log(JSON.stringify(plan(args),null,2));
    else if(command==="audit"&&!args.length)console.log(JSON.stringify(audit(),null,2));
    else if(["test-map","test-impact"].includes(command))console.log(JSON.stringify(require("./test-map.cjs").run(command,args),null,2));
    else if(["evidence-manifest","verify-evidence"].includes(command))console.log(JSON.stringify(require("./evidence-manifest.cjs").run(command,args),null,2));
    else if(command==="symbol-index")console.log(JSON.stringify(require("./symbol-index.cjs").run(args),null,2));
    else if(["compare","evaluate","model-check"].includes(command))console.log(JSON.stringify(require("./verification.cjs").run(command,args),null,2));
    else if(["graph","history","impact","observatory"].includes(command))console.log(JSON.stringify(require("./analysis.cjs").run(command,args),null,2));
    else throw Error("Usage: node forge/forge.cjs validate | plan [paths...] | audit | graph | history | impact <path...> | observatory | compare <before.json> <after.json> | evaluate <cases.json> <results.json> | model-check | symbol-index <ast.jsonl> | test-map <ast.jsonl> | test-impact <map.json> <path...> | evidence-manifest <dir> | verify-evidence <dir>");
  }catch(e){console.error(e.message);process.exitCode=1;}
}
