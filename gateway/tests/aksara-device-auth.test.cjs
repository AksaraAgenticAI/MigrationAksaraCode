"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),crypto=require("node:crypto"),fs=require("node:fs"),path=require("node:path");
const Auth=require("../netlify/functions/lib/aksara-auth"),Device=require("../netlify/functions/lib/aksara-device"),Attestation=require("../netlify/functions/lib/aksara-attestation");
const Guard=require("../netlify/functions/aksara-global-guard-v5"),Installation=require("../netlify/functions/aksara-installation"),{network}=require("../netlify/functions/lib/aksara-network");
const secret="fixture-installation-secret-at-least-32-bytes",operatorSecret="fixture-operator-secret-at-least-32-bytes";
const env=(extra={})=>({AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_MODE:"enforce",AKSARA_AUTH_OPERATOR_SECRET:operatorSecret,...extra});
const PATH="/.netlify/functions/aksara-native-chat";

/** Blobs with real compare-and-swap, so a lost update fails here too. */
function memory(){
 const rows=new Map();let version=0;
 return {rows,writes:()=>version,
  getWithMetadata:async key=>{await null;const row=rows.get(key);return row?{data:JSON.parse(row.value),etag:row.etag}:null;},
  get:async key=>rows.has(key)?JSON.parse(rows.get(key).value):null,
  setJSON:async(key,value,{onlyIfMatch,onlyIfNew}={})=>{await null;const row=rows.get(key);if(onlyIfNew&&row||onlyIfMatch&&row?.etag!==onlyIfMatch)return {modified:false};rows.set(key,{value:JSON.stringify(value),etag:"e"+ ++version});return {modified:true};},
  delete:async key=>{rows.delete(key);},
  list:async({prefix})=>({blobs:[...rows.keys()].filter(key=>key.startsWith(prefix)).map(key=>({key}))})};
}
function setup(t){const blobs=memory(),open=Device.openStore;Device.openStore=()=>blobs;Device.reset();t.after(()=>{Device.openStore=open;Device.reset();});return blobs;}
function pair(){const {privateKey,publicKey}=crypto.generateKeyPairSync("ec",{namedCurve:"P-256"}),spki=publicKey.export({type:"spki",format:"der"});return {privateKey,spki,encoded:spki.toString("base64url"),id:Device.hash(spki)};}
const sign=(key,text)=>crypto.sign("sha256",Buffer.from(text),key.privateKey).toString("base64url");
let address=0;
async function post(body,{now=Date.now(),e=env(),ip="203.0.113."+(++address%250),headers={}}={}){
 const reply=await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":ip,...headers},body:JSON.stringify(body)},{now,env:e});
 return {status:reply.statusCode,...JSON.parse(reply.body)};
}
async function enroll({key=pair(),session=pair(),attestation,...how}={}){
 const {challenge}=await post({action:"challenge"},how);
 return {key,session,reply:await post({action:"enroll",challenge,key:key.encoded,session:session.encoded,attestation,signature:sign(key,Device.statement("enroll",challenge,key.id,session.id))},how)};
}
function renew(key,session,how={}){const at=Math.floor((how.now||Date.now())/1000)+(how.skew||0);return post({action:"renew",at,key:key.encoded,session:session.encoded,signature:sign(key,Device.statement("renew",at,key.id,session.id))},how);}
function request(token,session,{now=Date.now(),body="{}",at=Math.floor(now/1000),nonce=crypto.randomBytes(16).toString("base64url"),url=PATH,ip="203.0.113.7"}={}){
 const proof=["p1",session.encoded,at,nonce,sign(session,Device.requestStatement({method:"POST",path:url,token,at:String(at),nonce,body}))].join(".");
 return {httpMethod:"POST",path:PATH,body,headers:{"x-nf-client-connection-ip":ip,"x-aksara-installation":token,"x-aksara-proof":proof}};
}

