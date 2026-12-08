"use strict";
const fs=require("node:fs"),path=require("node:path");
const {execFileSync}=require("node:child_process");
const {parseTree,safePath,plan}=require("./forge.cjs");
const {parseAst}=require("./symbol-index.cjs");
const root=path.resolve(__dirname,"..");
const git=(...args)=>execFileSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:64*1024*1024});
function testKind(p){
  if(/\/src\/androidTest\/.*\.kt$/.test(p))return "android-instrumentation";
  if(/\/src\/(?:cortexTest|noCortexTest)\/.*\.kt$/.test(p))return "variant-jvm";
  if(/\/src\/test\/.*\.kt$/.test(p))return "jvm";
  if(/(?:^|\/)(?:tests?|game-tests|forge)\/.*\.test\.(?:cjs|mjs|js|ts)$/.test(p))return "node";
  if(/(?:^|\/)test[_-][^/]+\.py$/.test(p))return "python";
  return null;
}
function sourceSet(p){return /^android-native\/(?:app|engine\/[^/]+)\/src\/([^/]+)\//.exec(p)?.[1]||null;}
function mapTests(ast,tests){
  const byPath=new Map(),bySymbol=new Map(),byBase=new Map();
  const append=(m,k,v)=>{if(!m.has(k))m.set(k,new Set());m.get(k).add(v);};
  for(const r of ast.rows){
    byPath.set(r.path,r);
    append(byBase,path.posix.basename(r.path,".kt"),r.path);
    for(const d of r.declarations){
      if(["KtClass","KtObjectDeclaration","KtNamedFunction","KtTypeAlias"].includes(d.kind))append(bySymbol,r.package+"."+d.name,r.path);
    }
  }
  const all=tests.map(t=>{
    const candidates=new Map(),ambiguous=[];
    const add=(p,reason)=>{
      if(!byPath.has(p))return;
      const variant=sourceSet(t.path),target=sourceSet(p);
      if((variant==="cortexTest"&&target==="noCortex")||(variant==="noCortexTest"&&target==="cortex"))return;
      append(candidates,p,reason);
    };
    const kind=testKind(t.path);
    if(!kind||!safePath(t.path))throw Error("invalid test path");
    if(t.path.endsWith(".kt")){
      const pkg=/^\s*package\s+([\w.]+)/m.exec(t.content)?.[1]||"";
      for(const m of t.content.matchAll(/^\s*import\s+([\w.]+)(?:\s+as\s+\w+)?[ \t]*$/gm)){
        const paths=[...(bySymbol.get(m[1])||[])];
        if(paths.length===1)add(paths[0],"explicit-import-candidate");
        else if(paths.length>1)ambiguous.push({kind:"import",name:m[1],paths:paths.sort()});
      }
      const testName=path.posix.basename(t.path,".kt").replace(/(?:Regression|Unit|Instrumented|Device)?Tests?$/,"");
      const names=[...(byBase.get(testName)||[])];
      if(names.length===1)add(names[0],"filename-convention");
      else if(names.length>1)ambiguous.push({kind:"filename",name:testName,paths:names.sort()});
      // Same-package names in the test body are candidates, not compiler resolution.
      const words=new Set(t.content.match(/[A-Za-z_]\w*/g)||[]);
      for(const word of words){
        const hits=[...(bySymbol.get(pkg+"."+word)||[])];
        if(hits.length===1)add(hits[0],"same-package-name-candidate");
      }
    }
    // Existing Node source-contract tests often use read("feature/chat/File.kt").
    // Match explicit repository suffix literals only when unambiguous.
    for(const m of t.content.matchAll(/["'\x60]([A-Za-z0-9_./-]+\.kt)["'\x60]/g)){
      const v=m[1].replace(/^(?:\.\.\/|\.\/)+/,"");
      if(!v.includes("/"))continue;
      const hits=[...byPath.keys()].filter(p=>p===v||p.endsWith("/"+v));
      if(hits.length===1)add(hits[0],"literal-source-path");
      else if(hits.length>1)ambiguous.push({kind:"literal-path",name:v,paths:hits.sort()});
    }
    return {path:t.path,kind,candidates:[...candidates].map(([source,reasons])=>({source,reasons:[...reasons].sort()})).sort((a,b)=>a.source.localeCompare(b.source)),ambiguous};
  }).sort((a,b)=>a.path.localeCompare(b.path));
  const mapped=new Set(all.flatMap(t=>t.candidates.map(c=>c.source)));
  const byKind={};
  for(const t of all)byKind[t.kind]=(byKind[t.kind]||0)+1;
  return {commit:ast.header.commit,counts:{testFiles:all.length,byKind,withCandidates:all.filter(t=>t.candidates.length).length,sourceFilesWithCandidates:mapped.size,sourceFilesWithoutCandidates:byPath.size-mapped.size},tests:all,limitations:["Candidate links based on names, imports and literal paths, not test execution or line coverage.","Comments, indirect calls, generated tests, parameterization and dynamic references can be missed or overcounted.","Never skip mandatory checks or claim a source file untested solely from this report. Instrumentation tests require a device/emulator."]};
}
function select(report,paths){
  if(!paths.length||paths.some(p=>!safePath(p)))throw Error("valid changed paths required");
  const set=new Set(paths);
  return {commit:report.commit,paths,skillPlan:plan(paths),candidateTests:report.tests.filter(t=>t.candidates.some(c=>set.has(c.source))).map(t=>({path:t.path,kind:t.kind,sources:t.candidates.filter(c=>set.has(c.source))})),limitations:["Advisory only. Required checks remain mandatory. Include indirect and cross-system tests as indicated by audit."]};
}
function run(command,args){
  if(command==="test-map"&&args.length===1){
    const ast=parseAst(fs.readFileSync(args[0],"utf8")),commit=git("rev-parse","HEAD").trim();
    if(ast.header.commit!==commit)throw Error("AST commit differs from checkout");
    const entries=parseTree(git("ls-tree","-r","-l","-z",commit));
    const tests=entries.filter(e=>e.mode!=="120000"&&testKind(e.path)).map(e=>({path:e.path,content:git("cat-file","blob",e.sha)}));
    return mapTests(ast,tests);
  }
  if(command==="test-impact"&&args.length>=2)return select(JSON.parse(fs.readFileSync(args[0],"utf8")),args.slice(1));
  throw Error("test-map <ast.jsonl> | test-impact <test-map.json> <path...>");
}
module.exports={testKind,mapTests,select,run};
