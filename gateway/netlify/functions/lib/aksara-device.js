"use strict";
/*
 * Device identity: a phone proves who it is with a P-256 key that cannot leave its Android Keystore.
 *
 *   enroll   the phone signs a fresh challenge with its key; the gateway stores the public key and nothing about the person or phone
 *   renew    the same key vouches for a session key and gets an access token of one hour, bound to that session key
 *   request  the token travels with a proof signed by the session key over the method, path, time and body: a copied token is useless
 *   rotate   the old key vouches for the next one; revoke ends a device, by itself or by the operator
 *
 * The state is one record per device in Netlify Blobs, changed by compare-and-swap. The identifier is the hash of the public key, so
 * nobody can claim another device's record and a revoked key stays revoked. Who installs Aksara anew is a new, unknown device:
 * revocation ends a credential and is not a way to recognise a person.
 */
const {createHash,createHmac,createPublicKey,randomBytes,timingSafeEqual,verify:verifySignature}=require("node:crypto");
const Attestation=require("./aksara-attestation"),Ilmu=require("./aksara-ilmu"),GlobalGuard=require("../aksara-global-guard-v5");

const PROOF_HEADER="x-aksara-proof",STORE="aksara-device-auth-v1",REVOKED="revoked",UNPROVEN="unproven",TALLY="tally",UNPROVEN_PER_HOUR=2000;
const TOKEN_SECONDS=3600,CHALLENGE_SECONDS=600,CLOCK_SECONDS=120,RENEW_CLOCK_SECONDS=600,LIST_MS=60000,RECORD_DAYS=400;
const TRUST=Object.freeze({s:"strongbox",t:"tee",n:"none"}),ID=/^[A-Za-z0-9_-]{43}$/;
const fail=(status,code)=>Object.assign(Error(code),{status,code});
const hash=value=>createHash("sha256").update(value).digest("base64url");
const seconds=now=>Math.floor(now/1000);
const equal=(a,b)=>{const x=Buffer.from(String(a)),y=Buffer.from(String(b));return x.length===y.length&&timingSafeEqual(x,y);};
const mac=(secret,text)=>createHmac("sha256",secret).update(text).digest("base64url");
const signed=(secret,text)=>text+"."+mac(secret,text);
/** The signed text without its signature, when one of the operator's secrets made it. */
function opened(secrets,value){
 const at=value.lastIndexOf("."),text=value.slice(0,at);
 return at>0&&secrets.some(secret=>equal(mac(secret,text),value.slice(at+1)))?text:null;
}

/** A P-256 public key in its one canonical encoding, so that a key has exactly one identifier. */
function publicKey(encoded){
 try{
  if(typeof encoded!=="string"||encoded.length>200||!/^[A-Za-z0-9_-]+$/.test(encoded))throw 0;
  const spki=Buffer.from(encoded,"base64url"),key=createPublicKey({key:spki,type:"spki",format:"der"});
  if(key.asymmetricKeyType!=="ec"||key.asymmetricKeyDetails?.namedCurve!=="prime256v1"||!key.export({type:"spki",format:"der"}).equals(spki)||spki.toString("base64url")!==encoded)throw 0;
  return {key,spki,id:hash(spki)};
 }catch(_){throw fail(400,"DEVICE_KEY_INVALID");}
}
function proven(key,text,signature){
 return typeof signature==="string"&&signature.length<=120&&/^[A-Za-z0-9_-]+$/.test(signature)&&
  verifySignature("sha256",Buffer.from(text),key,Buffer.from(signature,"base64url"));
}
/** What a device key signs for each step. The step's name keeps a signature for one from serving another. */
const statement=(action,...parts)=>["aksara-"+action+"-1",...parts].join("\n");
const requestStatement=({method,path,token,at,nonce,body})=>statement("request",method,path,hash(token),at,nonce,hash(body));

function challenge(secrets,now){return signed(secrets[0],["c1",randomBytes(16).toString("base64url"),seconds(now)+CHALLENGE_SECONDS].join("."));}
function fresh(secrets,value,now){
 const text=typeof value==="string"&&value.length<=120?opened(secrets,value):null,expires=Number(text?.split(".")[2]);
 if(!text?.startsWith("c1.")||!(expires>=seconds(now)))throw fail(401,"DEVICE_CHALLENGE_EXPIRED");
 return value;
}
function token(secrets,id,trust,session,now){
 const issued=seconds(now),expires=issued+TOKEN_SECONDS;
 return {token:signed(secrets[0],["v2",id,issued,expires,trust,session].join(".")),expiresInSeconds:TOKEN_SECONDS,device:id,trust:TRUST[trust]};
}
function readToken(secrets,value,now){
 const text=typeof value==="string"&&value.length<=200?opened(secrets,value):null,parts=text?.split(".")||[];
 const [version,id,issued,expires,trust,session]=parts;
 if(parts.length!==6||version!=="v2"||!ID.test(id)||!ID.test(session)||!Object.hasOwn(TRUST,trust))return null;
 return Number(issued)<=seconds(now)+60&&Number(expires)>seconds(now)?{id,issued:Number(issued),trust,session}:null;
}

