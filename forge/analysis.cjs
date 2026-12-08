"use strict";
const path=require("node:path");
const {execFileSync}=require("node:child_process");
const {parseTree,safePath,inventory}=require("./forge.cjs");
const root=path.resolve(__dirname,"..");
const git=(...args)=>execFileSync("git",args,{cwd:root,encoding:"utf8",maxBuffer:64*1024*1024});
const sorted=xs=>[...xs].sort();
function kotlinSymbols(content){
  const pkg=/^\s*package\s+([\w.]+)\s*$/m.exec(content)?.[1]||"";
  // Intentionally lexical, not a parser: exact imports are candidates and
  // top-level declaration matches can include nested/conditional declarations.
  const declarations=[...content.matchAll(/^(?:(?:public|internal|private|protected|open|abstract|sealed|data|enum|annotation|value|expect|actual|inline|suspend|tailrec|operator|infix|external|const|lateinit|override|final)\s+)*(?:class|interface|object|fun|typealias|val|var)\s+([A-Za-z_]\w*)/gm)].map(m=>pkg?pkg+"."+m[1]:m[1]);
  const imports=[...content.matchAll(/^\s*import\s+([\w.]+(?:\.\*)?)(?:\s+as\s+\w+)?[ \t]*$/gm)].map(m=>m[1]);
  return {pkg,declarations:sorted(new Set(declarations)),imports:sorted(new Set(imports))};
}
function graphFromSources(sources){
  const symbols=new Map(),metadata=new Map(),edges=[],ambiguities=[];
  for(const s of sources){
    const meta=kotlinSymbols(s.content);metadata.set(s.path,meta);
    for(const name of meta.declarations){if(!symbols.has(name))symbols.set(name,new Set());symbols.get(name).add(s.path);}
  }
  for(const [from,meta] of metadata){
    for(const symbol of meta.imports){
      const targets=sorted(symbols.get(symbol)||[]).filter(to=>to!==from);
      if(targets.length===1)edges.push({from,to:targets[0],kind:"explicit-import",symbol});
      if(targets.length>1)ambiguities.push({from,symbol,targets});
    }
  }
  return {nodes:sorted(metadata.keys()),edges:edges.sort((a,b)=>JSON.stringify(a).localeCompare(JSON.stringify(b))),ambiguities};
}
function projectGraph(sources){
  const nodes=new Set(),edges=[];
  for(const {path:p,content} of sources){
    const relative=p.replace(/^android-native\//,"").replace(/\/?build\.gradle\.kts$/,"");
    const from=relative?":"+relative.replace(/\//g,":"):":";
    nodes.add(from);
    // Literal project references only, including non-runtime/test configurations.
    for(const m of content.matchAll(/\bproject\(\s*"(:[^"]+)"\s*\)/g)){
      nodes.add(m[1]);edges.push({from,to:m[1],kind:"gradle-project-reference"});
    }
  }
  return {nodes:sorted(nodes),edges:[...new Map(edges.map(e=>[e.from+"\0"+e.to,e])).values()]};
}
function components(nodes,edges){
  const adjacency=new Map(nodes.map(n=>[n,[]]));
  for(const {from,to} of edges)if(adjacency.has(from)&&adjacency.has(to))adjacency.get(from).push(to);
  const index=new Map(),low=new Map(),stack=[],active=new Set(),result=[];let seq=0;
  function visit(v){
    index.set(v,seq);low.set(v,seq++);stack.push(v);active.add(v);
    for(const w of adjacency.get(v)){
      if(!index.has(w)){visit(w);low.set(v,Math.min(low.get(v),low.get(w)));}
      else if(active.has(w))low.set(v,Math.min(low.get(v),index.get(w)));
    }
    if(low.get(v)===index.get(v)){const group=[];let w;do{w=stack.pop();active.delete(w);group.push(w);}while(w!==v);if(group.length>1||adjacency.get(v).includes(v))result.push(sorted(group));}
  }
  for(const v of nodes)if(!index.has(v))visit(v);
  return result.sort((a,b)=>a[0].localeCompare(b[0]));
}
function impact(graph,paths){
  const reverse=new Map(),known=new Set(graph.nodes);
  for(const {from,to} of graph.edges){if(!reverse.has(to))reverse.set(to,new Set());reverse.get(to).add(from);}
  const distance=new Map(),queue=[];
  const unknown=[];
  for(const p of paths){if(!safePath(p))throw Error("invalid impact path");if(!known.has(p)){unknown.push(p);continue;}if(!distance.has(p)){distance.set(p,0);queue.push(p);}}
  for(let i=0;i<queue.length;i++){const v=queue[i];for(const next of reverse.get(v)||[]){if(!distance.has(next)){distance.set(next,distance.get(v)+1);queue.push(next);}}}
  return {unknown,affected:[...distance].filter(([,d])=>d>0).map(([path,distance])=>({path,distance})).sort((a,b)=>a.distance-b.distance||a.path.localeCompare(b.path)),limitations:["Import-based candidates only; same-package calls, reflection, JNI, DI, wildcard imports and runtime dispatch are not resolved.","An empty result does not prove safety."]};
}
function historyCounts(raw){
  const counts=new Map();
  for(const record of raw.split("\0")){
    const p=record.replace(/^\n+/,"");
    if(p)counts.set(p,(counts.get(p)||0)+1);
  }
  return [...counts].map(([path,touches])=>({path,touches})).sort((a,b)=>b.touches-a.touches||a.path.localeCompare(b.path));
}
function snapshot(){
  const commit=git("rev-parse","HEAD").trim(),entries=parseTree(git("ls-tree","-r","-l","-z",commit));
  return {commit,entries};
}
function graph(snap){
  const read=e=>({path:e.path,content:git("cat-file","blob",e.sha)});
  const kotlin=snap.entries.filter(e=>e.mode!=="120000"&&/^android-native\/(?:app|engine)\/.+\/src\/(?:main|cortex|noCortex)\/.*\.kt$/.test(e.path)||e.mode!=="120000"&&/^android-native\/app\/src\/(?:main|cortex|noCortex)\/.*\.kt$/.test(e.path)).map(read);
  const gradle=snap.entries.filter(e=>e.mode!=="120000"&&/^android-native\/(?:.*\/)?build\.gradle\.kts$/.test(e.path)).map(read);
  const k=graphFromSources(kotlin),g=projectGraph(gradle);
  return {commit:snap.commit,kotlin:{...k,cycleCandidates:components(k.nodes,k.edges)},gradle:{...g,cycleCandidates:components(g.nodes,g.edges)},limitations:["Lexical declarations and exact imports only, not AST or call graph.","Ambiguous imports excluded; source sets are combined and cycles are candidates.","Gradle references are literal only; not resolved configuration or external dependencies."]};
}
function history(snap){
  const window=200,raw=git("log","--first-parent","--format=","--name-only","-z","--no-renames","-n",String(window),snap.commit,"--");
  return {commit:snap.commit,window,shallow:git("rev-parse","--is-shallow-repository").trim()==="true",commits:git("rev-list","--first-parent","--count","--max-count="+window,snap.commit).trim(),hotspots:historyCounts(raw).slice(0,100),limitations:["First-parent path touch counts, not defect rates or causality. Merge diff behavior may omit merged changes; rename paths are not followed."]};
}
function run(command,args){
  if(command==="impact"){if(!args.length)throw Error("impact requires a path");}
  else if(args.length)throw Error("unexpected arguments");
  const s=snapshot();
  if(command==="history")return history(s);
  const g=graph(s);
  if(command==="graph")return g;
  if(command==="impact")return {commit:s.commit,...impact(g.kotlin,args)};
  if(command==="observatory"){
    const i=inventory(s.entries),h=history(s);
    return {commit:s.commit,metrics:{trackedBlobs:i.trackedBlobs,sourceBlobs:i.sourceBlobs,largeSourceCandidates:i.largeSourceCandidates.length,identicalSourceBlobGroups:i.identicalSourceBlobCandidates.length,kotlinNodes:g.kotlin.nodes.length,kotlinImportEdges:g.kotlin.edges.length,ambiguousImports:g.kotlin.ambiguities.length,importCycleCandidates:g.kotlin.cycleCandidates.length,gradleProjectReferences:g.gradle.edges.length,historyCommits:Number(h.commits),shallowHistory:h.shallow},unmeasured:["runtime correctness","test effectiveness","security assurance","intelligence quality","device performance","visual quality","agent performance"],limitations:[...g.limitations,...h.limitations,"No aggregate score; counts are not quality measures."]};
  }
  throw Error("unknown analysis command");
}
module.exports={kotlinSymbols,graphFromSources,projectGraph,components,impact,historyCounts,run};
