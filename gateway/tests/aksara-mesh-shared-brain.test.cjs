const test=require("node:test"),assert=require("node:assert/strict");
const B=require("../netlify/functions/aksara-shared-brain"),H=require("../netlify/functions/lib/aksara-horde-queue"),C=require("../studio-antara-config");
test("one brain has product, engines and provider boundaries",()=>{for(const name of ["Native System Bridge","Kali Linux","OpenCode","Hermes","/agent","Studio Antara","Deep Research","SEA-LION","CrowLLM","AI Horde"])assert.ok(B.IDENTITY.includes(name),name);assert.equal(B.attach(B.attach("task")),B.attach("task"));});
test("Horde signed receipt expires and cannot be modified",()=>{const env={AIHORDE_API_KEY:"test-secret"},id="12345678-1234-1234-1234-123456789abc",now=1790000000000;const receipt=H.issue(id,env,now);assert.equal(H.verify(receipt,env,now),id);assert.throws(()=>H.verify(receipt.replace(/^1/,"2"),env,now));assert.throws(()=>H.verify(receipt,env,now+600001));});
test("Horde Studio square configuration never charges Cloudflare neurons",()=>{const s=C.settings({prompt:"test image",model:"horde"});assert.equal(s.width,512);assert.equal(C.estimate(s),0);assert.throws(()=>C.settings({prompt:"test image",model:"horde",ratio:"9:16"}));});

test("gateway system prompt contains shared brain for each permitted text provider",()=>{const G=require("../netlify/functions/aksara-native-chat"),M=require("../netlify/functions/aksara-adaptive-mesh");for(const id of M.CHAT_PROVIDERS){const r=G.validate({nativeProtocol:1,question:"apa itu Aksara",history:[],nativePlan:{purpose:"chat",task:"general",effort:"low",providers:[id]}});const s=G.systemFor(r);assert.ok(s.includes("AKSARA SHARED BRAIN V14"));assert.ok(s.includes("Native System Bridge"));assert.ok(s.includes("Adaptive AI:"));}});
test("Horde Studio submits an explicit job and returns a signed receipt without waiting",async()=>{const {createHandler}=require("../netlify/functions/lib/studio-image-handler");const env={AIHORDE_API_KEY:"test-secret"};let calls=0;const handler=createHandler({env,reserve:async()=>async()=>{},fetchImpl:async(url,opts)=>{calls++;assert.match(url,/generate\/async$/);assert.equal(opts.headers.apikey,"test-secret");const body=JSON.parse(opts.body);assert.equal(body.shared,false);assert.equal(body.r2,false);return Response.json({id:"12345678-1234-1234-1234-123456789abc"});}});const result=await handler({httpMethod:"POST",headers:{origin:"https://example.org",host:"example.org","content-type":"application/json"},body:JSON.stringify({model:"horde",prompt:"golden landscape"})});assert.equal(result.statusCode,202);const b=JSON.parse(result.body);assert.ok(b.pending);assert.equal(H.verify(b.ticket,env),"12345678-1234-1234-1234-123456789abc");assert.equal(calls,1);assert.ok(!result.body.includes("test-secret"));});

test("CrowLLM rejects a paid suffix and unknown metadata",()=>{const M=require("../netlify/functions/aksara-adaptive-mesh"),id="solar-mini4:free";assert.equal(M.crowZeroPrice({data:[{model_name:id,model_ratio:0,quota_type:0}]},id),true);for(const row of [{model_name:id,model_ratio:0.15},{model_name:id},{model_name:id,model_ratio:0,quota_type:1,model_price:1}])assert.equal(M.crowZeroPrice({data:[row]},id),false);});

test("Shared Brain V14 reflects the merged P2.5 product architecture without overstating providers",()=>{
 assert.equal(B.REVISION,14);
 const Mesh=require("../netlify/functions/aksara-adaptive-mesh");
 assert.deepEqual(Mesh.CHAT_PROVIDERS,["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","kilo"]);
 for(const value of ["BYOK","Hybrid","Camera Vision","Aksara Browser","Skill Plugins","E5-Small","Knowledge Graph","Documents","MCP","Evaluation & Benchmark","Gemini Live","AI Horde","Aksara Intelligence V9","100 core playbook","40 adaptasi NVIDIA","10 adaptasi Hermes","APIsFreeLLM","Kilo Gateway","SEA-LION","CrowLLM"])assert.ok(B.IDENTITY.includes(value),value);
 assert.match(B.IDENTITY,/bukan sebahagian daripada CHAT_PROVIDERS semasa/);
 assert.match(B.IDENTITY,/22 MiB/);
 assert.match(B.IDENTITY,/tiga halaman/);
 assert.match(B.IDENTITY,/Memory OFF/);
 assert.match(B.IDENTITY,/jangan samakan Kali PRoot dengan Cortex Ubuntu/);
 assert.equal(B.attach(B.attach("task")),B.attach("task"));
});