test("a registered phone is recognised by its key and only with a proof",async t=>{
 const blobs=setup(t),{key,session,reply}=await enroll();
 assert.equal(reply.status,200);assert.equal(reply.device,key.id);assert.equal(reply.trust,"none");assert.equal(reply.expiresInSeconds,3600);assert.ok(reply.token.length<=200);
 const who=await Auth.resolve(request(reply.token,session),env());
 assert.equal(who.installation,key.id);assert.match(who.key,/^unproven:203\.0\.113\.7:[0-7]$/);assert.equal(Auth.gate(who),null);
 // The token by itself, as somebody would have it who read it from a log or a proxy.
 const stolen={httpMethod:"POST",path:PATH,body:"{}",headers:{"x-aksara-installation":reply.token}};
 assert.equal(Auth.gate(await Auth.resolve(stolen,env())).code,"DEVICE_PROOF_REQUIRED");
 assert.equal((await Auth.resolve(request(reply.token,pair()),env())).refusal,"DEVICE_PROOF_INVALID");
 const observed=await Auth.resolve({...stolen,headers:{...stolen.headers,"x-nf-client-connection-ip":"198.51.100.4"}},env({AKSARA_AUTH_MODE:"observe"}));
 assert.equal(observed.key,"198.51.100.4");assert.equal(observed.installation,null);assert.equal(Auth.gate(observed),null);
 const stored=[...blobs.rows.values()].map(row=>row.value).join();
 assert.deepEqual(Object.keys(JSON.parse(blobs.rows.get("device/"+key.id).value)).sort(),["created","key","seen","status","trust","v"]);
 assert.ok(!/203\.0\.113/.test(stored),"no address is stored");
});

test("a proof serves one request: not another body, path, time or a second use",async t=>{
 setup(t);const {session,reply}=await enroll(),now=Date.now();
 const good=request(reply.token,session,{now});
 assert.ok((await Auth.resolve(good,env(),now)).installation);
 assert.ok((await Auth.resolve(good,env(),now)).installation,"one request may ask twice who it is");
 assert.equal((await Auth.resolve({...good,headers:{...good.headers}},env(),now)).refusal,"DEVICE_PROOF_USED");
 const changed=request(reply.token,session,{now});changed.body='{"question":"x"}';
 assert.equal((await Auth.resolve(changed,env(),now)).refusal,"DEVICE_PROOF_INVALID");
 assert.equal((await Auth.resolve(request(reply.token,session,{now,url:"/other"}),env(),now)).refusal,"DEVICE_PROOF_INVALID");
 assert.equal((await Auth.resolve(request(reply.token,session,{now,at:Math.floor(now/1000)-300}),env(),now)).refusal,"DEVICE_CLOCK");
 // The body that was signed is the one that arrived, also when the gateway has taken credentials out of it.
 const personal=request(reply.token,session,{now,body:'{"adaptiveCredentials":{}}'});
 assert.ok((await Auth.resolve({...personal,receivedBody:personal.body,body:"{}"},env(),now)).installation);
});

test("access ends after an hour and is renewed by the key alone",async t=>{
 setup(t);const now=Date.now(),{key,session,reply}=await enroll({now}),later=now+3601000;
 assert.equal((await Auth.resolve(request(reply.token,session,{now:later}),env(),later)).refusal,"DEVICE_TOKEN_EXPIRED");
 const next=pair(),renewed=await renew(key,next,{now:later});
 assert.equal(renewed.status,200);assert.ok((await Auth.resolve(request(renewed.token,next,{now:later}),env(),later)).installation);
 const other=pair(),at=Math.floor(later/1000);
 assert.equal((await post({action:"renew",at,key:key.encoded,session:next.encoded,signature:sign(other,Device.statement("renew",at,key.id,next.id))},{now:later})).code,"DEVICE_PROOF_INVALID");
 // A phone with a wrong clock learns the right time and can go on.
 const wrong=await renew(key,next,{now:later,skew:-86400});
 assert.equal(wrong.code,"DEVICE_CLOCK");assert.equal(wrong.serverTime,Math.floor(later/1000));
 assert.equal((await renew(pair(),next,{now:later})).code,"DEVICE_UNKNOWN");
});

