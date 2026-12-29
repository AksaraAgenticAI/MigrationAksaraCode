"use strict";
// Credentials and ordinary state remain request-local. Explicitly opted-in numeric routing observations may survive in an isolated, process-local cache.
const {AsyncLocalStorage}=require("node:async_hooks");
const context=new AsyncLocalStorage(),ingress=new AsyncLocalStorage();
// Internal symbol cannot be supplied by the HTTP caller. Share the already
// validated-size JSON decode with the native handler, not a client field.
const DECODED=Symbol("decoded native request");
function decodedBody(event){return Object.hasOwn(event,DECODED)?event[DECODED]:JSON.parse(event.body);}
const {createHmac,randomBytes}=require("node:crypto");
// Never persist, return or log this keyed partition. A revision alone is not authentication.
let partitionKey;
const retained=new Map(), RETENTION_MS=30*60*1000, MAX_PARTITIONS=128;
function observationPartition(rows){
 const now=Date.now();
 for(const [id,entry] of retained)if(now-entry.at>=RETENTION_MS)retained.delete(id);
 const material=Object.keys(rows).sort().map(id=>[id,rows[id].revision,rows[id].accountId||"",rows[id].key]);
 const id=createHmac("sha256",partitionKey??=randomBytes(32)).update(JSON.stringify(material)).digest("hex");
 let entry=retained.get(id);
 if(!entry){entry={at:now,states:new Map()};}
 retained.delete(id);entry.at=now;retained.set(id,entry);
 while(retained.size>MAX_PARTITIONS)retained.delete(retained.keys().next().value);
 return entry.states;
}
const names=Object.freeze(Object.fromEntries(require("./aksara-providers.generated.json").filter(p=>p.credential).map(p=>[p.id,p.credential])));
const validKey=value=>typeof value==="string"&&/^[\x21-\x7e]{8,4096}$/.test(value);
function parse(rows){
 if(!rows||typeof rows!=="object"||Array.isArray(rows)||Object.keys(rows).length>Object.keys(names).length)throw Error("Invalid credentials");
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
/** The request itself, for as long as it is answered. */
function event(){return ingress.getStore();}
function env(){return context.getStore()?.env||process.env;}
// Same existing adapters and state factories, with isolated ephemeral observations for personal requests.
// Requests without personal credentials retain their original warm-instance state.
function scoped(factory,{observations=false}={}){
 const fallback=factory(),slot=Symbol();
 const target=()=>{
  const store=context.getStore();if(!store)return fallback;
  const states=observations&&store.observations?store.observations:store.states;
  if(!states.has(slot))states.set(slot,factory());
  return states.get(slot);
 };
 return new Proxy(fallback,{
  get(_,key){const value=target()[key];return typeof value==="function"?value.bind(target()):value;},
  set(_,key,value){target()[key]=value;return true;}
 });
}
const run=(event,handler)=>ingress.run(event,()=>scope(event,handler));
async function scope(event,handler){
 // Keep the ingress size limit before parsing; invalid ordinary payloads use existing error handling.
 if(typeof event.body!=="string"||Buffer.byteLength(event.body)>5400000)return handler(event);
 let payload;try{payload=JSON.parse(event.body);}catch(_){return handler(event);}
 if(!payload||!Object.hasOwn(payload,"adaptiveCredentials"))return handler({...event,[DECODED]:payload});
 let overrides;try{overrides=parse(payload.adaptiveCredentials);}catch(_){
  return {statusCode:400,headers:{"Content-Type":"application/json","Cache-Control":"no-store"},body:JSON.stringify({nativeProtocol:1,error:"Invalid Adaptive credential configuration."})};
 }
 const rows=payload.adaptiveCredentials;
 delete payload.adaptiveCredentials;
 const continuity=payload.adaptiveRuntimeContinuity===true;
 delete payload.adaptiveRuntimeContinuity;
 if(!Object.keys(rows).length)return handler({...event,body:JSON.stringify(payload),[DECODED]:payload});
 return context.run({env:Object.assign(Object.create(process.env),overrides),revisions:Object.fromEntries(Object.entries(rows).map(([id,row])=>[id,row.revision])),states:new Map(),observations:continuity?observationPartition(rows):null},async()=>{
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
  const result=await handler({...event,body:JSON.stringify(payload),[DECODED]:payload,...(event.onDelta?{onDelta:delta}:{})});
  // A trailing possible secret prefix is suppressed, even on cancellation or upstream failure.
  const data=JSON.parse(result.body||"{}");
  data.adaptiveCredentialRevision=1;
  if(Array.isArray(data.providers))for(const row of data.providers)row.credentialRevision=revision(row.id);
  return {...result,body:JSON.stringify(scrub(data))};
 });
}
module.exports={env,event,scoped,run,parse,revision,decodedBody};
