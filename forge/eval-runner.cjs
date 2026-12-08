"use strict";
const fs=require("node:fs"),crypto=require("node:crypto"),path=require("node:path");
const {spawnSync,execFileSync}=require("node:child_process");
const {performance}=require("node:perf_hooks");
const {evaluate}=require("./verification.cjs");
const hash=b=>crypto.createHash("sha256").update(b).digest("hex");
function validate(cases){
  if(!Array.isArray(cases)||!cases.length||cases.length>200)throw Error("dataset must contain 1..200 cases");
  evaluate(cases,[]);
  for(const c of cases){
    if(typeof c.prompt!=="string"||!c.prompt.trim()||c.prompt.length>8000)throw Error("invalid case prompt");
    if(!["development","holdout"].includes(c.split))throw Error("invalid dataset split");
    if(c.kind==="exact"&&c.expected!==null&&!["string","number","boolean"].includes(typeof c.expected))throw Error("invalid expected primitive");
    if(c.kind!=="exact"&&(!Array.isArray(c.expected)||!c.expected.every(x=>typeof x==="string")))throw Error("invalid expected array");
  }
  return cases;
}
function execute(cases,adapter,config,invoke){
  validate(cases);
  const {split,maxCalls,timeoutMs,model,provider}=config;
  if(!["development","holdout"].includes(split)||!Number.isInteger(maxCalls)||maxCalls<1||maxCalls>200||
     !Number.isInteger(timeoutMs)||timeoutMs<100||timeoutMs>120000||typeof model!=="string"||!model.trim()||
     typeof provider!=="string"||!provider.trim())throw Error("invalid execution policy");
  const selected=cases.filter(c=>c.split===split);
  if(!selected.length||selected.length>maxCalls)throw Error("selected split exceeds call budget or is empty");
  const results=[],errors=[];
  for(const c of selected){
    // Expected answers never cross the adapter interface.
    const input={schema:1,id:c.id,prompt:c.prompt,kind:c.kind,model,provider};
    const start=performance.now();
    try {
      const answer=invoke(adapter,input,timeoutMs);
      if(!answer||typeof answer!=="object"||Array.isArray(answer)||!Object.hasOwn(answer,"actual"))throw Error("invalid answer");
      if(answer.actual!==null&&typeof answer.actual==="object"&&!Array.isArray(answer.actual))throw Error("invalid answer");
      results.push({id:c.id,actual:answer.actual,latencyMs:performance.now()-start});
    }catch{
      // Never retain model outputs, stderr, raw exception details or secrets.
      errors.push({id:c.id,status:"adapter-error"});
    }
  }
  return {...evaluate(selected,results),split,provider,model,attempted:selected.length,errors,
    limitations:["Exact deterministic cases only; not broad model intelligence.",
      "Call count and local process deadline are bounded. The trusted adapter must enforce token/spend/network policies.",
      "Published holdout fixtures are reproducible, not genuinely unseen to a trained model."]};
}
function invokeProcess(adapter,input,timeoutMs){
  const run=spawnSync(adapter,[],{input:JSON.stringify(input)+"\n",encoding:"utf8",timeout:timeoutMs,maxBuffer:256*1024,
    shell:false,windowsHide:true});
  if(run.error||run.status!==0)throw Error("adapter failed");
  return JSON.parse(run.stdout);
}
function main(){
  const [datasetFile,configFile,adapter,output]=process.argv.slice(2);
  if(process.argv.length!==6||process.env.FORGE_ALLOW_EVAL_ADAPTER!=="yes")throw Error("Explicit opt-in required: FORGE_ALLOW_EVAL_ADAPTER=yes node forge/eval-runner.cjs dataset.json config.json /absolute/trusted-adapter output.json");
  if(!path.isAbsolute(adapter)||!fs.statSync(adapter).isFile())throw Error("absolute executable adapter required");
  const dataset=fs.readFileSync(datasetFile),configBytes=fs.readFileSync(configFile);
  const config=JSON.parse(configBytes);
  const commit=execFileSync("git",["rev-parse","HEAD"],{cwd:path.resolve(__dirname,".."),encoding:"utf8"}).trim();
  const report=execute(JSON.parse(dataset),adapter,config,invokeProcess);
  const evidence={schema:1,commit,datasetSha256:hash(dataset),configSha256:hash(configBytes),adapterSha256:hash(fs.readFileSync(adapter)),...report};
  fs.writeFileSync(output,JSON.stringify(evidence,null,2)+"\n",{flag:"wx"});
  if(!report.complete||Object.values(report.domains).some(x=>x.failed))process.exitCode=1;
}
if(require.main===module){try{main();}catch(e){console.error(e.message);process.exitCode=1;}}
module.exports={validate,execute};
