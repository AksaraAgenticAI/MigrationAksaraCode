"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const {normalize}=require("../netlify/functions/lib/aksara-provider-usage");
test("usage is observed and excludes provider credentials and balance",()=>{
 assert.deepEqual(normalize("gemini",{promptTokenCount:2,candidatesTokenCount:3,totalTokenCount:8,apiKey:"private"}),{input:2,output:3,total:8,costUsd:undefined});
 assert.equal(normalize("groq",{prompt_tokens:-1,completion_tokens:"10"}),null);
 assert.equal(normalize("openrouter",{cost:0}).costUsd,0);
});

test("quota accepts bounded provider headers only",()=>{
 const {quota}=require("../netlify/functions/lib/aksara-provider-usage");
 assert.deepEqual(quota(new Headers({"x-ratelimit-remaining-tokens":"80","x-ratelimit-limit-tokens":"100","x-ratelimit-reset-tokens":"7.5s","authorization":"secret"})),{remaining:80,limit:100,reset:"7.5s"});
 assert.equal(quota(new Headers({"x-ratelimit-remaining-tokens":"-1"})),null);
});
