"use strict";
// Public, synthetic smoke requests only. No credentials, chat history or user data.
const base="https://aksara-native-gateway.netlify.app";
const origin=base;
const assert=require("node:assert/strict"),crypto=require("node:crypto");
const Device=require("../gateway/netlify/functions/lib/aksara-device");
const expectedIdentity=require("../gateway/netlify/functions/aksara-shared-brain").REVISION;
const contractOnly=process.argv.includes("--contract-only");
const providers=[...require("../gateway/netlify/functions/aksara-adaptive-mesh").CHAT_PROVIDERS];
const plan=(purpose)=>({purpose,task:purpose==="health"?"health":"general",effort:"low",providers,search:false,url:false,private:false});
let device=null;
const pair=()=>{const {privateKey,publicKey}=crypto.generateKeyPairSync("ec",{namedCurve:"P-256"}),spki=publicKey.export({type:"spki",format:"der"});return {privateKey,encoded:spki.toString("base64url"),id:Device.hash(spki)};};
const sign=(key,text)=>crypto.sign("sha256",Buffer.from(text),key.privateKey).toString("base64url");
/** Registers this run like a new phone, with keys that end with the process. */
async function register(){
 const key=pair(),session=pair(),step=async body=>JSON.parse((await post("aksara-installation",body)).body);
 const {challenge,mode}=await step({action:"challenge"});
 if(mode==="off")return;
 const {token}=await step({action:"enroll",challenge,key:key.encoded,session:session.encoded,signature:sign(key,Device.statement("enroll",challenge,key.id,session.id))});
 assert.match(String(token),/^v2\./,"The gateway gave no access token");
 device={token,session};console.log("Automatic registration verified");
}
function proof(path,body){
 if(!device)return {};
 const at=String(Math.floor(Date.now()/1000)),nonce=crypto.randomBytes(16).toString("base64url"),{token,session}=device;
 return {"X-Aksara-Installation":token,"X-Aksara-Proof":["p1",session.encoded,at,nonce,sign(session,Device.requestStatement({method:"POST",path,token,at,nonce,body}))].join(".")};
}
async function post(path,payload){
 const sent=JSON.stringify(payload);
 const response=await fetch(base+"/.netlify/functions/"+path,{method:"POST",headers:{"Content-Type":"application/json","Origin":origin,...proof("/.netlify/functions/"+path,sent)},body:sent,signal:AbortSignal.timeout(34000),redirect:"error"});
 const body=await response.text();
 if(!response.ok){
  let data={};try{data=JSON.parse(body);}catch(_){}
  const known=["NATIVE_MAINTENANCE","NATIVE_PROVIDER_UNAVAILABLE","NATIVE_PROVIDER_RATE_LIMIT","NATIVE_SHARED_GUARD_UNAVAILABLE","NATIVE_SHARED_RATE_LIMIT","NATIVE_INGRESS_RATE_LIMIT","NATIVE_UNAVAILABLE","STREAM_INTERRUPTED"];
  const code=known.includes(data.code)?data.code:"unclassified";
  const attempts=Array.isArray(data.attempts)?data.attempts.slice(0,16).map(a=>({provider:providers.includes(a.provider)?a.provider:"other",status:Number(a.status)||0})):[];
  console.error(JSON.stringify({http:response.status,code,attempts,retryAfterSeconds:Math.max(0,Number(data.retryAfterSeconds)||0)}));
 }
 assert.ok(response.ok,path+" HTTP "+response.status);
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
 assert.equal(health.nativePatch,"adaptive-mesh-v1-v5","Native contextual routing patch not yet deployed");
 assert.equal(health.identityRevision,expectedIdentity,"Native shared identity revision not yet deployed");
 assert.equal(health.providerHealthRevision,3,"Unknown provider health contract");
 assert.equal(health.nativeParityRevision,3);
 assert.equal(health.postForgeRepairRevision,1,"Post-Forge gateway repair not yet deployed");
 assert.equal(health.installationAuth?.configured,true,"Installation authentication is not configured on the gateway");
 assert.ok(Array.isArray(health.freeModels?.models),"OpenRouter catalogue contract missing");
 assert.ok(Array.isArray(health.providers),"Provider health contract missing");
 await register();
 // Shows that the deployed gateway accepts a proof over the address and body it really receives, which a unit test cannot.
 if(device)assert.ok(JSON.parse((await post("aksara-native-chat",{nativeProtocol:1,nativePlan:plan("health"),providerStatus:true})).body).installationAuth?.recognised,"The gateway does not recognise a registered phone");
 if(contractOnly){console.log("Native gateway release contract verified");return;}
 assert.ok(health.providers.some(p=>["ready","online"].includes(p.status)),"No configured provider");
 console.log("Native health: "+health.providers.map(p=>p.id+":"+p.status).join(", "));
 const payload={nativeProtocol:1,nativePlan:plan("chat"),question:"Balas tepat dengan teks AKSARA_NATIVE_OK sahaja.",history:[],memoryNotes:"",summary:"",thoughtMode:"cahaya",contextFallback:false};
 checkReply(JSON.parse((await post("aksara-native-chat",payload)).body));
 const stream=await post("aksara-native-stream",{...payload,contextFallback:true,nativePlan:{...payload.nativePlan,private:true,contextFallback:true,reasoning:"continuity"},history:[{role:"user",content:"Ujian sintetik Kotlin."},{role:"assistant",content:"Coroutines."}]});
 assert.match(stream.contentType,/application\/x-ndjson/i);
 const frames=stream.body.trim().split(/\r?\n/).filter(Boolean).map(JSON.parse);
 assert.equal(frames[0]?.type,"start");
 assert.ok(!frames.some(f=>f.type==="error"),"Native stream reported error");
 assert.equal(frames.filter(f=>f.type==="done").length,1);
 checkReply(frames.find(f=>f.type==="done"));
 console.log("Native NDJSON done verified; delta frames="+frames.filter(f=>f.type==="delta").length);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
