"use strict";
// Public, synthetic smoke requests only. No credentials, chat history or user data.
const base="https://native-gateway--shaifulridhwan-penulispuisigayabebas.netlify.app";
const origin="https://shaifulridhwan-penulispuisigayabebas.netlify.app";
const assert=require("node:assert/strict");
const providers=["gemini","groq","workers_ai","openrouter"];
const plan=(purpose)=>({purpose,task:purpose==="health"?"health":"general",effort:"low",providers,search:false,url:false,private:false});
async function post(path,payload){
 const response=await fetch(base+"/.netlify/functions/"+path,{method:"POST",headers:{"Content-Type":"application/json","Origin":origin},body:JSON.stringify(payload),signal:AbortSignal.timeout(34000),redirect:"error"});
 const body=await response.text();
 assert.ok(response.ok,path+" HTTP "+response.status+" "+body.slice(0,250));
 return {body,contentType:response.headers.get("content-type")||""};
}
function checkReply(data){
 assert.equal(data.nativeProtocol,1,"Native protocol mismatch");
 assert.ok(typeof data.reply==="string"&&data.reply.trim().length>0,"Missing reply");
 assert.ok(providers.includes(data.provider),"Missing or unexpected AI provider");
 assert.ok(typeof data.model==="string"&&data.model.length>0,"Missing model attribution");
 assert.match(data.reply,/AKSARA_NATIVE_OK/i,"Synthetic prompt not answered");
 console.log("Native inference verified: "+data.provider+" / "+data.model);
}
(async()=>{
 const health=JSON.parse((await post("aksara-native-chat",{nativeProtocol:1,nativePlan:plan("health"),providerStatus:true})).body);
 assert.equal(health.nativeProtocol,1);
 assert.equal(health.nativeCore,true);
 if(process.env.AKSARA_REQUIRE_NATIVE_REVISION)assert.equal(health.nativeRevision,Number(process.env.AKSARA_REQUIRE_NATIVE_REVISION),"Native revision not yet deployed");
 assert.equal(health.nativePatch,"context-routing-v5.7","Native contextual routing patch not yet deployed");
 assert.equal(health.identityRevision,2);
 assert.ok([2,3].includes(health.providerHealthRevision),"Unknown provider health contract");
 if(health.providerHealthRevision<3)console.warn("Native health V3 not deployed yet; APK compatible, Gemini health fix requires gateway deploy.");
 assert.equal(health.nativeParityRevision,3);
 assert.ok(Array.isArray(health.freeModels?.models),"OpenRouter catalogue contract missing");
 assert.ok(Array.isArray(health.providers)&&health.providers.some(p=>["ready","online"].includes(p.status)),"No configured provider");
 console.log("Native health: "+health.providers.map(p=>p.id+":"+p.status).join(", "));
 const payload={nativeProtocol:1,nativePlan:plan("chat"),question:"Balas tepat dengan teks AKSARA_NATIVE_OK sahaja.",history:[],memoryNotes:"",summary:"",thoughtMode:"cahaya",contextFallback:false,mediaFallback:false};
 checkReply(JSON.parse((await post("aksara-native-chat",payload)).body));
 const stream=await post("aksara-native-stream",{...payload,contextFallback:true,nativePlan:{...payload.nativePlan,private:true,contextFallback:true,reasoning:"continuity"},history:[{role:"user",content:"Ujian sintetik Kotlin."},{role:"assistant",content:"Coroutines."}]});
 assert.match(stream.contentType,/application\/x-ndjson/i);
 const frames=stream.body.trim().split(/\r?\n/).filter(Boolean).map(JSON.parse);
 assert.equal(frames[0]?.type,"start");
 assert.ok(!frames.some(f=>f.type==="error"),"Native stream reported error: "+JSON.stringify(frames.find(f=>f.type==="error")||{}));
 assert.equal(frames.filter(f=>f.type==="done").length,1);
 checkReply(frames.find(f=>f.type==="done"));
 console.log("Native NDJSON done verified; delta frames="+frames.filter(f=>f.type==="delta").length);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
