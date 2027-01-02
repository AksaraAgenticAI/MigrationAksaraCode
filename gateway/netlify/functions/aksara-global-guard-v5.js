"use strict";
/*
 * Atomic per-client rate guard using a Redis-compatible REST EVAL endpoint.
 * Active by default whenever the shared store is configured (AKSARA_V5_REDIS_REST_URL);
 * AKSARA_V5_GLOBAL_GUARD=false opts out and =true makes a missing/invalid store a hard error.
 * Unlike Netlify Blobs this is cross-instance atomic. The client key is an installation id
 * when the caller presented a valid installation token, otherwise the IP address.
 * No raw identifier, prompt, image or chat history is stored; only a salted HMAC key.
 */
const crypto=require("node:crypto");
const LUA="local n=redis.call('INCR',KEYS[1]);if n==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end;return n";
function fail(status,message,retryAfterSeconds=60){
 return Object.assign(new Error(message),{status,retryAfterSeconds});
}
function active(env=process.env){
 const flag=String(env.AKSARA_V5_GLOBAL_GUARD||"").toLowerCase();
 return flag==="true"||(flag!=="false"&&Boolean(env.AKSARA_V5_REDIS_REST_URL));
}
function config(env=process.env){
 if(!active(env))return {enabled:false};
 // Implicit activation must not take the gateway down because of a half-configured store.
 if(String(env.AKSARA_V5_GLOBAL_GUARD||"").toLowerCase()!=="true"){
  try{return configStrict(env);}catch(_){return {enabled:false,misconfigured:true};}
 }
 return configStrict(env);
}
function configStrict(env){
 const endpoint=String(env.AKSARA_V5_REDIS_REST_URL||"");
 let url;try{url=new URL(endpoint);}catch(_){throw fail(503,"Invalid shared guard URL");}
 // Guard must never become an arbitrary outbound proxy.
 if(url.protocol!=="https:"||!/^([a-z0-9-]+\.)*upstash\.io$/i.test(url.hostname)||url.username||url.password||url.search)
  throw fail(503,"Shared guard URL not allowed");
 const secret=String(env.AKSARA_V5_REDIS_REST_TOKEN||"");
 const salt=String(env.AKSARA_V5_RATE_SALT||"");
 if(secret.length<12||salt.length<24)throw fail(503,"Shared guard secrets missing");
 const n=Number(env.AKSARA_V5_PER_MINUTE||"12"),d=Number(env.AKSARA_V5_PER_DAY||"0");
 return {enabled:true,url:url.origin,secret,salt,limit:Number.isFinite(n)?Math.max(1,Math.min(100,Math.floor(n))):12,
  daily:Number.isFinite(d)?Math.max(0,Math.min(100000,Math.floor(d))):0};
}
async function reserve({ip,purpose="chat",env=process.env,fetchImpl=fetch,now=Date.now(),signal}={}){
 const cfg=config(env);
 if(!cfg.enabled)return {enabled:false};
 if(typeof ip!=="string"||!ip||ip==="unknown")throw fail(503,"Trusted client IP missing");
 const bucket=Math.floor(now/60000),ttl=125;
 const hash=crypto.createHmac("sha256",cfg.salt).update(ip).digest("hex").slice(0,40);
 const lane=purpose==="chat"?"chat":purpose==="voice"?"voice":purpose==="health"?"health":"aux";
 // Voice reading can synthesize each sentence without blocking ordinary chat.
 // An explicit operator request cap is still authoritative (never raise it).
 const voiceLimit=env.AKSARA_V5_PER_MINUTE?Math.min(60,cfg.limit):60;
 const limit=lane==="chat"?cfg.limit:lane==="voice"?voiceLimit:Math.min(cfg.limit,lane==="health"?3:4);
 const key="aksara:v5:minute:"+bucket+":"+hash+(lane==="chat"?"":":"+lane);
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),800);
 if(signal?.aborted){clearTimeout(timer);throw fail(499,"Aborted");}
 const onAbort=()=>controller.abort();signal?.addEventListener?.("abort",onAbort,{once:true});
 try{
  const hit=async(key,ttlSeconds)=>{
   const response=await fetchImpl(cfg.url,{method:"POST",headers:{"Authorization":"Bearer "+cfg.secret,"Content-Type":"application/json"},
    body:JSON.stringify(["EVAL",LUA,"1",key,String(ttlSeconds)]),signal:controller.signal});
   if(!response.ok)throw fail(503,"Shared guard unavailable");
   const body=await response.json(),number=Number(body?.result);
   if(!Number.isFinite(number)||number<1)throw fail(503,"Invalid shared guard response");
   return number;
  };
  if(await hit(key,ttl)>limit)throw fail(429,"Shared guard rate exceeded",Math.max(1,60-Math.floor((now%60000)/1000)));
  // Optional daily allowance per client for operator-funded chat; 0 disables it.
  if((lane==="chat"||lane==="voice")&&cfg.daily>0){
   const day=Math.floor(now/86400000);
   if(await hit("aksara:v5:day:"+day+":"+hash,90000)>cfg.daily)throw fail(429,"Daily allowance exceeded",3600);
  }
  return {enabled:true,allowed:true,scope:"shared_redis_atomic",limit};
 }catch(e){if(e.status)throw e;throw fail(503,"Shared guard timed out");}
 finally{clearTimeout(timer);signal?.removeEventListener?.("abort",onAbort);}
}
/** True when [value] is seen for the first time in [ttlSeconds], across all instances. Without the optional store, or while it does not
 * answer, the caller's own memory decides alone. */
async function claim(value,ttlSeconds,{env=process.env,fetchImpl=fetch,signal}={}){
 let cfg;try{cfg=config(env);}catch(_){return true;}
 if(!cfg.enabled)return true;
 const key="aksara:v5:once:"+crypto.createHmac("sha256",cfg.salt).update(value).digest("hex").slice(0,40);
 try{
  const response=await fetchImpl(cfg.url,{method:"POST",headers:{"Authorization":"Bearer "+cfg.secret,"Content-Type":"application/json"},
   body:JSON.stringify(["SET",key,"1","NX","EX",String(ttlSeconds)]),signal:signal?AbortSignal.any([signal,AbortSignal.timeout(800)]):AbortSignal.timeout(800)});
  const body=response.ok?await response.json():null;
  return !body||body.result!==null;
 }catch(_){return true;}
}
module.exports={active,config,reserve,claim};
