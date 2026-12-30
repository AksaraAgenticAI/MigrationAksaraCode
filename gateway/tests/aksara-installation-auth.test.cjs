"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const Auth=require("../netlify/functions/lib/aksara-auth");
const Guard=require("../netlify/functions/aksara-global-guard-v5");
const Installation=require("../netlify/functions/aksara-installation");
const Quota=require("../netlify/functions/lib/studio-quota");
const secret="s".repeat(40);
const env=(extra={})=>({AKSARA_AUTH_SECRET:secret,...extra});
const event=(token,ip="203.0.113.7")=>({headers:{"x-nf-client-connection-ip":ip,...(token?{"x-aksara-installation":token}:{})}});

test("authentication is off without a sufficiently long secret",()=>{
 assert.equal(Auth.config({}).mode,"off");
 assert.equal(Auth.config({AKSARA_AUTH_SECRET:"short"}).mode,"off");
 assert.equal(Auth.mint({}),null);
 assert.equal(Auth.gate(Auth.identify(event(),{})),null);
});

test("enforcement without a usable secret refuses instead of switching itself off",async()=>{
 for(const e of [{AKSARA_AUTH_MODE:"enforce"},{AKSARA_AUTH_MODE:"enforce",AKSARA_AUTH_SECRET:"short"},{AKSARA_AUTH_MODE:"enforced"}]){
  assert.equal(Auth.gate(Auth.identify(event(),e)).status,503);assert.equal(Auth.mint(e),null);
  assert.equal((await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"198.51.100.9"}},{env:e})).statusCode,503);
 }
 assert.equal(Auth.gate(Auth.identify(event(),{AKSARA_AUTH_MODE:"observe"})),null);
 assert.equal(Auth.gate(Auth.identify(event(),env({AKSARA_AUTH_MODE:" "}))),null);
 assert.equal(Auth.gate(Auth.identify(event(),env({AKSARA_AUTH_MODE:"enforced"}))).status,401);
});

test("tokens verify, expire and reject tampering",()=>{
 const now=Date.now(),{token,installation}=Auth.mint(env(),now);
 assert.equal(Auth.verify(token,env(),now).installation,installation);
 assert.equal(Auth.verify(token,env({AKSARA_AUTH_SECRET:"t".repeat(40)}),now),null);
 assert.equal(Auth.verify(token.slice(0,-2)+"xx",env(),now),null);
 assert.equal(Auth.verify(token,env(),now+181*24*3600*1000),null);
 assert.equal(Auth.verify("v1.nothex.123.sig",env(),now),null);
 assert.equal(Auth.verify(undefined,env(),now),null);
});

test("observe mode keys by installation but never blocks; enforce rejects missing tokens",()=>{
 const {token,installation}=Auth.mint(env());
 const withToken=Auth.identify(event(token),env());
 assert.equal(withToken.key,"inst:"+installation);
 const anon=Auth.identify(event(),env());
 assert.equal(anon.key,"203.0.113.7");
 assert.equal(Auth.gate(anon),null);
 const strict=Auth.identify(event(),env({AKSARA_AUTH_MODE:"enforce"}));
 assert.equal(Auth.gate(strict).status,401);
 assert.equal(Auth.gate(Auth.identify(event(token),env({AKSARA_AUTH_MODE:"enforce"}))),null);
 // Two installations behind one carrier IP no longer share a rate-limit identity.
 const other=Auth.mint(env());
 assert.notEqual(Auth.identify(event(other.token),env()).key,withToken.key);
});

test("installation endpoint mints, is rate limited per IP and reports off mode",async()=>{
 const off=await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"198.51.100.1"}},{env:{}});
 assert.equal(JSON.parse(off.body).mode,"off");
 const ok=await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"198.51.100.2"}},{env:env()});
 assert.equal(ok.statusCode,200);assert.ok(Auth.verify(JSON.parse(ok.body).token,env()));
 let last;for(let i=0;i<7;i++)last=await Installation.handler({httpMethod:"POST",headers:{"x-nf-client-connection-ip":"198.51.100.3"}},{env:env()});
 assert.equal(last.statusCode,429);
 assert.equal((await Installation.handler({httpMethod:"GET",headers:{}},{env:env()})).statusCode,405);
});

