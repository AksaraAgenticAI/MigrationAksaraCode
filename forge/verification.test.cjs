"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {compare,evaluate,modelCheck}=require("./verification.cjs");
test("candidate deltas use path/rule not unstable line numbers",()=>{
 const b={commit:"a",uiPatternCandidates:[{path:"x",rule:"gold",line:1}]},c={commit:"b",uiPatternCandidates:[{path:"x",rule:"gold",line:9},{path:"y",rule:"symbol"}]};
 a.deepEqual(compare(b,c).changes,[{path:"y",rule:"symbol",prior:0,current:1,delta:1}]);
});
test("missing cases penalize coverage and pass rate; result content is not reported",()=>{
 const r=evaluate([{id:"a",domain:"routing",kind:"exact",expected:"x"},{id:"b",domain:"routing",kind:"exact",expected:"y"}],[{id:"a",actual:"x",latencyMs:12}]);
 a.equal(r.domains.routing.passRate,.5);a.equal(r.domains.routing.coverage,.5);a.equal(r.complete,false);a.equal(r.domains.routing.p95LatencyMs,12);a.ok(!Object.hasOwn(r.details[0],"actual"));
});
test("set vs ordered evaluation and malformed result validation",()=>{
 const cases=[{id:"x",domain:"retrieval",kind:"set",expected:["a","b"]},{id:"y",domain:"retrieval",kind:"ordered",expected:["a","b"]}];
 const r=evaluate(cases,[{id:"x",actual:["b","a"]},{id:"y",actual:["b","a"]}]);
 a.equal(r.domains.retrieval.passed,1);a.equal(r.domains.retrieval.failed,1);
 a.throws(()=>evaluate(cases,[{id:"z",actual:1}]));a.throws(()=>evaluate(cases,[{id:"x",actual:1,latencyMs:-1}]));
 a.throws(()=>evaluate([cases[0],cases[0]],[]));
});
test("reference model satisfies bounded safety and mutant is killed",()=>{
 a.equal(modelCheck().passed,true);
 const m=modelCheck({mutant:true});a.equal(m.passed,false);a.deepEqual(m.counterexample,["execute"]);
});
test("model property holds at all allowed small depths",()=>{
 for(let depth=1;depth<=12;depth++)a.equal(modelCheck({depth}).passed,true);
});
