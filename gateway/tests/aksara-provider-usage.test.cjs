"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const {normalize}=require("../netlify/functions/lib/aksara-provider-usage");
test("usage is observed and excludes provider credentials and balance",()=>{
 assert.deepEqual(normalize("gemini",{promptTokenCount:2,candidatesTokenCount:3,totalTokenCount:8,apiKey:"private"}),{input:2,output:3,total:8,costUsd:undefined});
 assert.equal(normalize("groq",{prompt_tokens:-1,completion_tokens:"10"}),null);
 assert.equal(normalize("openrouter",{cost:0}).costUsd,0);
});
