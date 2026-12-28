"use strict";
// What a provider wrote is what the gateway delivers: whatever the language, however the bytes were split.
const test=require("node:test"),assert=require("node:assert/strict");
const Router=require("../netlify/functions/aksara-native-provider-router");
const Gemini=require("../netlify/functions/lib/native-gemini");
const Intent=require("../netlify/functions/aksara-native-intent");
const {readSSE,visibleContent}=require("../netlify/functions/lib/aksara-transport");
const {cases}=require("../../contracts/multilingual-text.json");
const MODEL="free-ai";
const pieces={
 "one UTF-16 unit at a time":text=>text.split(""),
 "seven units at a time":text=>text.match(/[\s\S]{1,7}/g),
 "in one piece":text=>[text]
};
const bytes=(body,size)=>new Response(new ReadableStream({start(c){const all=new TextEncoder().encode(body);
 for(let i=0;i<all.length;i+=size)c.enqueue(all.subarray(i,i+size));c.close();}}),{headers:{"Content-Type":"text/event-stream"}});
const event=(delta,finish_reason=null)=>"data: "+JSON.stringify({model:MODEL,choices:[{index:0,delta,finish_reason}]})+"\n\n";
const stream=(parts,content=x=>x)=>parts.map(p=>event({content:content(p)})).join("")+event({},"stop")+"data: [DONE]\n\n";

// Each answer is asked a while after the last one, so the local request pace never interferes.
const realNow=Date.now;let shift=0;
async function complete(body,size){
 shift+=5*60000;Date.now=()=>realNow()+shift;
 const saved=global.fetch,env={...process.env},shown=[];
 process.env.AKSARA_FREE_FALLBACKS="true";delete process.env.AKSARA_DISABLE_AI;
 global.fetch=async()=>bytes(body,size);
 try{
  const answer=await Router.complete({system:"s",history:[],question:"q",only:["apisfreellm"],onDelta:t=>shown.push(t),deadline:Date.now()+20000});
  assert.equal(answer.error,undefined,JSON.stringify(answer));
  return {shown:shown.map(t=>JSON.parse(JSON.stringify({type:"delta",text:t})).text).join(""),reply:answer.reply,partial:answer.partial,partialReason:answer.partialReason};
 }finally{global.fetch=saved;process.env=env;Date.now=realNow;}
}
for(const {name,text} of cases)test("an answer arrives unchanged: "+name,async()=>{
 for(const [shape,split] of Object.entries(pieces))for(const size of [1,5,100000]){
  const got=await complete(stream(split(text)),size);
  assert.equal(got.shown,text,shape+", "+size+" bytes per read");
  assert.equal(got.reply,text.trim());
 }
});
test("the unified action stream and Gemini parts keep every character",()=>{
 for(const {text} of cases)for(const split of Object.values(pieces)){
  const openai=Intent.createUnifiedStream("q");
  assert.equal(split(text).map(content=>openai.openAI({content})).join(""),text);
  const gemini=Intent.createUnifiedStream("q");
  assert.equal(split(text).map(part=>gemini.gemini([{text:part},{text:"private",thought:true}])).join(""),text);
 }
});
test("identical consecutive deltas are separate text, not duplicates",async()=>{
 const got=await complete(stream(["ha"," ha"," ha","!","!"]),3);
 assert.equal(got.shown,"ha ha ha!!");
});
test("typed content parts are text, in a stream as in a buffered reply",async()=>{
 const typed=p=>[{type:"thinking",thinking:"private"},{type:"text",text:p}];
 for(const {text} of cases.slice(0,3)){
  const got=await complete(stream(pieces["seven units at a time"](text),typed),11);
  assert.equal(got.shown,text);assert.equal(got.reply,text);
 }
 const unified=Intent.createUnifiedStream("q");
 assert.equal(unified.openAI({content:typed("menya")})+unified.openAI({content:"pu"}),"menyapu");
 assert.equal(visibleContent([{type:"text",text:"sele"},null,{type:"text",text:"pas"}]),"selepas");
 for(const nothing of [null,undefined,7,{text:"x"}])assert.equal(visibleContent(nothing),"");
});

test("provider finish length has a distinct, content-free reason",async()=>{
 const got=await complete(event({content:"A chapter stopped here"})+event({},"length")+"data: [DONE]\n\n",9);
 assert.equal(got.partial,true);
 assert.equal(got.partialReason,"provider_output_limit");
 assert.match(got.reply,/incomplete|belum lengkap/);
});
test("session envelope has a distinct reason and keeps the prefix",async()=>{
 const got=await complete(stream(["x".repeat(40010)]),100000);
 assert.equal(got.partial,true);
 assert.equal(got.partialReason,"session_limit");
 assert.ok(got.shown.startsWith("x"));
});
