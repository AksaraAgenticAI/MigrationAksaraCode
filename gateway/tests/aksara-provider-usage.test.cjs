"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const {normalize}=require("../netlify/functions/lib/aksara-provider-usage");
test("usage is observed and excludes provider credentials and balance",()=>{
 assert.deepEqual(normalize("gemini",{promptTokenCount:2,candidatesTokenCount:3,totalTokenCount:8,apiKey:"private"}),{input:2,output:3,total:8,costUsd:undefined});
 assert.equal(normalize("groq",{prompt_tokens:-1,completion_tokens:"10"}),null);
 assert.equal(normalize("openrouter",{cost:0}).costUsd,0);
});

test("missing total is unknown even when component counts are present",()=>{
 const usage=normalize("gemini",{promptTokenCount:10,candidatesTokenCount:4,thoughtsTokenCount:3});
 assert.equal(usage.total,undefined);
 assert.equal(usage.reasoning,3);
 assert.equal(normalize("groq",{prompt_tokens:10,completion_tokens:4}).total,undefined);
});

test("quota accepts bounded provider headers only",()=>{
 const {quota}=require("../netlify/functions/lib/aksara-provider-usage");
 assert.deepEqual(quota(new Headers({"x-ratelimit-remaining-tokens":"80","x-ratelimit-limit-tokens":"100","x-ratelimit-reset-tokens":"7.5s","authorization":"secret"})),{remaining:80,limit:100,reset:"7.5s"});
 assert.equal(quota(new Headers({"x-ratelimit-remaining-tokens":"-1"})),null);
});

test("reasoning and cached input are reported independently without inflating totals",()=>{
 assert.deepEqual(normalize("gemini",{promptTokenCount:5983,candidatesTokenCount:42,totalTokenCount:6384,thoughtsTokenCount:359,cachedContentTokenCount:100}),{input:5983,output:42,total:6384,costUsd:undefined,reasoning:359,cachedInput:100});
 assert.deepEqual(normalize("nararouter",{prompt_tokens:10,completion_tokens:5,total_tokens:15,completion_tokens_details:{reasoning_tokens:3},prompt_tokens_details:{cached_tokens:2}}),{input:10,output:5,total:15,costUsd:undefined,reasoning:3,cachedInput:2});
 assert.equal(normalize("groq",{completion_tokens_details:{reasoning_tokens:-1},prompt_tokens_details:{cached_tokens:"10"}}),null);
});

test("function round-trip usage sums complete observations and does not invent missing calls",()=>{
 const {combine}=require("../netlify/functions/lib/aksara-provider-usage");
 const a={promptTokenCount:10,candidatesTokenCount:4,totalTokenCount:16,thoughtsTokenCount:2};
 const b={promptTokenCount:20,candidatesTokenCount:5,totalTokenCount:28,thoughtsTokenCount:3};
 assert.deepEqual(combine("gemini",[a,b]),{calls:2,reportedCalls:2,input:30,output:9,total:44,reasoning:5});
 assert.deepEqual(combine("gemini",[a,null]),{calls:2,reportedCalls:1});
 assert.deepEqual(combine("groq",[null,null]),{calls:2,reportedCalls:0});
});