test("shared guard is active by default once the store is configured and can be disabled",()=>{
 assert.equal(Guard.active({}),false);
 assert.equal(Guard.active({AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io"}),true);
 assert.equal(Guard.active({AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io",AKSARA_V5_GLOBAL_GUARD:"false"}),false);
 // A half-configured implicit guard must not take the gateway down; an explicit one stays strict.
 assert.equal(Guard.config({AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io"}).enabled,false);
 assert.throws(()=>Guard.config({AKSARA_V5_GLOBAL_GUARD:"true",AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io"}));
});

test("shared guard applies per-minute and optional daily allowances",async()=>{
 const base={AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io",AKSARA_V5_REDIS_REST_TOKEN:"t".repeat(20),AKSARA_V5_RATE_SALT:"r".repeat(30),AKSARA_V5_PER_MINUTE:"5",AKSARA_V5_PER_DAY:"2"};
 const counts=new Map();
 const fetchImpl=async(url,init)=>{const key=JSON.parse(init.body)[3];counts.set(key,(counts.get(key)||0)+1);return {ok:true,json:async()=>({result:counts.get(key)})};};
 const call=()=>Guard.reserve({ip:"inst:abc",env:base,fetchImpl,now:1_700_000_000_000});
 await call();await call();
 await assert.rejects(call,e=>e.status===429&&/Daily/.test(e.message));
 for(const key of counts.keys())assert.ok(!key.includes("inst:abc"),"raw identifier is never stored");
});

test("studio quota is keyed by installation and lease cap is configurable",async()=>{
 const state=new Map();
 const store={getWithMetadata:async k=>state.has(k)?{data:JSON.parse(state.get(k)),etag:"e"}:null,setJSON:async(k,v)=>{state.set(k,JSON.stringify(v));return {modified:true};}};
 const now=Date.now();
 const a=Auth.mint(env(),now).token,b=Auth.mint(env(),now).token;
 const ev=t=>({headers:{"x-nf-client-connection-ip":"203.0.113.9","x-aksara-installation":t}});
 const saved={...process.env};Object.assign(process.env,env(),{STUDIO_MAX_LEASES:"3",STUDIO_HASH_SALT:"test-salt-0123456789abcdef"});
 try{
  await Quota.reserve(ev(a),10,"image",{store,now});await Quota.reserve(ev(b),10,"image",{store,now});await Quota.reserve(ev(a),10,"image",{store,now});
  await assert.rejects(()=>Quota.reserve(ev(b),10,"image",{store,now}),e=>e.status===429);
  const day=JSON.parse([...state.values()][0]);
  assert.equal(Object.keys(day.users).length,2,"two installations behind one IP keep separate allowances");
 }finally{for(const k of ["AKSARA_AUTH_SECRET","STUDIO_MAX_LEASES","STUDIO_HASH_SALT"])if(saved[k]===undefined)delete process.env[k];else process.env[k]=saved[k];}
});

test("Studio quota refuses to run without a dedicated salt and never falls back to a provider credential",async()=>{
 const store={getWithMetadata:async()=>null,setJSON:async()=>({modified:true})};
 const ev={headers:{"x-nf-client-connection-ip":"203.0.113.9"}};
 const saved={...process.env};delete process.env.STUDIO_HASH_SALT;process.env.CLOUDFLARE_API_TOKEN="provider-credential-must-not-be-used";
 try{await assert.rejects(()=>Quota.reserve(ev,10,"image",{store,now:Date.now()}),e=>e.status===503&&/STUDIO_HASH_SALT/.test(e.message));}
 finally{for(const k of ["STUDIO_HASH_SALT","CLOUDFLARE_API_TOKEN"])if(saved[k]===undefined)delete process.env[k];else process.env[k]=saved[k];}
});

test("voice uses a bounded distinct minute lane, honors an explicit smaller cap, and shares configured daily allowance",async()=>{
 const base={AKSARA_V5_REDIS_REST_URL:"https://x.upstash.io",AKSARA_V5_REDIS_REST_TOKEN:"t".repeat(20),AKSARA_V5_RATE_SALT:"r".repeat(30)};
 const counts=new Map(),now=1_700_000_000_000;
 const fetchImpl=async(url,init)=>{const key=JSON.parse(init.body)[3];counts.set(key,(counts.get(key)||0)+1);return {ok:true,json:async()=>({result:counts.get(key)})};};
 const call=(ip,purpose,extra={})=>Guard.reserve({ip,purpose,env:{...base,...extra},fetchImpl,now});
 for(let i=0;i<60;i++)assert.equal((await call("inst:one","voice")).limit,60);
 await assert.rejects(call("inst:one","voice"),{status:429});
 assert.equal((await call("inst:one","chat")).limit,12);
 for(let i=0;i<3;i++)assert.equal((await call("inst:two","voice",{AKSARA_V5_PER_MINUTE:"3"})).limit,3);
 await assert.rejects(call("inst:two","voice",{AKSARA_V5_PER_MINUTE:"3"}),{status:429});
 const daily={AKSARA_V5_PER_DAY:"2"};
 await call("inst:daily","voice",daily);await call("inst:daily","chat",daily);
 await assert.rejects(call("inst:daily","voice",daily),e=>e.status===429&&/Daily/.test(e.message));
});