test("post-Forge shared identity is consistent with product boundaries",()=>{
 const fs=require("node:fs"),path=require("node:path");
 const assets=path.resolve(__dirname,"../../android-native/app/src/main/assets");
 assert.equal(fs.readFileSync(path.join(assets,"shared-brain.txt"),"utf8").trimEnd(),B.IDENTITY);
 for(const mode of ["cahaya","gelap"])assert.ok(fs.readFileSync(path.join(assets,"voice-web-brain-"+mode+".txt"),"utf8").includes(B.IDENTITY));
 assert.match(B.IDENTITY,/Forge ialah infrastruktur pembangunan/);
 assert.match(B.IDENTITY,/Alibaba Cloud ialah Incoming sahaja/);
 assert.match(B.IDENTITY,/Chat \| Code ialah navigasi semasa/);
});

test("anonymous Studio fallback respects dimensions, seed, privacy and operator gates",()=>{
 const A=require("../netlify/functions/lib/studio-anonymous-fallback"),C=require("../studio-antara-config");
 const env={AKSARA_POLLINATIONS_IMAGE_VERIFIED:"true",AKSARA_KAVEL_EXPERIMENT_VERIFIED:"true",AKSARA_STUDIO_QUEUE_SECRET:"s".repeat(40)};
 const small=C.settings({model:"klein",ratio:"1:1",quality:"balanced",prompt:"a blue circle"});
 const large=C.settings({model:"schnell",ratio:"1:1",prompt:"a blue circle"});
 assert.equal(A.choose({anonymousFallback:true},small,env),"pollinations");
 assert.equal(A.choose({anonymousFallback:true},large,env),"kavel");
 assert.equal(A.choose({anonymousFallback:true},large,{}),null);
 assert.equal(A.choose({},large,env),null);
 assert.equal(A.choose({anonymousFallback:true,seed:42},small,env),null);
 assert.equal(A.choose({anonymousFallback:true}, {...small,prompt:"password private"},env),null);
});
test("Kavel asynchronous fallback uses stable wallet, signed receipt, bounded images and quota-wall detection",async()=>{
 const A=require("../netlify/functions/lib/studio-anonymous-fallback"),C=require("../studio-antara-config");
 const env={AKSARA_KAVEL_EXPERIMENT_VERIFIED:"true",AKSARA_STUDIO_QUEUE_SECRET:"s".repeat(40)};
 const id="12345678-1234-1234-1234-123456789abc",s=C.settings({model:"schnell",prompt:"a blue circle"});
 let wallet="",calls=0;
 const raw=Buffer.alloc(120);Buffer.from([137,80,78,71,13,10,26,10]).copy(raw);raw.writeUInt32BE(1024,16);raw.writeUInt32BE(1024,20);
 const fetchImpl=async(url,opts)=>{
   calls++;assert.equal(opts.redirect,"error");
   if(String(url).endsWith("/generate")){
     assert.equal(opts.headers.Authorization,undefined);
     if(wallet)assert.equal(opts.headers["x-anon-id"],wallet);
     wallet=opts.headers["x-anon-id"];
     assert.equal(JSON.parse(opts.body).scene,"text-to-image");
     return Response.json({code:0,data:{id,status:"pending"}});
   }
   if(String(url).includes("anon-query")){
     assert.equal(opts.headers["x-anon-id"],wallet);
     return Response.json({code:0,data:{status:calls===2?"processing":calls===3?"pending":"success",images:["https://cdn.kavel.ai/uploads/kie/image/test.webp"],watermarked:[true]}});
   }
   assert.match(String(url),/^https:\/\/cdn\.kavel\.ai\//);
   return new Response(raw,{headers:{"content-type":"image/png"}});
 };
 const started=await A.start("kavel",s,s.prompt,{env,fetchImpl});
 assert.equal(started.queueProvider,"kavel");assert.equal(A.verify(started.ticket,env),id);
 assert.throws(()=>A.verify(started.ticket.replace(/.$/,"z"),env));
 assert.equal((await A.poll(started.ticket,{env,fetchImpl})).pending,true);
 assert.equal((await A.poll(started.ticket,{env,fetchImpl})).pending,true);
 const done=await A.poll(started.ticket,{env,fetchImpl});
 assert.equal(done.width,1024);assert.equal(done.watermarked,true);assert.match(done.modelName,/Kavel/);
 await assert.rejects(A.start("kavel",s,s.prompt,{env,fetchImpl:async()=>Response.json({code:0,data:{wall:true,reason:"anon_credits"}})}),e=>e.status===429);
 await assert.rejects(A.poll(started.ticket,{env,fetchImpl:async()=>Response.json({code:0,data:{status:"success",images:["https://example.org/private"],watermarked:[true]}})}),/URL hasil Kavel/);
});