const store=event=>module.exports.openStore(event);
const recordKey=id=>"device/"+id;
/** Compare-and-swap, as in the spending ledger. [action] changes the record in place or returns the one to store. */
async function change(blobs,key,action){
 for(let attempt=0;attempt<8;attempt++){
  const entry=await blobs.getWithMetadata(key,{type:"json",consistency:"strong"}),next=action(entry?.data||null);
  if(next===undefined)return entry?.data||null;
  if((await blobs.setJSON(key,next,entry?{onlyIfMatch:entry.etag}:{onlyIfNew:true})).modified)return next;
 }
 throw fail(503,"DEVICE_STATE_BUSY");
}
async function revokedList(blobs){return (await blobs.getWithMetadata(REVOKED,{type:"json",consistency:"strong"}))?.data||{epoch:0,ids:{}};}
/** A usable record, or why there is none. Everything enrolled before the operator ended all devices is unknown again. */
function usable(row,epoch){
 if(!row||row.created<=epoch)throw fail(404,"DEVICE_UNKNOWN");
 if(row.status!=="active")throw fail(403,"DEVICE_REVOKED");
 return row;
}
const DAY=86400;
function record(key,trust,now,extra={}){return {v:1,key:key.spki.toString("base64url"),trust,status:"active",created:seconds(now),seen:Math.floor(seconds(now)/DAY),...extra};}
function trustOf(body,key,now){
 const found=Attestation.level(body.attestation,{spki:key.spki,challenge:body.challenge,now});
 return found==="strongbox"?"s":found==="tee"?"t":"n";
}

