"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {execute,validate}=require("./eval-runner.cjs");
const cases=require("./evaluation-cases.json");
const config={split:"development",maxCalls:4,timeoutMs:1000,provider:"fixture",model:"fixture"};
test("dataset shape and distinct split identifiers",()=>{
 a.equal(validate(cases).length,8);
 a.equal(new Set(cases.map(c=>c.id)).size,8);
});
test("adapter receives only selected prompts and never expected answers",()=>{
 const seen=[];
 const report=execute(cases,"fixture",config,(_,input)=>{
   a.equal(Object.hasOwn(input,"expected"),false);
   seen.push(input.id);
   return {actual:cases.find(c=>c.id===input.id).expected};
 });
 a.equal(report.complete,true);a.equal(report.attempted,4);
 a.equal(seen.length,4);a.ok(seen.every(id=>id.endsWith("01")));
 a.ok(Object.values(report.domains).every(d=>d.passRate===1));
});
test("insufficient budget makes no adapter calls",()=>{
 let calls=0;
 a.throws(()=>execute(cases,"fixture",{...config,maxCalls:3},()=>{calls++;}),/budget/);
 a.equal(calls,0);
});
test("adapter failure is missing evidence and raw response is not retained",()=>{
 const report=execute(cases,"fixture",config,()=>{throw Error("sensitive fixture");});
 a.equal(report.complete,false);a.equal(report.errors.length,4);
 a.ok(!JSON.stringify(report).includes("sensitive fixture"));
 a.ok(Object.values(report.domains).every(d=>d.coverage===0));
});