test("enrollment needs a fresh challenge of this gateway and the key itself",async t=>{
 setup(t);const key=pair(),session=pair(),now=Date.now(),{challenge}=await post({action:"challenge"},{now});
 const body=(c,signer=key)=>({action:"enroll",challenge:c,key:key.encoded,session:session.encoded,signature:sign(signer,Device.statement("enroll",c,key.id,session.id))});
 assert.equal((await post(body(challenge,pair()),{now})).code,"DEVICE_PROOF_INVALID");
 assert.equal((await post(body(challenge),{now:now+601000})).code,"DEVICE_CHALLENGE_EXPIRED");
 assert.equal((await post(body("c1.AAAAAAAAAAAAAAAAAAAAAA.99999999999.AAAA"),{now})).code,"DEVICE_CHALLENGE_EXPIRED");
 assert.equal((await post({...body(challenge),key:"AAAA"},{now})).code,"DEVICE_KEY_INVALID");
 const first=await post(body(challenge),{now}),again=await post(body(challenge),{now});
 assert.equal(first.device,again.device,"a repeated enrollment gives no second device");
 const p384=crypto.generateKeyPairSync("ec",{namedCurve:"P-384"}).publicKey.export({type:"spki",format:"der"}).toString("base64url");
 assert.equal((await post({...body(challenge),key:p384},{now})).code,"DEVICE_KEY_INVALID");
});

test("a phone can end its own access, at once and for good",async t=>{
 setup(t);const {key,session,reply}=await enroll(),now=Date.now(),at=Math.floor(now/1000);
 assert.ok((await Auth.resolve(request(reply.token,session),env())).installation);
 const ended=await post({action:"revoke",at,key:key.encoded,signature:sign(key,Device.statement("revoke",at,key.id))});
 assert.equal(ended.revoked,true);
 assert.equal(Auth.gate(await Auth.resolve(request(reply.token,session),env())).code,"DEVICE_REVOKED");
 assert.equal((await renew(key,session)).code,"DEVICE_REVOKED");
 assert.equal((await enroll({key})).reply.code,"DEVICE_REVOKED","the same key cannot come back");
 // A signature for renewal is not one for revocation.
 const other=(await enroll()).key;
 assert.equal((await post({action:"revoke",at,key:other.encoded,signature:sign(other,Device.statement("renew",at,other.id,other.id))})).code,"DEVICE_PROOF_INVALID");
});

test("another instance follows a revocation within a minute",async t=>{
 const blobs=setup(t),now=Date.now(),{key,session,reply}=await enroll({now});
 assert.ok((await Auth.resolve(request(reply.token,session,{now}),env(),now)).installation);
 // Written by a different instance: this one still has its copy.
 await blobs.setJSON("revoked",{epoch:0,ids:{[key.id]:Math.floor(now/1000)+4000}});
 assert.equal((await Auth.resolve(request(reply.token,session,{now:now+61000}),env(),now+61000)).refusal,"DEVICE_REVOKED");
});

test("the operator ends, restores and clears devices with a secret of its own",async t=>{
 const blobs=setup(t),{key,session,reply}=await enroll(),header={headers:{"x-aksara-operator":operatorSecret}};
 const short=key.id.slice(0,14);
 assert.equal((await post({action:"operator",command:"revoke",device:short})).code,"OPERATOR_REFUSED");
 assert.equal((await post({action:"operator",command:"revoke",device:short},{...header,e:env({AKSARA_AUTH_OPERATOR_SECRET:""})})).code,"OPERATOR_REFUSED");
 assert.equal((await post({action:"operator",command:"revoke",device:short},header)).device,key.id);
 assert.equal((await Auth.resolve(request(reply.token,session),env())).refusal,"DEVICE_REVOKED");
 assert.equal((await post({action:"operator",command:"restore",device:short},header)).restored,true);
 assert.equal((await renew(key,session)).status,200);
 const later=Date.now()+2000;
 await post({action:"operator",command:"revoke_all"},{...header,now:later});
 assert.equal((await Auth.resolve(request(reply.token,session,{now:later}),env(),later)).refusal,"DEVICE_REVOKED");
 assert.equal((await renew(key,session,{now:later})).code,"DEVICE_UNKNOWN");
 const much=later+401*86400000;
 assert.equal((await enroll({now:much})).reply.status,200);
 assert.equal((await post({action:"operator",command:"prune"},{...header,now:much})).removed,1);
 assert.equal([...blobs.rows.keys()].filter(k=>k.startsWith("device/")).length,1);
});