/** Over all networks together, so that invented phones can neither fill the storage nor hide behind many addresses. */
async function room(blobs,now){
 const hour=Math.floor(now/3600000);
 return (await change(blobs,UNPROVEN,known=>known?.hour===hour?known.n>UNPROVEN_PER_HOUR?undefined:{hour,n:known.n+1}:{hour,n:1})).n<=UNPROVEN_PER_HOUR;
}
/** How many answers each week went to registered phones, to older ones and to requests without any: what decides when older ones can end. */
async function tally(kind,{event,now=Date.now()}={}){
 const week=new Date(Math.floor((now/DAY/1000+3)/7)*7*DAY*1000-3*DAY*1000).toISOString().slice(0,10);
 await change(store(event),TALLY,known=>{
  const weeks={...known?.weeks},row=weeks[week]||{registered:0,older:0,none:0};
  weeks[week]={...row,[kind]:row[kind]+1};
  return {weeks:Object.fromEntries(Object.entries(weeks).sort().slice(-12))};
 });
}
async function enroll(body,{secrets,blobs,now,admit}){
 fresh(secrets,body.challenge,now);
 const key=publicKey(body.key),session=publicKey(body.session);
 if(!proven(key.key,statement("enroll",body.challenge,key.id,session.id),body.signature))throw fail(401,"DEVICE_PROOF_INVALID");
 const trust=trustOf(body,key,now);
 // Hardware that vouches for itself is not one of many invented devices, so a whole carrier network can enroll behind one address.
 if(trust==="n"&&(!admit()||!await room(blobs,now)))throw fail(429,"DEVICE_ENROLLMENT_LIMIT");
 const {epoch}=await revokedList(blobs);
 const row=await change(blobs,recordKey(key.id),known=>{
  if(known&&known.created>epoch){usable(known,epoch);return undefined;}
  if(known&&known.status!=="active")throw fail(403,"DEVICE_REVOKED");
  return record(key,trust,now);
 });
 return token(secrets,key.id,row.trust,session.id,now);
}
function recent(at,now){
 if(!Number.isSafeInteger(at)||Math.abs(at-seconds(now))>RENEW_CLOCK_SECONDS)throw fail(401,"DEVICE_CLOCK");
 return at;
}
async function renew(body,{secrets,blobs,now}){
 const key=publicKey(body.key),session=publicKey(body.session),at=recent(body.at,now);
 if(!proven(key.key,statement("renew",at,key.id,session.id),body.signature))throw fail(401,"DEVICE_PROOF_INVALID");
 const {epoch}=await revokedList(blobs),today=Math.floor(seconds(now)/DAY);
 const row=await change(blobs,recordKey(key.id),known=>{
  usable(known,epoch);
  // Only for removing records that nobody uses. Written at most once a week.
  return today-known.seen>=7?{...known,seen:today}:undefined;
 });
 return token(secrets,key.id,row.trust,session.id,now);
}
async function rotate(body,{secrets,blobs,now}){
 fresh(secrets,body.challenge,now);
 const old=publicKey(body.key),next=publicKey(body.nextKey),session=publicKey(body.session),text=statement("rotate",body.challenge,old.id,next.id,session.id);
 if(old.id===next.id||!proven(old.key,text,body.signature)||!proven(next.key,text,body.nextSignature))throw fail(401,"DEVICE_PROOF_INVALID");
 const {epoch}=await revokedList(blobs),before=(await blobs.getWithMetadata(recordKey(old.id),{type:"json",consistency:"strong"}))?.data;
 // An answer that was lost may be asked for again: the old key then already points at this next one.
 if(!(before?.status==="rotated"&&before.next===next.id))usable(before,epoch);
 // The old record decides: only one next key can be written into it. The new one is made first, so no phone is left without any.
 const row=await change(blobs,recordKey(next.id),known=>{
  if(!known)return record(next,trustOf(body,next,now),now,{previous:old.id});
  usable(known,epoch);
  if(known.previous!==old.id)throw fail(403,"DEVICE_REVOKED");
 });
 try{
  await change(blobs,recordKey(old.id),known=>{
   if(known?.status==="rotated"&&known.next===next.id)return undefined;
   usable(known,epoch);
   return {...known,status:"rotated",next:next.id};
  });
 }catch(error){
  // The old key was revoked, or went to another key, in the meantime: what it vouched for goes with it.
  if(error.code==="DEVICE_REVOKED")await change(blobs,recordKey(next.id),known=>({...known,status:"revoked"}));
  throw error;
 }
 await list(blobs,old.id,now);
 return token(secrets,next.id,row.trust,session.id,now);
}
/** Access tokens already given out end within a minute everywhere. An entry is needed only as long as such a token can live. */
async function list(blobs,id,now){
 const row=await change(blobs,REVOKED,known=>{
  const ids=Object.fromEntries(Object.entries(known?.ids||{}).filter(([,until])=>until>seconds(now)));
  return {epoch:known?.epoch||0,ids:{...ids,[id]:seconds(now)+TOKEN_SECONDS+CLOCK_SECONDS}};
 });
 cached={at:now,row};
}
async function end(blobs,id,now){
 const row=await change(blobs,recordKey(id),known=>{
  if(!known)throw fail(404,"DEVICE_UNKNOWN");
  return known.status==="revoked"?undefined:{...known,status:"revoked"};
 });
 await list(blobs,id,now);
 // A key that had already handed over takes its successor with it.
 if(row.next)await end(blobs,row.next,now).catch(error=>{if(error.code!=="DEVICE_UNKNOWN")throw error;});
 return {revoked:true};
}
async function revoke(body,{blobs,now}){
 const key=publicKey(body.key),at=recent(body.at,now);
 if(!proven(key.key,statement("revoke",at,key.id),body.signature))throw fail(401,"DEVICE_PROOF_INVALID");
 return end(blobs,key.id,now);
}
async function keys(blobs,prefix){const {blobs:rows}=await blobs.list({prefix});return rows.map(row=>row.key);}
/** The operator's own route, closed unless a second secret is set. A device is named by the first 12 or more characters of its identifier. */
async function operator(body,{blobs,now,env,given}){
 const secret=String(env.AKSARA_AUTH_OPERATOR_SECRET||"");
 if(secret.length<32||!equal(hash(secret),hash(String(given||""))))throw fail(403,"OPERATOR_REFUSED");
 if(body.command==="revoke_all"){
  await change(blobs,REVOKED,()=>({epoch:seconds(now),ids:{}}));cached={at:0};
  return {revokedBefore:seconds(now)};
 }
 if(body.command==="status"){
  const read=async key=>(await blobs.getWithMetadata(key,{type:"json",consistency:"strong"}))?.data;
  return {answersByWeek:(await read(TALLY))?.weeks||{},unprovenThisHour:(await read(UNPROVEN).then(row=>row?.hour===Math.floor(now/3600000)?row.n:0)),devices:(await keys(blobs,"device/")).length};
 }
 if(body.command==="prune"){
  const today=Math.floor(seconds(now)/DAY);let removed=0;
  for(const key of await keys(blobs,"device/")){
   const row=await blobs.get(key,{type:"json"});
   if(row&&today-row.seen>RECORD_DAYS){await blobs.delete(key);removed++;}
  }
  return {removed};
 }
 if(!["revoke","restore"].includes(body.command)||typeof body.device!=="string"||!/^[A-Za-z0-9_-]{12,43}$/.test(body.device))throw fail(400,"OPERATOR_COMMAND_INVALID");
 const found=await keys(blobs,recordKey(body.device));
 if(found.length!==1)throw fail(found.length?409:404,found.length?"DEVICE_AMBIGUOUS":"DEVICE_UNKNOWN");
 const id=found[0].slice("device/".length);
 if(body.command==="revoke")return {device:id,...await end(blobs,id,now)};
 await change(blobs,recordKey(id),known=>known.status==="revoked"&&!known.next?{...known,status:"active"}:undefined);
 await change(blobs,REVOKED,known=>{const ids={...known?.ids};delete ids[id];return {epoch:known?.epoch||0,ids};});
 return {device:id,restored:true};
}

