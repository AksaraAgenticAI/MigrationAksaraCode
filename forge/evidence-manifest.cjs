"use strict";
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto");
const {execFileSync}=require("node:child_process");
const {parseAst}=require("./symbol-index.cjs");
const names=["audit.json","graph.json","history.json","observatory.json","model-check.json","kotlin-ast.jsonl","symbol-index.json","test-map.json"];
const hash=buf=>crypto.createHash("sha256").update(buf).digest("hex");
function buildManifest(files,commit){
  if(!/^[0-9a-f]{40,64}$/.test(commit))throw Error("valid expected commit required");
  for(const name of names)if(!Buffer.isBuffer(files[name])||!files[name].length)throw Error("missing report: "+name);
  const ast=parseAst(files["kotlin-ast.jsonl"].toString("utf8"));
  if(ast.header.commit!==commit)throw Error("AST commit mismatch");
  const read=name=>JSON.parse(files[name].toString("utf8"));
  const audit=read("audit.json"),graph=read("graph.json"),history=read("history.json"),obs=read("observatory.json"),model=read("model-check.json"),index=read("symbol-index.json"),tests=read("test-map.json");
  for(const [name,report] of Object.entries({audit,graph,history,obs,index,tests}))if(report.commit!==commit)throw Error(name+" commit mismatch");
  const equal=(a,b,label)=>{if(!Number.isSafeInteger(a)||a<0||a!==b)throw Error("inconsistent "+label);};
  equal(ast.rows.length,index.counts.files,"AST file count");
  equal(ast.rows.reduce((n,r)=>n+r.declarations.length,0),index.counts.declarations,"declarations");
  equal(ast.rows.reduce((n,r)=>n+r.callSites.length,0),index.counts.calls.total,"call sites");
  equal(ast.rows.reduce((n,r)=>n+r.syntaxErrors,0),index.counts.syntaxErrors,"syntax errors");
  equal(index.counts.calls.total,index.counts.calls.noNameCandidate+index.counts.calls.oneNameCandidate+index.counts.calls.multipleNameCandidates,"candidate classification");
  equal(index.counts.functions,index.functions.length,"function count");
  equal(audit.trackedBlobs,obs.metrics.trackedBlobs,"tracked files");
  equal(audit.sourceBlobs,obs.metrics.sourceBlobs,"source files");
  equal(graph.kotlin.nodes.length,obs.metrics.kotlinNodes,"graph nodes");
  equal(tests.tests.length,tests.counts.testFiles,"test inventory");
  equal(ast.rows.length,tests.counts.sourceFilesWithCandidates+tests.counts.sourceFilesWithoutCandidates,"mapped source inventory");
  if(model.passed!==true||!Number.isSafeInteger(model.states)||model.states<1||!Number.isSafeInteger(model.transitions)||model.transitions<1)throw Error("reference model did not pass");
  return {schema:1,commit,reports:names.map(name=>({name,bytes:files[name].length,sha256:hash(files[name])})),checks:{crossReportConsistency:"passed",referenceModel:"passed"},limitations:["Checks integrity and internal consistency, not correctness of application or authenticity of an unsigned artifact.","Model report is a bounded fixture; not a runtime conformance proof.","Manifest is not an attestation or a substitute for CI provenance."]};
}
function run(command,args){
  if(args.length!==1)throw Error("evidence manifest requires report directory");
  const dir=path.resolve(args[0]);
  const files=Object.fromEntries(names.map(name=>[name,fs.readFileSync(path.join(dir,name))]));
  if(command==="evidence-manifest"){
    const commit=execFileSync("git",["rev-parse","HEAD"],{cwd:path.resolve(__dirname,".."),encoding:"utf8"}).trim();
    return buildManifest(files,commit);
  }
  if(command==="verify-evidence"){
    const prior=JSON.parse(fs.readFileSync(path.join(dir,"manifest.json"),"utf8"));
    const current=buildManifest(files,prior.commit);
    if(prior.schema!==1||JSON.stringify(prior.reports)!==JSON.stringify(current.reports))throw Error("evidence digest or schema mismatch");
    return current;
  }
  throw Error("unknown evidence command");
}
module.exports={names,buildManifest,run};
