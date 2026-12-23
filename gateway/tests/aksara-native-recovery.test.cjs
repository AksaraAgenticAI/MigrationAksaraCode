"use strict";
// What the gateway does when a provider accepts a chat turn and then gives no usable answer.
const test=require("node:test"),assert=require("node:assert/strict");
const G=require("../netlify/functions/aksara-native-chat");
const revision="00000000-0000-4000-8000-000000000043";
const GROQ="https://api.groq.com/openai/v1/chat/completions",OTHER="https://api.apisfreellm.com/v1/chat/completions";
const MODEL="openai/gpt-oss-120b";
const sse=body=>new Response(body,{headers:{"Content-Type":"text/event-stream"}});
const data=value=>"data: "+(typeof value==="string"?value:JSON.stringify(value))+"\n\n";
const groq=(delta,finish_reason=null)=>data({model:MODEL,choices:[{index:0,delta,finish_reason}]});
const other=()=>sse(data({model:"free-ai",choices:[{index:0,delta:{content:"Jawapan kedua."},finish_reason:"stop"}]})+data("[DONE]"));
const broken=(head="")=>sse(new ReadableStream({start(c){if(head)c.enqueue(new TextEncoder().encode(head));},pull(c){c.error(new TypeError("terminated"));}}));

let key=0;
/** One gateway process: the same credentials share one observed health state, as on a warm function. */
async function scenario(first,{turns=1,providers=["groq","apisfreellm"],signal}={}){
 const names=["AKSARA_FREE_FALLBACKS","AKSARA_UNIFIED_INTENT_ENABLED","AKSARA_DISABLE_AI","AKSARA_DISABLE_TOOLS","AKSARA_V5_GLOBAL_GUARD"];
 const saved=names.map(n=>process.env[n]),fetchBefore=global.fetch,realNow=Date.now,credential="fixture-recovery-"+(++key);
 process.env.AKSARA_FREE_FALLBACKS="true";for(const n of names.slice(1))delete process.env[n];
 // Only the order among unobserved providers depends on the clock; keep Groq first.
 const fixed=Math.floor(realNow()/2)*2+1;let shift=0;
 const results=[];
 try{
  Date.now=()=>fixed+shift;
  for(let turn=0;turn<turns;turn++){
   const posts=[],deltas=[];
   global.fetch=async(url,options)=>{
    posts.push(url===GROQ?"groq":"apisfreellm");
    if(url===GROQ)return first(options,turn);
    assert.equal(url,OTHER);return other();
   };
   const body={nativeProtocol:1,question:"Ceritakan tentang awan.",history:[],equalProviderPool:true,contextFallback:true,nativeIntentRouting:true,webSearchEnabled:false,adaptiveRuntimeContinuity:true,
    nativePlan:{purpose:"chat",task:"general",effort:"low",providers,equalProviderPool:true,contextFallback:true,search:false},
    adaptiveCredentials:{groq:{key:credential,accountId:"",revision}}};
   const response=await G.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":credential},body:JSON.stringify(body),signal,
    streamDeadline:Date.now()+45000,onDelta:text=>deltas.push(text)});
   results.push({status:response.statusCode,body:JSON.parse(response.body),posts,text:deltas.join("")});
   shift+=2000;
  }
  return results;
 }finally{global.fetch=fetchBefore;Date.now=realNow;names.forEach((n,i)=>saved[i]===undefined?delete process.env[n]:process.env[n]=saved[i]);}
}

