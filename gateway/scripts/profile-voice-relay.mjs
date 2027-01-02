// Offline A/B relay fixture only. No provider key, network, billing or
// Netlify service call. Use an actual repository revision as the baseline.
import {execFileSync} from "node:child_process";
import {randomUUID} from "node:crypto";
import {writeFile,unlink} from "node:fs/promises";
import {fileURLToPath} from "node:url";
import assert from "node:assert/strict";
import Auth from "../netlify/functions/lib/aksara-auth.js";
import Ilmu from "../netlify/functions/lib/aksara-ilmu.js";

const base=process.argv[2];
if(!base||!/^[a-f0-9]{7,40}$/i.test(base))throw new Error("Supply a literal Git commit SHA.");
const root=fileURLToPath(new URL("../../",import.meta.url));
const baselineUrl=new URL("../netlify/server/.voice-profile-baseline-"+randomUUID()+".mjs",import.meta.url);
const source=execFileSync("git",["show",base+":gateway/netlify/server/voice.mjs"],{cwd:root});
await writeFile(baselineUrl,source,{flag:"wx"});
try{
 const {handleTts:baseline}=await import(baselineUrl.href);
 const {handleTts:candidate}=await import("../netlify/server/voice.mjs");
 process.env.AKSARA_GATEWAY_CONTEXT="test";
 const env={ILMU_API_KEY:"offline-fixture",AKSARA_AUTH_MODE:"enforce",AKSARA_AUTH_SECRET:"offline-profile-secret-at-least-32-bytes",AKSARA_V5_GLOBAL_GUARD:"false"};
 const token=Auth.mint(env).token;
 const samples=60,frameBytes=3840,frameCount=60; // 40ms frames, 2.4s PCM48 at pace not simulated here.
 const pcm=Buffer.alloc(frameBytes,17),audio=pcm.toString("base64"),encoder=new TextEncoder();
 const sse=frame=>encoder.encode("data: "+JSON.stringify(frame)+"\n\n");
 const upstreamAudio=sse({type:"speech.audio.delta",audio});
 const durations={baseline:[],candidate:[]};
 const quantile=(values,q)=>values.toSorted((a,b)=>a-b)[Math.min(values.length-1,Math.ceil(values.length*q)-1)];
 const metrics=values=>({p50Ms:quantile(values,.5),p95Ms:quantile(values,.95),maxMs:Math.max(...values)});
 async function trial(handler,i){
  const language=["ms","en","zh"][i%3],text="Aksara. ".repeat(15),requestedCharacters=[...text].length;
  let posts=0,settled=0;
  const work=[];
  const request=new Request("https://aksara-native-gateway.netlify.app/api/aksara-voice-tts",{method:"POST",headers:{"X-Aksara-Installation":token,"Content-Type":"application/json"},body:JSON.stringify({text,language})});
  const begin=performance.now();
  const response=await handler(request,{ip:"203.0.113.42",waitUntil(p){work.push(p);}},{env,throttle:()=>false,
   reserve:async(model,units)=>({model,amount:Ilmu.speechCost(model,units),charged:true}),
   settle:async()=>settled++,fetchImpl:async(url,opts)=>{
    posts++;assert.equal(url,"https://api.ilmu.ai/v1/audio/speech");
    assert.equal(JSON.parse(opts.body).language,language);
    let n=0;
    return new Response(new ReadableStream({pull(c){if(n++<frameCount)c.enqueue(upstreamAudio);else{c.enqueue(sse({type:"speech.audio.done",usage:{input_characters:requestedCharacters}}));c.close();}}}),{headers:{"Content-Type":"text/event-stream"}});
   }});
  const reader=response.body.getReader(),decoder=new TextDecoder();
  let first=null,terminal=null,frames=0,valid=true;
  for(;;){
   const row=await reader.read();if(row.done)break;
   const event=JSON.parse(decoder.decode(row.value));
   if(event.type==="audio"){first??=performance.now()-begin;frames++;valid&&=event.audio===audio;}
   if(event.type==="done")terminal=event;
  }
  await Promise.all(work);
  const total=performance.now()-begin;
  assert.equal(posts,1);assert.equal(settled,1);assert.equal(frames,frameCount);assert.equal(valid,true);
  assert.equal(terminal.characters,requestedCharacters);
  return {first,total};
 }
 // Warm both, then alternate order for paired measurements.
 for(let i=0;i<8;i++){await trial(baseline,i);await trial(candidate,i);}
 for(let i=0;i<samples;i++){
  for(const [key,handler] of i%2?[["candidate",candidate],["baseline",baseline]]:[["baseline",baseline],["candidate",candidate]])
   durations[key].push(await trial(handler,i));
 }
 console.log(JSON.stringify({baseline:base,method:"direct actual handleTts, paired alternating order; in-memory auth/ledger/upstream frame fixture, no network or realtime pacing; first received NDJSON audio, not speaker latency",samples,frameBytes,frameCount,
  timing:Object.fromEntries(Object.entries(durations).map(([key,rows])=>[key,{firstPcm:metrics(rows.map(x=>x.first)),complete:metrics(rows.map(x=>x.total))}])),
  unchanged:{audioBytes:frameBytes*frameCount,providerPostsPerTurn:1,settlementsPerTurn:1},
  alignedPcmDecodeCallsPerTurn:{baseline:frameCount,candidate:0},base64ReencodeCallsPerTurn:{baseline:frameCount*2,candidate:0}},null,2));
}finally{await unlink(baselineUrl);}
