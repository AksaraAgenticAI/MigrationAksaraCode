"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {parseAst,buildIndex}=require("./symbol-index.cjs");
const header={commit:"a".repeat(40),parser:"fixture"};
const fn=(name,offset)=>({name,offset,kind:"KtNamedFunction",startOffset:offset-1,endOffset:offset+10,branchSites:1});
const row=(path,declarations,callSites=[])=>({path,package:"p",syntaxErrors:0,declarations,callSites});
const call=(callee,ownerOffset,offset)=>({callee,ownerOffset,offset});
const input=rows=>[header,...rows].map(x=>JSON.stringify(x)).join("\n");
test("separate overload identities and retain uncertainty",()=>{
 const r=buildIndex(parseAst(input([
 row("android-native/app/src/main/A.kt",[fn("send",2),fn("send",20)],[call("helper",2,5),call("send",20,22),call("external",null,35)]),
 row("android-native/app/src/main/B.kt",[fn("helper",3)])
 ])));
 a.equal(r.counts.calls.total,3);a.equal(r.counts.calls.oneNameCandidate,1);a.equal(r.counts.calls.multipleNameCandidates,1);a.equal(r.counts.calls.noNameCandidate,1);
 a.equal(r.uniqueNameCandidateEdges[0].from,"android-native/app/src/main/A.kt#2");a.equal(r.functions.filter(x=>x.name==="send").length,2);
});
test("mutually exclusive flavors are excluded from candidates",()=>{
 const r=buildIndex(parseAst(input([
 row("android-native/app/src/cortex/A.kt",[fn("caller",2)],[call("target",2,5)]),
 row("android-native/app/src/noCortex/B.kt",[fn("target",3)])
 ])));
 a.equal(r.counts.calls.noNameCandidate,1);
});
test("reject duplicate rows, invalid spans and unknown owner",()=>{
 const x=row("android-native/app/src/main/A.kt",[fn("a",2)]);
 a.throws(()=>parseAst(input([x,x])),/invalid AST row/);
 a.throws(()=>parseAst(input([{...x,callSites:[call("b",90,5)]}])),/invalid call owner/);
 a.throws(()=>parseAst(input([{...x,declarations:[{...fn("a",2),endOffset:1}]}])),/invalid function span/);
});
test("rank by measured function span without calling it complexity",()=>{
 const x=row("android-native/app/src/main/A.kt",[fn("a",2),{...fn("b",20),endOffset:200}]);
 const r=buildIndex(parseAst(input([x])));
 a.equal(r.hotspots.largestFunctions[0].name,"b");
});
