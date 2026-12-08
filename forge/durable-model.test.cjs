"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {initial,transition,check}=require("./durable-model.cjs");
test("durable reference protocol reaches a finite fixed point without safety violations",()=>{
  const report=check();
  a.equal(report.passed,true);a.equal(report.exhaustiveWithinModel,true);
  a.ok(report.states>20);a.equal(report.transitions,report.states*8);
});
test("crash/recovery invalidates the former owner and accepts the new owner",()=>{
  let s=initial();
  for(const event of ["approve","claim","crash","recover","claim"])s=transition(s,event);
  a.equal(s.owner,2);a.equal(s.phase,"running");
  a.deepEqual(transition(s,"finish-1"),s);
  s=transition(s,"finish-2");
  a.equal(s.phase,"done");a.equal(s.finals,1);
  a.deepEqual(transition(s,"finish-2"),s);
});
test("cancel and revoke stop pending completion",()=>{
  for(const event of ["cancel","revoke"]){
    let s=initial();
    for(const e of ["approve","claim",event])s=transition(s,e);
    a.deepEqual(transition(s,"finish-1"),s);
    a.equal(s.finals,0);
  }
});
test("three intentionally broken protocols produce concrete counterexamples",()=>{
  for(const mutant of ["stale-owner","after-cancel","duplicate-final"]){
    const report=check(mutant);a.equal(report.passed,false);a.ok(report.counterexample.length);
  }
});