async function rotate(old,next,session,how={}){
 const {challenge}=await post({action:"challenge"},how),text=Device.statement("rotate",challenge,old.id,next.id,session.id);
 return post({action:"rotate",challenge,key:old.encoded,nextKey:next.encoded,session:session.encoded,signature:sign(old,text),nextSignature:sign(next,text)},how);
}
test("rotation moves a device to exactly one new key",async t=>{
 setup(t);const {key,session}=await enroll(),next=pair(),moved=await rotate(key,next,session);
 assert.equal(moved.device,next.id);assert.ok((await Auth.resolve(request(moved.token,session),env())).installation);
 assert.equal((await renew(key,session)).code,"DEVICE_REVOKED");assert.equal((await renew(next,session)).status,200);
 assert.equal((await rotate(key,next,session)).status,200,"an answer that was lost can be asked for again");
 assert.equal((await rotate(key,pair(),session)).code,"DEVICE_REVOKED");
 // Both keys sign: nobody takes over a phone with a new key alone, and nobody hands it to a key that did not agree.
 const owner=await enroll(),taker=pair(),{challenge}=await post({action:"challenge"}),text=Device.statement("rotate",challenge,owner.key.id,taker.id,owner.session.id);
 const ask=(old,next)=>post({action:"rotate",challenge,key:owner.key.encoded,nextKey:taker.encoded,session:owner.session.encoded,signature:sign(old,text),nextSignature:sign(next,text)});
 assert.equal((await ask(taker,taker)).code,"DEVICE_PROOF_INVALID");assert.equal((await ask(owner.key,owner.key)).code,"DEVICE_PROOF_INVALID");
 assert.equal((await renew(owner.key,owner.session)).status,200);
 // Two at the same time: one wins, and the other key is of no use.
 const both=await enroll(),a=pair(),b=pair(),results=await Promise.all([rotate(both.key,a,both.session),rotate(both.key,b,both.session)]);
 assert.deepEqual(results.map(r=>r.status).sort(),[200,403]);
 assert.deepEqual((await Promise.all([renew(a,both.session),renew(b,both.session)])).map(r=>r.status).sort(),[200,403]);
 // Ending the old key reaches the one it vouched for.
 const at=Math.floor(Date.now()/1000);
 await post({action:"revoke",at,key:key.encoded,signature:sign(key,Device.statement("revoke",at,key.id))});
 assert.equal((await renew(next,session)).code,"DEVICE_REVOKED");
});

test("older installations keep working until the operator ends their kind of token",async t=>{
 setup(t);const observe=env({AKSARA_AUTH_MODE:"observe"}),issued=await post({},{e:observe});
 assert.match(issued.token,/^v1\./);
 const old={headers:{"x-nf-client-connection-ip":"203.0.113.7","x-aksara-installation":issued.token}};
 assert.ok((await Auth.resolve(old,env())).installation);
 const denied=env({AKSARA_AUTH_LEGACY:"deny"});
 assert.equal(Auth.gate(await Auth.resolve({headers:{...old.headers}},denied)).status,401);
 assert.equal((await post({},{e:denied})).code,"DEVICE_REGISTRATION_REQUIRED");
 assert.equal(Auth.config(env({AKSARA_AUTH_LEGACY:"dney"})).legacy,false,"an unknown word closes");
 assert.equal((await enroll({e:denied})).reply.status,200);
 // Without the secret nothing changes for anyone.
 for(const action of [undefined,"challenge","enroll","renew","operator"])assert.deepEqual(await post({action},{e:{}}),{status:200,mode:"off"});
 assert.equal((await Auth.resolve({headers:{"x-aksara-installation":"v2.x","x-nf-client-connection-ip":"203.0.113.7"}},{})).key,"203.0.113.7");
});

test("the signing secret can be replaced without signing anybody out",async t=>{
 setup(t);const {session,reply}=await enroll(),next={AKSARA_AUTH_SECRET:"n".repeat(40)};
 assert.ok((await Auth.resolve(request(reply.token,session),env({...next,AKSARA_AUTH_SECRET_PREVIOUS:secret}))).installation);
 assert.equal((await Auth.resolve(request(reply.token,session),env(next))).refusal,"DEVICE_TOKEN_EXPIRED");
 const v1=Auth.mint(env()).token;
 assert.ok(Auth.verify(v1,env({...next,AKSARA_AUTH_SECRET_PREVIOUS:secret})));assert.equal(Auth.verify(v1,env(next)),null);
});