const unusable={
 "an empty body":()=>sse(""),
 "an immediate end of stream":()=>sse(": keep-alive\n\n"),
 "only the terminal marker":()=>sse(data("[DONE]")),
 "a finish reason without text":()=>sse(groq({},"stop")+data("[DONE]")),
 "reasoning without an answer":()=>sse(groq({reasoning:"private"})+groq({reasoning:" work"},"stop")+data("[DONE]")),
 "reasoning that spent the whole output allowance":()=>sse(groq({reasoning:"private"})+groq({},"length")+data("[DONE]")),
 "an error reported inside the stream":()=>sse(data({error:{code:503,message:"no upstream"}})),
 "a frame that is not JSON":()=>sse("data: {broken\n\n"),
 "a buffered reply that is not JSON":()=>new Response("<html>",{headers:{"Content-Type":"application/json"}}),
 "a buffered reply without text":()=>Response.json({model:MODEL,choices:[{index:0,message:{content:""},finish_reason:"stop"}]}),
};
for(const [name,reply] of Object.entries(unusable))test("another provider answers the same turn after "+name,async()=>{
 const [turn]=await scenario(reply);
 assert.equal(turn.status,200,JSON.stringify(turn).slice(0,900));
 assert.equal(turn.posts.at(-1),"apisfreellm");assert.equal(turn.posts.filter(p=>p==="apisfreellm").length,1);
 assert.equal(turn.body.reply,"Jawapan kedua.");assert.equal(turn.text,"Jawapan kedua.","only one answer is shown");
 assert.equal(turn.body.fallbackUsed,true);
});
for(const status of [429,500,502,503,504])test("another provider answers the same turn after HTTP "+status,async()=>{
 const [turn]=await scenario(()=>Response.json({error:{message:"refused"}},{status}));
 assert.equal(turn.status,200,JSON.stringify(turn.body));assert.deepEqual(turn.posts,["groq","apisfreellm"]);
 assert.equal(turn.text,"Jawapan kedua.");
});

test("a connection that breaks before any text is not repeated, and Retry asks another provider",async()=>{
 const [first,retry]=await scenario(()=>broken(),{turns:2});
 assert.equal(first.status,502);assert.equal(first.body.code,"STREAM_INTERRUPTED");assert.equal(first.body.interruption,"upstream");
 assert.deepEqual(first.posts,["groq"],"the accepted request may still be running");assert.equal(first.text,"");
 assert.equal(retry.status,200);assert.deepEqual(retry.posts,["apisfreellm"],"the provider that just failed is not asked again");
});
test("Retry after a provider refused does not start with that provider",async()=>{
 const [,retry]=await scenario(()=>Response.json({error:{message:"busy"}},{status:503}),{turns:2});
 assert.deepEqual(retry.posts,["apisfreellm"]);
});
test("an answer cut after visible text is neither repeated nor finished by another provider",async()=>{
 const [turn]=await scenario(()=>broken(groq({content:"Separuh"})));
 assert.equal(turn.status,502);assert.equal(turn.body.code,"STREAM_INTERRUPTED");
 assert.deepEqual(turn.posts,["groq"]);assert.equal(turn.text,"Separuh");
});
test("an error reported after visible text is not hidden by a second answer",async()=>{
 const [turn]=await scenario(()=>sse(groq({content:"Separuh"})+data({error:{code:503}})));
 assert.equal(turn.status,502);assert.deepEqual(turn.posts,["groq"]);assert.equal(turn.text,"Separuh");
});
test("the terminal marker completes an answer without a finish reason, and a finish reason without the marker does too",async()=>{
 for(const body of [groq({content:"Lengkap."})+data("[DONE]"),groq({content:"Lengkap."})+groq({},"stop")]){
  const [turn]=await scenario(()=>sse(body));
  assert.equal(turn.status,200,JSON.stringify(turn.body));assert.deepEqual(turn.posts,["groq"]);
  assert.equal(turn.body.reply,"Lengkap.");assert.equal(turn.body.partial,undefined);
 }
});
test("a character split between two network chunks arrives intact",async()=>{
 const bytes=new TextEncoder().encode(groq({content:"Café ✓ 你好"},"stop")+data("[DONE]")),cut=bytes.indexOf(0xe2)+1;
 const [turn]=await scenario(()=>sse(new ReadableStream({start(c){c.enqueue(bytes.slice(0,cut));c.enqueue(bytes.slice(cut));c.close();}})));
 assert.equal(turn.body.reply,"Café ✓ 你好");
});
test("Stop ends the turn and does not count against the provider",async()=>{
 const stop=new AbortController();
 const [turn]=await scenario(options=>sse(new ReadableStream({start(c){options.signal.addEventListener("abort",()=>c.error(options.signal.reason),{once:true});setImmediate(()=>stop.abort());}})),{signal:stop.signal});
 assert.equal(turn.status,499);assert.deepEqual(turn.posts,["groq"]);
});
test("when no provider answers, the refusal is definite so the device can use its own routes",async()=>{
 const [turn]=await scenario(()=>sse(""),{providers:["groq"]});
 assert.equal(turn.status,503);assert.equal(turn.body.code,"NATIVE_PROVIDER_UNAVAILABLE");assert.equal(turn.text,"");
});