let cached={at:0};
/** The list of ended devices, at most a minute old. Without the storage the token's own hour is the limit. */
async function ended(event,now){
 if(now-cached.at>=LIST_MS||now<cached.at)try{cached={at:now,row:await revokedList(store(event))};}catch(_){cached={at:now-LIST_MS+5000,row:cached.row};}
 return cached.row||{epoch:0,ids:{}};
}
/** Proofs already used. The production stream and voice run in one server, where this is complete; the short functions add the shared
 * store when the operator has one. Every proof also names its own body, so a second use could only repeat the same request. */
const used=new Map(),MAX_USED=50000;
function once(key,now){
 if(used.size>=MAX_USED)for(const [old,until] of used)if(until<=now||used.size>=MAX_USED)used.delete(old);else break;
 if(used.get(key)>now)return false;
 used.set(key,now+2*CLOCK_SECONDS*1000);return true;
}
const resolved=new WeakMap();
/** Who sent this request: {installation, trust}, or {refusal} with the reason. Asked twice, one request gives the same answer. */
function authenticate(event,given,secrets,env,now){
 const headers=event.headers||{};
 if(!resolved.has(headers))resolved.set(headers,check(event,headers,given,secrets,env,now));
 return resolved.get(headers);
}
async function check(event,headers,given,secrets,env,now){
 const row=readToken(secrets,given,now);
 if(!row)return {refusal:"DEVICE_TOKEN_EXPIRED"};
 const parts=String(headers[PROOF_HEADER]||headers["X-Aksara-Proof"]||"").split(".");
 const [version,encoded,at,nonce,signature]=parts;
 if(parts.length!==5||version!=="p1"||!/^\d{9,11}$/.test(at)||!/^[A-Za-z0-9_-]{16,32}$/.test(nonce))return {refusal:"DEVICE_PROOF_REQUIRED"};
 let session;try{session=publicKey(encoded);}catch(_){return {refusal:"DEVICE_PROOF_INVALID"};}
 const received=event.receivedBody??event.body??"",body=event.isBase64Encoded?Buffer.from(received,"base64"):received;
 if(session.id!==row.session||!proven(session.key,requestStatement({method:event.httpMethod||"GET",path:event.path||"",token:given,at,nonce,body}),signature))return {refusal:"DEVICE_PROOF_INVALID"};
 if(Math.abs(Number(at)-seconds(now))>CLOCK_SECONDS)return {refusal:"DEVICE_CLOCK"};
 const list=await ended(event,now);
 if(row.issued<=list.epoch||list.ids[row.id]>seconds(now))return {refusal:"DEVICE_REVOKED"};
 const key=row.id+"."+nonce;
 if(!once(key,now)||!await GlobalGuard.claim(key,2*CLOCK_SECONDS,{env,signal:event.signal}))return {refusal:"DEVICE_PROOF_USED"};
 return {installation:row.id,trust:TRUST[row.trust]};
}
/** For tests: forget what this process remembers. */
function reset(){cached={at:0};used.clear();}
module.exports={PROOF_HEADER,STORE,TOKEN_SECONDS,challenge,enroll,renew,rotate,revoke,operator,authenticate,tally,statement,requestStatement,hash,reset,
 openStore:event=>Ilmu.ledger.open(STORE,event)};