test("storage that fails never invents a device, and an existing token then lives no longer than its hour",async t=>{
 const blobs=setup(t),now=Date.now(),{key,session,reply}=await enroll({now});Device.reset();
 blobs.getWithMetadata=async()=>{throw Error("down");};
 assert.ok((await Auth.resolve(request(reply.token,session,{now}),env(),now)).installation);
 assert.equal((await renew(key,session)).code,"DEVICE_STATE_UNAVAILABLE");
 assert.equal((await enroll()).reply.code,"DEVICE_STATE_UNAVAILABLE");
});

test("one IPv6 subscriber is one caller, whichever address of its network it uses",async()=>{
 const a="2001:db8:1:2::1",b="2001:db8:1:2:ffff:1:2:3",c="2001:db8:1:3::1";
 assert.equal(network(a),network(b));assert.notEqual(network(a),network(c));assert.equal(network("198.51.100.7, 10.0.0.1"),"198.51.100.7");
 const key=ip=>Auth.identify({headers:{"x-nf-client-connection-ip":ip}},{}).key;
 assert.equal(key(a),key(b));
 const statuses=[];
 for(let i=1;i<=8;i++)statuses.push((await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"2001:db8:77:1::"+i}},{env:env()})).statusCode);
 assert.deepEqual(statuses.slice(5),[200,429,429]);
});

test("the shared store refuses a proof that another instance has seen",async()=>{
 const store={AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io",AKSARA_V5_REDIS_REST_TOKEN:"t".repeat(20),AKSARA_V5_RATE_SALT:"r".repeat(30)},seen=new Set();
 const fetchImpl=async(_,init)=>{const [command,key,,nx]=JSON.parse(init.body);assert.equal(command+nx,"SETNX");assert.ok(!key.includes("device"));const first=!seen.has(key);seen.add(key);return {ok:true,json:async()=>({result:first?"OK":null})};};
 assert.equal(await Guard.claim("device.nonce",240,{env:store,fetchImpl}),true);
 assert.equal(await Guard.claim("device.nonce",240,{env:store,fetchImpl}),false);
 assert.equal(await Guard.claim("device.nonce",240,{env:store,fetchImpl:async()=>{throw Error("down");}}),true);
 assert.equal(await Guard.claim("device.nonce",240,{env:{}}),true);
});

test("a request asks the shared store too when the operator has one",async t=>{
 setup(t);const {session,reply}=await enroll(),claim=Guard.claim;let asked=0;
 t.after(()=>{Guard.claim=claim;});Guard.claim=async()=>{asked++;return false;};
 assert.equal((await Auth.resolve(request(reply.token,session),env())).refusal,"DEVICE_PROOF_USED");assert.equal(asked,1);
});

test("the gateway and the phone sign the same texts",()=>{
 const contract=require("../../contracts/aksara-device-proof.json"),{statement:text,...request}=contract.request;
 assert.equal(Device.requestStatement(request),text);
 for(const {madeBy,key,signature} of contract.signatures)
  assert.ok(crypto.verify("sha256",Buffer.from(text),crypto.createPublicKey({key:Buffer.from(key,"base64url"),type:"spki",format:"der"}),Buffer.from(signature,"base64url")),madeBy);
 for(const row of contract.statements)assert.equal(Device.statement(row.action,...row.parts),row.statement);
});

test("every route of the deployed gateway takes a registered phone and refuses its token alone",async t=>{
 setup(t);const saved={...process.env},site="https://aksara-native-gateway.netlify.app",{session,reply}=await enroll();
 Object.assign(process.env,env(),{GEMINI_API_KEY:"fixture-only-key",AKSARA_GITHUB_ISSUES_TOKEN:"fixture",ILMU_API_KEY:"fixture-only"});
 const fetched=global.fetch;global.fetch=async()=>{throw Error("nothing leaves this test");};
 t.after(()=>{global.fetch=fetched;for(const key of Object.keys(process.env))if(!(key in saved))delete process.env[key];Object.assign(process.env,saved);});
 const {createServerHandler}=await import("../netlify/server/index.mjs"),{default:report}=await import("../entrypoints/aksara-report-issue.mjs");
 const server=createServerHandler({env:process.env,throttle:()=>false,reserve:async()=>{throw Object.assign(Error("full"),{status:402,reason:"daily_limit"});}});
 const context={ip:"203.0.113.8",deploy:{context:"production",published:true,branch:"main"},waitUntil(){}};
 const lambda=handler=>async request=>{const reply=await handler({httpMethod:request.method,path:new URL(request.url).pathname,headers:{...Object.fromEntries(request.headers),"x-nf-client-connection-ip":"203.0.113.8"},body:await request.text()});return new Response(reply.body,{status:reply.statusCode});};
 const routes={
  "/api/aksara-native-stream":[r=>server(r,context),JSON.stringify({nativeProtocol:1,question:"kira 12 * 3",calculatorOnly:true,nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["gemini"]}}),async r=>/"model":"native-calculator"/.test(await r.text())],
  "/api/aksara-voice-tts":[r=>server(r,context),JSON.stringify({text:"Hai"}),r=>r.status===402],
  "/.netlify/functions/aksara-large-upload":[lambda(require("../entrypoints/aksara-large-upload").handler),JSON.stringify({action:"none"}),r=>r.status===400],
  "/.netlify/functions/aksara-native-mcp":[lambda(require("../entrypoints/aksara-native-mcp").handler),JSON.stringify({nativeMcpProtocol:2,discover:true}),r=>r.status!==401],
  "/.netlify/functions/aksara-report-issue":[r=>report(r,context),JSON.stringify({publicDisclosureConfirmed:true,title:"Aksara issue",description:"A sufficiently long report description."}),r=>r.status===502]
 };
 for(const [url,[send,body,accepted]] of Object.entries(routes)){
  const make=proof=>{const at=String(Math.floor(Date.now()/1000)),nonce=crypto.randomBytes(16).toString("base64url");
   return new Request(site+url,{method:"POST",body,headers:{"Content-Type":"application/json","X-Aksara-Installation":reply.token,
    ...(proof?{"X-Aksara-Proof":["p1",session.encoded,at,nonce,sign(session,Device.requestStatement({method:"POST",path:url,token:reply.token,at,nonce,body}))].join(".")}:{})}});};
  const refused=await send(make(false)),text=await refused.text();
  assert.ok(refused.status===401||/"status":401/.test(text),url+" "+refused.status+" "+text);
  const answered=await send(make(true));assert.ok(await accepted(answered),url+" "+answered.status);
 }
});

