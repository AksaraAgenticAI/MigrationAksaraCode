"use strict";
const fs=require("node:fs");
const {safePath}=require("./forge.cjs");
function parseAst(raw){
  const lines=raw.split(/\r?\n/).filter(Boolean).map(JSON.parse);
  const header=lines.shift();
  if(!header||!/^[0-9a-f]{40,64}$/.test(header.commit)||typeof header.parser!=="string"||!lines.length)throw Error("invalid AST header");
  const paths=new Set();
  for(const row of lines){
    if(!safePath(row.path)||paths.has(row.path)||typeof row.package!=="string"||!Array.isArray(row.declarations)||!Array.isArray(row.callSites)||!Number.isInteger(row.syntaxErrors)||row.syntaxErrors<0)throw Error("invalid AST row");
    paths.add(row.path);
    const offsets=new Set();
    for(const d of row.declarations){
      if(typeof d.name!=="string"||!d.name||typeof d.kind!=="string"||!Number.isInteger(d.offset)||d.offset<0)throw Error("invalid declaration");
      if(d.kind==="KtNamedFunction"){
        if(offsets.has(d.offset)||!Number.isInteger(d.startOffset)||!Number.isInteger(d.endOffset)||d.startOffset<0||d.startOffset>d.offset||d.endOffset<=d.offset||!Number.isInteger(d.branchSites)||d.branchSites<0)throw Error("invalid function span");
        offsets.add(d.offset);
      }
    }
    for(const c of row.callSites){
      if(typeof c.callee!=="string"||!c.callee||!Number.isInteger(c.offset)||c.offset<0||!(c.ownerOffset===null||offsets.has(c.ownerOffset)))throw Error("invalid call owner or offset");
    }
  }
  return {header,rows:lines};
}
function moduleOf(p){
  const m=/^android-native\/(app|engine\/[^/]+)\/src\/([^/]+)\//.exec(p);
  return m?{module:m[1],sourceSet:m[2]}:{module:"unknown",sourceSet:"unknown"};
}
function compatible(a,b){
  // Different app flavor source sets cannot coexist. Engine main remains a candidate.
  return a.module!==b.module||a.sourceSet===b.sourceSet||a.sourceSet==="main"||b.sourceSet==="main";
}
function buildIndex(ast){
  const byName=new Map(),functions=new Map(),edges=new Map(),calls={total:0,noNameCandidate:0,oneNameCandidate:0,multipleNameCandidates:0,withoutNamedOwner:0};
  const add=(name,d)=>{if(!byName.has(name))byName.set(name,[]);byName.get(name).push(d);};
  let declarations=0,syntaxErrors=0;
  for(const row of ast.rows){
    const module=moduleOf(row.path);
    syntaxErrors+=row.syntaxErrors;declarations+=row.declarations.length;
    for(const d of row.declarations){
      if(!["KtNamedFunction","KtClass","KtObjectDeclaration","KtTypeAlias"].includes(d.kind))continue;
      const id=row.path+"#"+d.offset,entry={id,path:row.path,package:row.package,name:d.name,kind:d.kind,...module};
      add(d.name,entry);
      if(d.kind==="KtNamedFunction")functions.set(id,{...entry,spanUtf16:d.endOffset-d.startOffset,branchSites:d.branchSites,namedCallSites:0,uniqueNameTargets:new Set()});
    }
  }
  for(const row of ast.rows){
    const module=moduleOf(row.path);
    for(const c of row.callSites){
      calls.total++;
      const owner=c.ownerOffset===null?null:functions.get(row.path+"#"+c.ownerOffset);
      if(!owner)calls.withoutNamedOwner++;else owner.namedCallSites++;
      const candidates=(byName.get(c.callee)||[]).filter(x=>compatible(module,x));
      if(candidates.length===0)calls.noNameCandidate++;
      else if(candidates.length>1)calls.multipleNameCandidates++;
      else{
        calls.oneNameCandidate++;
        if(owner){
          const target=candidates[0];
          owner.uniqueNameTargets.add(target.id);
          const key=JSON.stringify([owner.id,target.id]);
          if(!edges.has(key))edges.set(key,{from:owner.id,to:target.id,callSites:0});
          edges.get(key).callSites++;
        }
      }
    }
  }
  const list=[...functions.values()].map(({uniqueNameTargets,...f})=>({...f,distinctUniqueNameTargets:uniqueNameTargets.size}));
  const rank=(field)=>list.slice().sort((a,b)=>b[field]-a[field]||a.id.localeCompare(b.id)).slice(0,40);
  return {commit:ast.header.commit,parser:ast.header.parser,counts:{files:ast.rows.length,declarations,functions:list.length,syntaxErrors,calls},functions:list,uniqueNameCandidateEdges:[...edges.values()],hotspots:{largestFunctions:rank("spanUtf16"),branchSites:rank("branchSites"),namedCallSites:rank("namedCallSites")},limitations:["Candidate edges match names only; even one candidate is NOT a resolved call. External methods, overloads, local visibility, receiver types, extension functions and aliases can change resolution.","No-name candidates may be external, operators, callable values or otherwise outside this index, not dead code.","Source-set filter excludes mutually exclusive app flavors only. Main source may still see multiple variant candidates.","Function spans use UTF-16, branch sites count selected syntax nodes, not cyclomatic complexity or defects.","No source bodies, arguments or runtime evidence."]};
}
function run(args){
  if(args.length!==1)throw Error("symbol-index requires AST JSONL path");
  return buildIndex(parseAst(fs.readFileSync(args[0],"utf8")));
}
module.exports={parseAst,buildIndex,moduleOf,compatible,run};
