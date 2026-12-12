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

test("test map links referenced wildcard imports without claiming resolution or including conflicting flavors",()=>{
 const {mapTests}=require("./test-map.cjs");
 const obj=(name)=>({name,kind:"KtObjectDeclaration"});
 const paths=["android-native/app/src/main/A.kt","android-native/app/src/main/B.kt","android-native/app/src/noCortex/C.kt","android-native/app/src/cortex/D.kt","android-native/app/src/main/E.kt"];
 const ast={header,rows:[
  {path:paths[0],package:"alpha",declarations:[obj("Target")]},
  {path:paths[1],package:"beta",declarations:[obj("Target")]},
  {path:paths[2],package:"alpha",declarations:[obj("Variant")]},
  {path:paths[3],package:"alpha",declarations:[obj("Variant")]},
  {path:paths[4],package:"alpha",declarations:[obj("Unused")]}
 ]};
 const t=(name,content)=>({path:"android-native/app/src/cortexTest/"+name+".kt",content});
 const result=mapTests(ast,[
  t("OneTest","package fixture\nimport alpha.*\nfun check() { Target.run(); Variant.run() }"),
  t("BothTest","package fixture\nimport alpha.*\nimport beta.*\nfun check() { Target.run() }"),
  t("ExplicitTest","package fixture\nimport alpha.*\nimport beta.Target\nfun check() { Target.run() }"),
  {path:"gateway/tests/fixture.test.cjs",content:"require('node:test')"}
 ]);
 const one=result.tests.find(x=>x.path.endsWith("/OneTest.kt"));
 a.deepEqual(one.candidates.map(x=>x.source),[paths[3],paths[0]].sort((x,y)=>x.localeCompare(y)));
 a.ok(one.candidates.every(x=>x.reasons.includes("wildcard-import-name-candidate")));
 const both=result.tests.find(x=>x.path.endsWith("/BothTest.kt"));
 a.equal(both.candidates.length,0);a.ok(both.ambiguous.some(x=>x.kind==="wildcard-import"&&x.name==="Target"));
 const explicit=result.tests.find(x=>x.path.endsWith("/ExplicitTest.kt"));
 a.deepEqual(explicit.candidates.map(x=>x.source),[paths[1]]);
 a.deepEqual(result.review.nonKotlinScopeUnmappedTests,["gateway/tests/fixture.test.cjs"]);
 a.ok(result.review.kotlinLinkReviewTests.some(x=>x.endsWith("/BothTest.kt")));
});
