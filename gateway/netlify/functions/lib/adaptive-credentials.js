"use strict";
// Request-local credential selection only. No persistence, secret-derived IDs or global env mutation.
const {AsyncLocalStorage}=require("node:async_hooks");
const context=new AsyncLocalStorage();
const names=Object.freeze({gemini:"GEMINI_API_KEY",groq:"GROQ_API_KEY",workers_ai:"CLOUDFLARE_WORKERS_AI_TOKEN",openrouter:"OPENROUTER_API_KEY",sealion:"SEALION_API_KEY",crowllm:"CROWLLM_API_KEY",nararouter:"NARA_API_KEY"});
const validKey=value=>typeof value==="string"&&/^[\x21-\x7e]{8,4096}$/.test(value);
function parse(rows){
 if(!rows||typeof rows!=="object"||Array.isArray(rows)||Object.keys(rows).length>7)throw Error("Invalid credentials");
 const overrides=Object.create(null);
 for(const [id,row] of Object.entries(rows)){
  if(!Object.hasOwn(names,id)||!row||typeof row!=="object"||Array.isArray(row)||
     Object.keys(row).some(k=>!["key","accountId","revision"].includes(k))||!validKey(row.key)||typeof row.revision!=="string"||!/^[a-f0-9-]{36}$/.test(row.revision))throw Error("Invalid credentials");
  const account=row.accountId??"";
  if(typeof account!=="string"||(id==="workers_ai"?!/^[a-f0-9]{32}$/i.test(account):account!==""))throw Error("Invalid account");
  overrides[names[id]]=row.key;
  if(id==="gemini")for(const slot of [2,3,4])overrides["GEMINI_API_KEY_"+slot]="";
  if(id==="workers_ai")overrides.CLOUDFLARE_ACCOUNT_ID=account;
  // The UI requires explicit free-tier confirmation; the existing free-only model policy remains.
  if(id==="groq")overrides.GROQ_FREE_CONFIRMED="true";
 }
 return overrides;
}
function revision(id){return context.getStore()?.revisions[id]||"default";}
function env(){return context.getStore()?.env||process.env;}
// Same existing adapters and state factories, with isolated ephemeral observations for personal requests.
// Requests without personal credentials retain their original warm-instance state.
function scoped(factory){
 const fallback=factory(),slot=Symbol();
 const target=()=>{
  const store=context.getStore();if(!store)return fallback;
  if(!store.states.has(slot))store.states.set(slot,factory());
  return store.states.get(slot);
 };
 return new Proxy(fallback,{
  get(_,key){const value=target()[key];return typeof value==="function"?value.bind(target()):value;},
  set(_,key,value){target()[key]=value;return true;}
 });
}
async function run(event,handler){
 // Keep the ingress size limit before parsing; invalid ordinary payloads use existing error handling.
 if(typeof event.body!=="string"||Buffer.byteLength(event.body)>5400000)return handler(event);
 let payload;try{payload=JSON.parse(event.body);}catch(_){return handler(event);}
 if(!payload||!Object.hasOwn(payload,"adaptiveCredentials"))return handler(event);
 let overrides;try{overrides=parse(payload.adaptiveCredentials);}catch(_){
  return {statusCode:400,headers:{"Content-Type":"application/json","Cache-Control":"no-store"},body:JSON.stringify({nativeProtocol:1,error:"Invalid Adaptive credential configuration."})};
 }
 const rows=payload.adaptiveCredentials;
 delete payload.adaptiveCredentials;
 if(!Object.keys(overrides).length)return handler({...event,body:JSON.stringify(payload)});
 return context.run({env:Object.assign(Object.create(process.env),overrides),revisions:Object.fromEntries(Object.entries(rows).map(([id,row])=>[id,row.revision])),states:new Map()},async()=>{
  const secrets=Object.values(rows).map(row=>row.key).sort((a,b)=>b.length-a.length);
  const redact=text=>secrets.reduce((value,key)=>value.split(key).join("[redacted]"),text);
  const scrub=value=>typeof value==="string"?redact(value):Array.isArray(value)?value.map(scrub):value&&typeof value==="object"?
    Object.fromEntries(Object.entries(value).map(([key,row])=>[redact(key),scrub(row)])):value;
  // Hold only a possible credential prefix across stream boundaries, not a whole response.
  let pending="";
  const delta=text=>{
    const safe=redact(pending+text);let keep=0;
    for(const secret of secrets)for(let size=1;size<secret.length&&size<=safe.length;size++)
      if(safe.endsWith(secret.slice(0,size)))keep=Math.max(keep,size);
    const output=safe.slice(0,safe.length-keep);pending=safe.slice(safe.length-keep);
    if(output)event.onDelta(output);
  };
  const result=await handler({...event,body:JSON.stringify(payload),...(event.onDelta?{onDelta:delta}:{})});
  // A trailing possible secret prefix is suppressed, even on cancellation or upstream failure.
  const data=JSON.parse(result.body||"{}");
  data.adaptiveCredentialRevision=1;
  if(Array.isArray(data.providers))for(const row of data.providers)row.credentialRevision=revision(row.id);
  return {...result,body:JSON.stringify(scrub(data))};
 });
}
module.exports={env,scoped,run,parse,revision};