test("only phones whose hardware vouches for nothing count against a network's enrollments",async t=>{
 setup(t);const ip="192.0.2.77";let last;
 for(let i=0;i<31;i++)last=(await enroll({ip})).reply;
 assert.equal(last.code,"DEVICE_ENROLLMENT_LIMIT");
});

// --- Key attestation
const {chains}=JSON.parse(fs.readFileSync(path.join(__dirname,"fixtures/key-attestation-chains.json"),"utf8"));
const judge=(name,now,change={})=>{const c=chains[name];return Attestation.level(change.certificates||c.certificates,{spki:new crypto.X509Certificate(Buffer.from(c.certificates[0],"base64")).publicKey.export({type:"spki",format:"der"}),challenge:Buffer.from(c.challenge,"base64"),packageName:c.packageName,signer:c.signer,now:Date.parse(now),...change});};
test("chains of real phones are read and judged without a network",()=>{
 assert.equal(judge("caiman/sdk36/SB_EC_RKP","2025-09-28"),"strongbox");
 assert.equal(judge("caiman/sdk36/TEE_EC_RKP","2025-09-28"),"tee");
 assert.equal(judge("tegu/sdk36/SB_EC_2026_ROOT","2026-02-25"),"strongbox");
 assert.equal(judge("sony-xperia10-iii/sdk33/TEE_EC","2027-01-02"),"tee","factory certificates count after their date, as Google asks");
 assert.equal(judge("caiman/sdk36/SB_EC_RKP","2026-09-28"),"none","remotely issued certificates are short-lived on purpose");
 assert.equal(judge("walleye/sdk27/TEE_EC_NONE","2027-01-02"),"none","an unlocked phone");
 const at="2025-09-28",name="caiman/sdk36/SB_EC_RKP",certificates=chains[name].certificates;
 assert.equal(judge(name,at,{packageName:Attestation.PACKAGE}),"none");assert.equal(judge(name,at,{signer:Attestation.SIGNER}),"none");
 assert.equal(judge(name,at,{challenge:"another"}),"none");assert.equal(judge(name,at,{spki:pair().spki}),"none");
 assert.equal(judge(name,at,{roots:[]}),"none");assert.equal(judge(name,at,{certificates:[certificates[0],...certificates.slice(2)]}),"none");
 for(const broken of ["AAAA",[],["AAAA","AAAA"],certificates.slice(0,-1),certificates.map(c=>c.slice(0,200))])assert.equal(judge(name,at,{certificates:broken}),"none");
});

