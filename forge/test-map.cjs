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
  if(/(?:^|\/)(?:tests?|forge)\/.*\.test\.(?:cjs|mjs|js|ts)$/.test(p))return "node";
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
    const candidates=new Map(),ambiguous=[],unresolvedLiterals=[];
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
      const body=t.content.replace(/^\s*(?:package|import)\s+[^\n]+$/gm,"");
      const words=new Set(body.match(/[A-Za-z_]\w*/g)||[]);
      const wildcardPackages=[...new Set([...t.content.matchAll(/^\s*import\s+([\w.]+)\.\*[ \t]*$/gm)].map(m=>m[1]))];
      const explicitNames=new Set([...t.content.matchAll(/^\s*import\s+([\w.]+)(?:\s+as\s+(\w+))?[ \t]*$/gm)].map(m=>m[2]||m[1].split(".").pop()));
      for(const word of words){
        const hits=[...(bySymbol.get(pkg+"."+word)||[])];
        if(hits.length===1)add(hits[0],"same-package-name-candidate");
        if(explicitNames.has(word)||hits.length)continue;
        const imported=[...new Set(wildcardPackages.flatMap(p=>[...(bySymbol.get(p+"."+word)||[])]))].filter(p=>{
          const variant=sourceSet(t.path),target=sourceSet(p);
          return !((variant==="cortexTest"&&target==="noCortex")||(variant==="noCortexTest"&&target==="cortex"));
        });
        if(imported.length===1)add(imported[0],"wildcard-import-name-candidate");
        else if(imported.length>1)ambiguous.push({kind:"wildcard-import",name:word,paths:imported.sort()});
      }
    }
    // Existing Node source-contract tests often use read("feature/chat/File.kt").
    // Match explicit repository suffix literals only when unambiguous.
    for(const m of t.content.matchAll(/["'\x60]([A-Za-z0-9_./-]+\.kt)["'\x60]/g)){
      const v=m[1].replace(/^(?:\.\.\/|\.\/)+/,"");
      const hits=[...byPath.keys()].filter(p=>p===v||p.endsWith("/"+v));
      if(hits.length===1)add(hits[0],v.includes("/")?"literal-source-path":"literal-basename-candidate");
      else if(hits.length>1)ambiguous.push({kind:"literal-path",name:v,paths:hits.sort()});
      else if(v.includes("/") && /(?:^|\/)(?:java|feature|core|src)\//.test(v))unresolvedLiterals.push(v);
    }
    return {path:t.path,kind,candidates:[...candidates].map(([source,reasons])=>({source,reasons:[...reasons].sort()})).sort((a,b)=>a.source.localeCompare(b.source)),ambiguous,unresolvedLiterals:[...new Set(unresolvedLiterals)].sort()};
  }).sort((a,b)=>a.path.localeCompare(b.path));
  const mapped=new Set(all.flatMap(t=>t.candidates.map(c=>c.source)));
  const reverse=new Map([...byPath.keys()].map(p=>[p,[]]));
  for(const t of all)for(const c of t.candidates)reverse.get(c.source).push({test:t.path,kind:t.kind,reasons:c.reasons});
  const review={sourceToTests:[...reverse].sort(([a],[b])=>a.localeCompare(b)).map(([source,tests])=>({source,tests})),
    unmappedTests:all.filter(t=>!t.candidates.length).map(t=>t.path),
    // Keep the original inventory intact; distinguish non-Kotlin suites from Kotlin-link review.
    nonKotlinScopeUnmappedTests:all.filter(t=>!t.candidates.length&&(t.kind==="python"||/^(?:gateway|forge)\//.test(t.path))).map(t=>t.path),
    kotlinLinkReviewTests:all.filter(t=>!t.candidates.length&&t.kind!=="python"&&!/^(?:gateway|forge)\//.test(t.path)).map(t=>t.path),
    unresolvedLiteralCandidates:all.filter(t=>t.unresolvedLiterals.length).map(t=>({test:t.path,paths:t.unresolvedLiterals})),
    ambiguousTests:all.filter(t=>t.ambiguous.length).map(t=>t.path)};
  const byKind={};
  for(const t of all)byKind[t.kind]=(byKind[t.kind]||0)+1;
  return {commit:ast.header.commit,counts:{testFiles:all.length,byKind,withCandidates:all.filter(t=>t.candidates.length).length,sourceFilesWithCandidates:mapped.size,sourceFilesWithoutCandidates:byPath.size-mapped.size},tests:all,review,limitations:["Unresolved literal references can intentionally assert removal, reference an excluded source set, or be stale. Review intent and history before changes.","The reverse index includes unique basename matches as candidates, not resolved call graphs.","Candidate links based on names, imports (including wildcard names) and literal paths, not test execution or line coverage.","Python, gateway and Forge suites without Kotlin candidates are separately identified; this Kotlin map does not measure their native test coverage.","Comments, indirect calls, generated tests, parameterization and dynamic references can be missed or overcounted.","Never skip mandatory checks or claim a source file untested solely from this report. Instrumentation tests require a device/emulator."]};
}
function candidates(report,paths){
  if(!paths.length||paths.some(p=>!safePath(p)))throw Error("valid changed paths required");
  const set=new Set(paths);
  return report.tests.filter(t=>t.candidates.some(c=>set.has(c.source))).map(t=>({path:t.path,kind:t.kind,sources:t.candidates.filter(c=>set.has(c.source))}));
}
function select(report,paths){
  return {commit:report.commit,paths,skillPlan:plan(paths),candidateTests:candidates(report,paths),limitations:["Advisory only. Required checks remain mandatory. Include indirect and cross-system tests as indicated by audit."]};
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
module.exports={candidates,testKind,mapTests,select,run};
