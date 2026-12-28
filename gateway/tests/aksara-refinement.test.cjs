"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const Analysis=require("../netlify/functions/aksara-native-analysis-v5");
const {readSSE}=require("../netlify/functions/lib/aksara-transport");
const Prompt=require("../netlify/functions/lib/native-prompt");

test("evidence excerpt keeps first tied sentence, skips cited and unrelated text, and reuses sentence terms",t=>{
 const first="Kotlin coroutine concurrency manages structured cancellation under laboratory conditions. ";
 const second="Kotlin coroutine concurrency manages structured cancellation under production conditions.";
 const extract=first+second,ref={url:"https://example.org/a",title:"Source",extract};
 const original=String.prototype.match;
 let tokenizations=0;
 t.mock.method(String.prototype,"match",function(pattern){
  if(pattern?.source===String.raw`[\p{L}\p{N}]{3,}`&&String(this)===first.trim().toLowerCase())tokenizations++;
  return original.call(this,pattern);
 });
 const answer=[
  "Kotlin coroutine concurrency manages structured cancellation.",
  "Structured cancellation manages Kotlin coroutine concurrency.",
  "Kotlin coroutine concurrency manages structured cancellation https://example.org/a.",
  "The moon shines brightly above the silver ocean."
 ].join("\n");
 const result=Analysis.graph(answer,[ref]);
 assert.equal(result.claims[0].edges[0].evidenceExcerpt,first.trim());
 assert.equal(result.claims[1].edges[0].evidenceExcerpt,first.trim());
 assert.equal(result.claims[2].edges[0].relation,"cited");
 assert.equal(result.claims[2].edges[0].evidenceExcerpt,"");
 assert.equal(result.claims[3].edges.length,0);
 // Once for excerpt selection, once for the separate conflict-candidate calculation.
 assert.equal(tokenizations,2);
});

test("a reused Malaysia clock formatter still reflects each request's instant",t=>{
 const original=Intl.DateTimeFormat,options={timeZone:"Asia/Kuala_Lumpur",weekday:"long",year:"numeric",month:"long",day:"numeric",hour:"2-digit",minute:"2-digit",hour12:false};
 const formatter=new original("ms-MY",options);
 const before=new Date("2026-12-31T15:59:00Z"),after=new Date("2026-12-31T16:01:00Z");
 t.mock.timers.enable({apis:["Date"],now:before});
 let constructed=0;
 t.mock.method(Intl,"DateTimeFormat",function(...args){constructed++;return new original(...args);});
 const r={purpose:"chat",task:"general",format:"default",effort:"low",history:[],notes:"",summary:"",episode:"",knowledgeIds:[],q:"hai"};
 assert.ok(Prompt.systemFor(r).includes(formatter.format(before)));
 t.mock.timers.setTime(after.getTime());
 assert.ok(Prompt.systemFor(r).includes(formatter.format(after)));
 assert.equal(constructed,1);
});

function stream(bytes,size){
 let offset=0;
 return new ReadableStream({pull(c){
  if(offset===bytes.length)c.close();
  else{const end=Math.min(bytes.length,offset+size);c.enqueue(bytes.subarray(offset,end));offset=end;}
 }});
}
test("fragmented SSE carries large Unicode frames and mixed delimiters without loss",async()=>{
 const first={text:"🌷".repeat(32768)},second={text:"selesai"};
 const bytes=new TextEncoder().encode("data: "+JSON.stringify(first)+"\r\n\n"+"data: "+JSON.stringify(second)+"\n\r\n"+"data: [DONE]\r\n\r\n");
 for(const size of [127,128,1023,8192,bytes.length]){
  const result=[];
  assert.equal(await readSSE(stream(bytes,size),row=>result.push(row)),true);
  assert.deepEqual(result,[first,second]);
 }
});
test("fragmented SSE still rejects an unfinished frame over its existing buffer bound",async()=>{
 const bytes=new TextEncoder().encode("data: "+ "x".repeat(1000000));
 await assert.rejects(readSSE(stream(bytes,16384),()=>assert.fail("not a complete frame")),/too long|melebihi had/);
});
test("every SSE separator can be cut at any byte, including the last CRLF newline",async()=>{
 for(const separator of ["\n\n","\r\n\n","\n\r\n","\r\n\r\n"]){
  const bytes=new TextEncoder().encode('data: {"a":1}'+separator+"data: [DONE]"+separator);
  for(let cut=1;cut<bytes.length;cut++){
   const rows=[],parts=[bytes.subarray(0,cut),bytes.subarray(cut)];
   const body=new ReadableStream({pull(c){parts.length?c.enqueue(parts.shift()):c.close();}});
   assert.equal(await readSSE(body,row=>rows.push(row)),true,JSON.stringify(separator)+" at "+cut);
   assert.deepEqual(rows,[{a:1}]);
  }
 }
});