/** A small certificate authority, to attest the released Aksara the way a phone does. */
const der=(tag,...parts)=>{const body=Buffer.concat(parts),n=body.length;return Buffer.concat([Buffer.from(tag),n<128?Buffer.from([n]):n<256?Buffer.from([129,n]):Buffer.from([130,n>>8,n&255]),body]);};
const seq=(...p)=>der([0x30],...p),set=(...p)=>der([0x31],...p),octet=b=>der([4],Buffer.from(b)),int=n=>der([2],Buffer.from([n])),en=n=>der([10],Buffer.from([n])),oid=hex=>der([6],Buffer.from(hex,"hex"));
const context=(n,...p)=>der(n<31?[0xa0|n]:[0xbf,0x80|(n>>7),n&127],...p),name=text=>seq(set(seq(oid("550403"),der([12],Buffer.from(text)))));
const ECDSA=seq(oid("2a8648ce3d040302"));
function certificate(subject,key,issuer,issuerKey,extension){
 const tbs=seq(context(0,int(2)),int(1),ECDSA,name(issuer),seq(der([23],Buffer.from("200101000000Z")),der([23],Buffer.from("400101000000Z"))),name(subject),key.spki,
  ...(extension?[context(3,seq(seq(oid("2b06010401d679020111"),octet(extension))))]:[]));
 return seq(tbs,ECDSA,der([3],Buffer.from([0]),crypto.sign("sha256",tbs,issuerKey.privateKey))).toString("base64");
}
function described(challenge,{level=1,locked=255,state=0,origin=0,app=Attestation.PACKAGE,signer=Attestation.SIGNER}={}){
 const id=seq(set(seq(octet(app),int(1))),set(octet(Buffer.from(signer,"hex"))));
 return seq(int(100),en(level),int(100),en(level),octet(challenge),octet(""),seq(context(709,octet(id))),
  seq(context(702,int(origin)),context(704,seq(octet("k"),der([1],Buffer.from([locked])),en(state),octet("h")))));
}
test("the released Aksara on a verified phone is trusted, and nothing else is",()=>{
 const root=pair(),batch=pair(),key=pair(),challenge="challenge",roots=[crypto.createHash("sha256").update(root.spki).digest("hex")];
 const top=[certificate("batch",batch,"root",root),certificate("root",root,"root",root)];
 const level=(extension,more={})=>Attestation.level(more.certificates||[certificate("key",key,"batch",batch,extension),...top],{spki:key.spki,challenge,roots});
 assert.equal(level(described(challenge)),"tee");assert.equal(level(described(challenge,{level:2})),"strongbox");
 for(const wrong of [{level:0},{locked:0},{state:1},{origin:2},{app:"io.other"},{signer:"00".repeat(32)}])assert.equal(level(described(challenge,wrong)),"none",JSON.stringify(wrong));
 // A key that was attested for something else signs a certificate with claims of its own.
 const honest=certificate("batch",batch,"root",root,described("other",{app:"io.other"}));
 assert.equal(level(null,{certificates:[certificate("key",key,"batch",batch,described(challenge)),honest,top[1]]}),"none");
});
test("the expected application is the one of the release contract",()=>{
 const release=JSON.parse(fs.readFileSync(path.join(__dirname,"../../contracts/aksara-release.json"),"utf8"));
 assert.equal(Attestation.PACKAGE,release.applicationId);assert.equal(Attestation.SIGNER,release.certificateSha256);
});
