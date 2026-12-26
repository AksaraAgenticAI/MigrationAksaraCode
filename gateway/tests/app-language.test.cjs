"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const Language=require("../netlify/functions/lib/app-language");
const chat=require("../netlify/functions/aksara-native-chat");
const report=require("../netlify/functions/aksara-report-issue");
const error=async(handler,headers)=>JSON.parse((await handler({httpMethod:"POST",headers,body:"{"})).body).error;

test("the gateway answers an English app in English, a Malay one and an older one in Malay",async()=>{
 for(const handler of [chat.handler,report.handler]){
  assert.equal(await error(handler,{"accept-language":"en"}),"The JSON is not valid.");
  assert.equal(await error(handler,{"Accept-Language":"ms"}),"JSON tidak sah.");
  assert.equal(await error(handler,{}),"JSON tidak sah.");
 }
});
test("two requests at the same time keep their own language",async()=>{
 const later=headers=>Language.inLanguage(headers,async()=>{await new Promise(r=>setTimeout(r,5));return Language.say("en","ms");});
 assert.deepEqual(await Promise.all([later({"accept-language":"en-MY"}),later({"accept-language":"ms"}),later(new Headers({"accept-language":"en"}))]),["en","ms","en"]);
 assert.equal(Language.say("en","ms"),"ms");
});
test("the stream reads the language too",async()=>{
 const {default:stream}=await import("../netlify/functions/aksara-native-stream.mjs");
 const refused=async language=>(await (await stream(new Request("https://example.test/",{headers:{"accept-language":language}}))).json()).error;
 assert.equal(await refused("en"),"Use POST.");assert.equal(await refused("ms"),"Gunakan POST.");
});
test("every error a handler returns has both languages",()=>{
 const root=path.join(__dirname,"../netlify/functions");
 const malay=/\b(tidak|belum|gagal|sila|semula|terlalu|dibenarkan|sahaja|tak|dah)\b/i;
 const left=[];
 for(const name of fs.readdirSync(root,{recursive:true}).filter(f=>/\.m?js$/.test(f)))
  fs.readFileSync(path.join(root,name),"utf8").split("\n").forEach((line,i)=>{
   for(const m of line.matchAll(/(?:error:|fail\(\d+,|Error\()\s*(["'])(.*?)\1/g))if(malay.test(m[2]))left.push(`${name}:${i+1} ${m[2]}`);
  });
 assert.deepEqual(left,[]);
});
