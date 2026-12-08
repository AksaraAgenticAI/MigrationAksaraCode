"use strict";
const test=require("node:test"),a=require("node:assert/strict");
const {graphFromSources,projectGraph,components,impact,historyCounts}=require("./analysis.cjs");
const {plan}=require("./forge.cjs");
test("directory path routing accepts documented trailing slash",()=>{a.ok(plan(["gateway/"]).skills.some(s=>s.id==="runtime-security"));a.throws(()=>plan(["../"]));});
test("exact imports, aliases and ambiguous variants",()=>{
 const g=graphFromSources([{path:"a.kt",content:"package p\nclass A\n"},{path:"b.kt",content:"package q\nimport p.A as Alias\nclass B\n"},{path:"c.kt",content:"package p\nclass C\n"},{path:"d.kt",content:"package p\nclass C\n"},{path:"e.kt",content:"package q\nimport p.C\nimport p.*\nclass E\n"}]);
 a.equal(g.edges.length,1);a.equal(g.edges[0].to,"a.kt");a.equal(g.ambiguities.length,1);a.deepEqual(g.ambiguities[0].targets,["c.kt","d.kt"]);
});
test("cycles and reverse transitive impact, including unknown paths",()=>{
 const g={nodes:["a","b","c","d"],edges:[{from:"b",to:"a"},{from:"c",to:"b"},{from:"a",to:"b"}]};
 a.deepEqual(components(g.nodes,g.edges),[["a","b"]]);
 a.deepEqual(impact(g,["a","missing"]).affected,[{path:"b",distance:1},{path:"c",distance:2}]);
 a.deepEqual(impact(g,["missing"]).unknown,["missing"]);
});
test("literal Gradle references are deduplicated",()=>{
 const g=projectGraph([{path:"android-native/app/build.gradle.kts",content:'implementation(project(":engine:voice"))\ntestImplementation(project(":engine:voice"))'}]);
 a.deepEqual(g.edges,[{from:":app",to:":engine:voice",kind:"gradle-project-reference"}]);
});
test("history counts are ordered and preserve internal spaces",()=>{
 a.deepEqual(historyCounts("\na file.kt\0b.kt\0\na file.kt\0"),[{path:"a file.kt",touches:2},{path:"b.kt",touches:1}]);
});

test("router rejects non-string paths predictably",()=>a.throws(()=>plan([null]),/invalid repository path/));
