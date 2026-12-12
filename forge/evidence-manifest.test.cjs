"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {buildManifest}=require("./evidence-manifest.cjs");
const {check}=require("./durable-model.cjs");
const {parseAst,buildIndex}=require("./symbol-index.cjs");
const {mapTests,select,testKind}=require("./test-map.cjs");
const commit="a".repeat(40);
const p="android-native/app/src/main/java/p/Example.kt";
const header={commit,parser:"fixture"};
const row={path:p,package:"p",syntaxErrors:0,declarations:[{kind:"KtClass",name:"Example",offset:1}],callSites:[]};
const raw=[header,row].map(x=>JSON.stringify(x)).join("\n");
const ast=parseAst(raw);
const sampleTests=[{path:"android-native/app/src/test/java/p/ExampleTest.kt",content:"package p\nimport p.Example\nclass ExampleTest { fun test() { Example() } }"},{path:"tests/contract.test.cjs",content:'read("java/p/Example.kt")'}];
function fixture(){
 const o={"audit.json":{commit,trackedBlobs:4,sourceBlobs:3},"graph.json":{commit,kotlin:{nodes:[p]}},"history.json":{commit},"observatory.json":{commit,metrics:{trackedBlobs:4,sourceBlobs:3,kotlinNodes:1}},"model-check.json":{passed:true,states:1,transitions:2},"symbol-index.json":buildIndex(ast),"test-map.json":mapTests(ast,sampleTests)};
 o["durable-model.json"]={commit,...check(),mutants:["stale-owner","after-cancel","duplicate-final"].map(check)};
 const files=Object.fromEntries(Object.entries(o).map(([k,v])=>[k,Buffer.from(JSON.stringify(v))]));files["kotlin-ast.jsonl"]=Buffer.from(raw);return files;
}
test("maps existing JVM and literal source contract tests without claiming coverage",()=>{
 const r=mapTests(ast,sampleTests);
 a.equal(r.counts.withCandidates,2);
 a.equal(r.counts.sourceFilesWithCandidates,1);
 a.ok(r.tests[0].candidates[0].reasons.includes("explicit-import-candidate"));
 a.equal(select(r,[p]).candidateTests.length,2);
 a.equal(testKind("android-native/app/src/androidTest/java/VisualTest.kt"),"android-instrumentation");
});
test("ambiguous import is not promoted into a confirmed link",()=>{
 const other={...row,path:"android-native/app/src/cortex/java/p/Example.kt"};
 const r=mapTests({header,rows:[row,other]},[sampleTests[0]]);
 a.equal(r.tests[0].candidates.length,0);a.ok(r.tests[0].ambiguous.length>0);
});
test("manifest binds report bytes and checks cross-report counts",()=>{
 const f=fixture(),m=buildManifest(f,commit);a.equal(m.reports.length,9);a.equal(m.schema,2);a.equal(m.reports[0].sha256.length,64);
 const d=JSON.parse(f["symbol-index.json"]);d.counts.declarations++;f["symbol-index.json"]=Buffer.from(JSON.stringify(d));a.throws(()=>buildManifest(f,commit),/declarations/);
});
test("rejects missing report, stale commit and failed reference model",()=>{
 const f=fixture();delete f["history.json"];a.throws(()=>buildManifest(f,commit),/missing report/);
 const g=fixture();a.throws(()=>buildManifest(g,"b".repeat(40)),/commit mismatch/);
 g["model-check.json"]=Buffer.from('{"passed":false,"states":1,"transitions":1}');a.throws(()=>buildManifest(g,commit),/did not pass/);
});

test("durable report rejects surviving mutants and legacy manifests remain verifiable",()=>{
 const f=fixture();const d=JSON.parse(f["durable-model.json"]);d.mutants[0].passed=true;f["durable-model.json"]=Buffer.from(JSON.stringify(d));a.throws(()=>buildManifest(f,commit),/durable model/);
 delete f["durable-model.json"];a.equal(buildManifest(f,commit,{legacy:true}).reports.length,8);a.throws(()=>buildManifest(f,commit),/missing report/);
});

test("reverse audit exposes unique basename, unresolved path and unmapped candidates without calling them defects",()=>{
 const other={...row,path:"android-native/app/src/cortex/java/p/Other.kt",declarations:[]};
 const r=mapTests({header,rows:[row,other]},[
   {path:"tests/contract.test.cjs",content:'read("Example.kt"); absent("feature/chat/Retired.kt")'},
   {path:"tests/unmapped.test.cjs",content:"assert.equal(1,1)"}
 ]);
 a.deepEqual(r.review.sourceToTests.find(x=>x.source===p).tests,[{test:"tests/contract.test.cjs",kind:"node",reasons:["literal-basename-candidate"]}]);
 a.deepEqual(r.review.unresolvedLiteralCandidates,[{test:"tests/contract.test.cjs",paths:["feature/chat/Retired.kt"]}]);
 a.deepEqual(r.review.unmappedTests,["tests/unmapped.test.cjs"]);
 a.deepEqual(r.review.sourceToTests.find(x=>x.source===other.path).tests,[]);
});
