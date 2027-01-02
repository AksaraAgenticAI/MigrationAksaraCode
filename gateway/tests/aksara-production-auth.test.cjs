"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),os=require("node:os"),path=require("node:path");
const Auth=require("../netlify/functions/lib/aksara-auth"),Build=require("../netlify/functions/lib/aksara-build"),Device=require("../netlify/functions/lib/aksara-device");
const Gate=require("../scripts/production-gate.cjs"),Chat=require("../netlify/functions/aksara-native-chat"),Installation=require("../netlify/functions/aksara-installation");
const secret="fixture-installation-secret-at-least-32-bytes";
const BEFORE=Auth.LEGACY_END-1,AFTER=Auth.LEGACY_END;
function production(t){Build.context="production";const error=console.error;const lines=[];console.error=(...row)=>lines.push(row.join(" "));t.after(()=>{Build.context=null;console.error=error;});return lines;}
function environment(t,values){const saved={...process.env};for(const key of Object.keys(process.env))if(/^AKSARA_AUTH/.test(key))delete process.env[key];Object.assign(process.env,values);t.after(()=>{for(const key of Object.keys(process.env))if(!(key in saved))delete process.env[key];Object.assign(process.env,saved);});}

test("a production build without working authentication stops before it is published, and says why without a value",()=>{
 const folder=fs.mkdtempSync(path.join(os.tmpdir(),"aksara-gate-")),file=path.join(folder,"build.js");
 const run=env=>{const lines=[],status=Gate.run(env,{file,log:{error:x=>lines.push(x),log:x=>lines.push(x)}});return {status,text:lines.join("\n")};};
 try{
  const bad=[{},{AKSARA_AUTH_SECRET:"short-value"},{AKSARA_AUTH_SECRET:"z".repeat(64)},{AKSARA_AUTH_SECRET:"with a space "+secret},{AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_MODE:"ofF!"},
   {AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_LEGACY:"forever"},{AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_OPERATOR_SECRET:secret},{AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_SECRET_PREVIOUS:"old"}];
  // A context that is not named is production too.
  for(const CONTEXT of ["production",undefined])for(const env of bad){
   const {status,text}=run({...env,CONTEXT});assert.equal(status,1,JSON.stringify(env));assert.match(text,/AKSARA_AUTH/);
   for(const value of Object.values(env))assert.ok(!text.includes(value),"no value is printed");
   assert.ok(!fs.existsSync(file));
  }
  assert.equal(run({CONTEXT:"production",AKSARA_AUTH_SECRET:secret}).status,0);
  assert.equal(require(file).context,"production");
  assert.match(run({CONTEXT:"production",AKSARA_AUTH_SECRET:secret}).text,/Verify enrollment/);
  assert.match(run({CONTEXT:"production",AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_MODE:"enforce"}).text,/Verify legacy/);
  assert.doesNotMatch(run({CONTEXT:"production",AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_MODE:"enforce",AKSARA_AUTH_LEGACY:"deny"}).text,/Verify/);
  assert.equal(run({CONTEXT:"deploy-preview"}).status,0);delete require.cache[file];assert.equal(require(file).context,"deploy-preview");
 }finally{fs.rmSync(folder,{recursive:true,force:true});}
 const config=fs.readFileSync(path.join(__dirname,"../netlify.toml"),"utf8");
 assert.match(config,/command = "npm ci --omit=dev && node scripts\/production-gate\.cjs"/);
 assert.equal((config.match(/command\s*=/g)||[]).length,1,"no context has a build of its own");
});
test("production without a usable secret refuses every protected route, whatever the mode says",async t=>{
 const lines=production(t);
 for(const env of [{},{AKSARA_AUTH_MODE:"off"},{AKSARA_AUTH_MODE:"observe",AKSARA_AUTH_SECRET:"short"},{AKSARA_AUTH_SECRET:"z".repeat(64)}]){
  const who=await Auth.resolve({headers:{}},env);assert.equal(Auth.gate(who).status,503);assert.equal(Auth.gate(who).code,"INSTALLATION_AUTH_MISCONFIGURED");
  assert.equal((await Installation.handler({httpMethod:"POST",headers:{},body:'{"action":"challenge"}'},{env})).statusCode,503);
 }
 assert.equal(lines.length,1,"one line a minute");assert.ok(!/short|zzz/.test(lines[0]));
 environment(t,{AKSARA_AUTH_MODE:"off",AKSARA_GATEWAY_CONTEXT:"test"});
 const ask=plan=>Chat.handler({httpMethod:"POST",headers:{},body:JSON.stringify({nativeProtocol:1,nativePlan:{purpose:plan,task:plan==="health"?"health":"general",effort:"low",providers:["gemini"]},...(plan==="health"?{providerStatus:true}:{question:"hai"})})});
 assert.equal((await ask("chat")).statusCode,503);
 const health=JSON.parse((await ask("health")).body);assert.deepEqual(health.installationAuth,{configured:false,recognised:false});
 process.env.AKSARA_AUTH_SECRET=secret;
 assert.deepEqual(JSON.parse((await ask("health")).body).installationAuth,{configured:true,recognised:false});
});
test("only a preview build, or a local run that says so, may go without a secret",async t=>{
 t.after(()=>{Build.context=null;});
 Build.context="deploy-preview";assert.equal(Auth.config({}).mode,"off");
 Build.context=null;assert.equal(Auth.config({}).mode,"off");
 environment(t,{});delete process.env.AKSARA_GATEWAY_CONTEXT;const error=console.error;console.error=()=>{};t.after(()=>{console.error=error;});
 assert.equal(Auth.config({}).broken,true,"nothing said means production");
});
test("everything that serves phones from before registration ends by itself",async t=>{
 production(t);
 const env=(more={})=>({AKSARA_AUTH_SECRET:secret,...more});
 const old=Auth.mint(env(),BEFORE),event={headers:{"x-aksara-installation":old.token}};
 assert.equal(Auth.gate(Auth.identify(event,env({AKSARA_AUTH_MODE:"enforce"}),BEFORE)),null);
 assert.equal(Auth.gate(Auth.identify({headers:{}},env(),BEFORE)),null);
 for(const AKSARA_AUTH_MODE of ["off","observe","enforce",""])for(const AKSARA_AUTH_LEGACY of ["","allow"])for(const caller of [event,{headers:{}}]){
  const denied=Auth.gate(Auth.identify(caller,env({AKSARA_AUTH_MODE,AKSARA_AUTH_LEGACY}),AFTER));
  assert.equal(denied.status,401);assert.match(denied.error,/Update Aksara|Kemas kini Aksara/);
 }
 assert.equal(Auth.mint(env(),AFTER),null);
 const reply=await Installation.handler({httpMethod:"POST",headers:{},body:"{}"},{env:env(),now:AFTER});
 assert.equal(reply.statusCode,403);assert.equal(JSON.parse(reply.body).code,"DEVICE_REGISTRATION_REQUIRED");
 assert.ok(Auth.LEGACY_END<Date.parse("2027-06-01"),"a later end is a decision of the owner, not of a variable");
});
test("paid pictures are as protected as chat",async t=>{
 production(t);const Quota=require("../netlify/functions/lib/studio-quota");let asked=0;
 const store={getWithMetadata:async()=>{asked++;return null;},setJSON:async()=>({modified:true})};
 const env={AKSARA_AUTH_SECRET:secret,AKSARA_AUTH_MODE:"enforce",STUDIO_HASH_SALT:"fixture-salt-of-sixteen"};
 await assert.rejects(Quota.reserve({headers:{}},1,"image",{store,env}),{status:401});assert.equal(asked,0);
});
test("the operator sees how many answers still go to older installations, and nothing about anybody",async t=>{
 const rows=new Map(),open=Device.openStore;t.after(()=>{Device.openStore=open;Device.reset();});
 const blobs={getWithMetadata:async key=>rows.has(key)?{data:rows.get(key),etag:"e"}:null,setJSON:async(key,value)=>{rows.set(key,structuredClone(value));return {modified:true};},list:async()=>({blobs:[{key:"device/a"}]})};
 Device.openStore=()=>blobs;const now=Date.parse("2027-02-10T10:00:00Z"); // a Wednesday
 for(const kind of ["registered","registered","older","none"])await Device.tally(kind,{now});
 await Device.tally("registered",{now:now+7*86400000});
 const operator="fixture-operator-secret-at-least-32-bytes";
 const reply=await Device.operator({command:"status"},{blobs,now,env:{AKSARA_AUTH_OPERATOR_SECRET:operator},given:operator});
 assert.deepEqual(reply,{answersByWeek:{"2027-02-08":{registered:2,older:1,none:1},"2027-02-15":{registered:1,older:0,none:0}},unprovenThisHour:0,devices:1});
});
test("invented phones cannot fill the storage from many addresses",async()=>{
 const rows=new Map(),limit=2000,hour=Math.floor(Date.now()/3600000);rows.set("unproven",{hour,n:limit-1});
 const blobs={getWithMetadata:async key=>rows.has(key)?{data:rows.get(key),etag:"e"}:null,setJSON:async(key,value)=>{rows.set(key,structuredClone(value));return {modified:true};}};
 const crypto=require("node:crypto"),secrets=[secret],now=Date.now();
 const enroll=at=>{
  const make=()=>{const k=crypto.generateKeyPairSync("ec",{namedCurve:"P-256"}),spki=k.publicKey.export({type:"spki",format:"der"});return {k,encoded:spki.toString("base64url"),id:Device.hash(spki)};};
  const key=make(),session=make(),challenge=Device.challenge(secrets,at);
  return Device.enroll({challenge,key:key.encoded,session:session.encoded,signature:crypto.sign("sha256",Buffer.from(Device.statement("enroll",challenge,key.id,session.id)),key.k.privateKey).toString("base64url")},{secrets,blobs,now:at,admit:()=>true});
 };
 assert.equal((await enroll(now)).trust,"none");
 await assert.rejects(enroll(now),{code:"DEVICE_ENROLLMENT_LIMIT"});assert.equal([...rows.keys()].filter(key=>key.startsWith("device/")).length,1);
 assert.equal((await enroll(now+3600000)).trust,"none");
});
