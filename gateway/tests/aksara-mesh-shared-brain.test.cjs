const test=require("node:test"),assert=require("node:assert/strict");
const B=require("../netlify/functions/aksara-shared-brain"),H=require("../netlify/functions/lib/aksara-horde-queue"),C=require("../studio-antara-config");
// All canonical text (compact core, persona and every retrievable section). Retrieval is covered in the native gateway suite.
const ALL=B.CORE+"\n"+B.PERSONA+"\n"+B.SECTIONS.map(x=>x.text).join("\n");
test("one brain has product, engines and provider boundaries",()=>{for(const name of ["Native System Bridge","Kali Linux","OpenCode","Studio Antara","Deep Research","SEA Lion","Crow LLM","Horde"])assert.ok(ALL.includes(name),name);assert.equal(B.attach(B.attach("task")),B.attach("task"));});
test("Horde signed receipt expires and cannot be modified",()=>{const env={AIHORDE_API_KEY:"test-secret"},id="12345678-1234-1234-1234-123456789abc",now=1790000000000;const receipt=H.issue(id,env,now);assert.equal(H.verify(receipt,env,now),id);assert.throws(()=>H.verify(receipt.replace(/^1/,"2"),env,now));assert.throws(()=>H.verify(receipt,env,now+600001));});
test("Horde Studio square configuration never charges Cloudflare neurons",()=>{const s=C.settings({prompt:"test image",model:"horde"});assert.equal(s.width,512);assert.equal(C.estimate(s),0);assert.throws(()=>C.settings({prompt:"test image",model:"horde",ratio:"9:16"}));});

test("gateway system prompt contains shared brain for each permitted text provider",()=>{const G=require("../netlify/functions/aksara-native-chat"),M=require("../netlify/functions/aksara-adaptive-mesh");for(const id of M.CHAT_PROVIDERS){const r=G.validate({nativeProtocol:1,question:"apa itu Aksara",history:[],knowledgeIds:["system-bridge","adaptive-providers"],nativePlan:{purpose:"chat",task:"general",effort:"low",providers:[id]}});const s=G.systemFor(r);assert.ok(s.includes(B.MARKER));assert.ok(s.includes("Native System Bridge"));assert.ok(s.includes("Adaptive AI:"));}});
test("Horde Studio submits an explicit job and returns a signed receipt without waiting",async()=>{const {createHandler}=require("../netlify/functions/lib/studio-image-handler");const env={AIHORDE_API_KEY:"test-secret"};let calls=0;const handler=createHandler({env,reserve:async()=>async()=>{},fetchImpl:async(url,opts)=>{calls++;assert.match(url,/generate\/async$/);assert.equal(opts.headers.apikey,"test-secret");const body=JSON.parse(opts.body);assert.equal(body.shared,false);assert.equal(body.r2,false);return Response.json({id:"12345678-1234-1234-1234-123456789abc"});}});const result=await handler({httpMethod:"POST",headers:{origin:"https://example.org",host:"example.org","content-type":"application/json"},body:JSON.stringify({model:"horde",prompt:"golden landscape"})});assert.equal(result.statusCode,202);const b=JSON.parse(result.body);assert.ok(b.pending);assert.equal(H.verify(b.ticket,env),"12345678-1234-1234-1234-123456789abc");assert.equal(calls,1);assert.ok(!result.body.includes("test-secret"));});

test("A busy or silent Horde queue does not end a job that is still in it",async()=>{
 const {createHandler}=require("../netlify/functions/lib/studio-image-handler"),Horde=require("../netlify/functions/lib/aksara-horde-queue");
 const env={AIHORDE_API_KEY:"test-secret"},ticket=Horde.issue("12345678-1234-4234-8234-123456789012",env);
 const ask=async fetchImpl=>(await createHandler({env,fetchImpl})({httpMethod:"POST",headers:{origin:"https://example.org",host:"example.org","content-type":"application/json"},body:JSON.stringify({hordeAction:"status",ticket})})).statusCode;
 assert.equal(await ask(async()=>new Response("{}",{status:429})),202);
 assert.equal(await ask(async()=>new Response("{}",{status:503})),202);
 assert.equal(await ask(async()=>{throw new TypeError("fetch failed");}),202);
 // An unknown job or a job the queue gave up on is an answer, not a pause.
 assert.notEqual(await ask(async()=>new Response("{}",{status:404})),202);
 assert.equal(await ask(async()=>Response.json({faulted:true})),502);
});

test("CrowLLM rejects a paid suffix and unknown metadata",()=>{const M=require("../netlify/functions/aksara-adaptive-mesh"),id="solar-mini4:free";assert.equal(M.crowZeroPrice({data:[{model_name:id,model_ratio:0,quota_type:0}]},id),true);for(const row of [{model_name:id,model_ratio:0.15},{model_name:id},{model_name:id,model_ratio:0,quota_type:1,model_price:1}])assert.equal(M.crowZeroPrice({data:[row]},id),false);});

test("Shared Brain keeps current product architecture without overstating providers",()=>{
 assert.equal(B.REVISION,require("../../contracts/aksara-brain.json").revision);
 assert.match(ALL,/jurnal undo tersulit pada peranti menyimpan generasi asal/);
 assert.match(ALL,/skrin recovery menawarkan Retry/);
 assert.match(ALL,/lalai ialah The Stillness of Ivory/);
 assert.match(ALL,/Tiada pilihan Living atau Video dalam aplikasi/);
 assert.match(ALL,/LIQUID TOUCH sudah dibuang/);
 assert.match(ALL,/GRAVITY DAN REVERSE GRAVITY sudah dibuang/);
 assert.match(ALL,/wallpaper hidup sistem Android kekal/);
 const Mesh=require("../netlify/functions/aksara-adaptive-mesh");
 assert.deepEqual(Mesh.CHAT_PROVIDERS,["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter","ilmu"]);
 for(const value of ["BYOK","Hybrid","Camera","Lightning Browser","E5-Small","Knowledge Graph","Documents","MCP","Evaluation","Benchmark","ILMU TTS","AI Horde","ApisFree LLM","Kilo","SEA Lion","Crow LLM"])assert.ok(ALL.includes(value),value);
 // Kilo serves Adaptive Chat from the device and no provider is promised to be online.
 assert.match(ALL,/Kilo digunakan oleh Adaptive dalam Chat, bukan oleh agent Cortex/);
 assert.match(ALL,/Configured atau Ready bukan bukti Online/);
 // Chat Skill Plugins/registry were retired; Skills and generic MCP live in Cortex.
 for(const gone of ["Aksara Intelligence V9","100 core playbook","Skill (dahulu Skill Plugins)"])assert.ok(!ALL.includes(gone),gone);
 assert.match(ALL,/Skill dan MCP generik diuruskan dalam Cortex \(ruang Code\), bukan Chat/);
 assert.match(ALL,/22 MiB/);
 assert.match(ALL,/tiga halaman/);
 assert.match(ALL,/Memory OFF/);
 assert.match(ALL,/jangan samakan Kali PRoot dengan Cortex Ubuntu/);
 assert.equal(B.attach(B.attach("task")),B.attach("task"));
});

test("post-Forge shared identity is consistent with product boundaries",()=>{
 const fs=require("node:fs"),path=require("node:path");
 const assets=path.resolve(__dirname,"../../android-native/app/src/main/assets");
 const canonical=fs.readFileSync(path.resolve(__dirname,"../../contracts/aksara-brain.json"),"utf8");
 assert.equal(fs.readFileSync(path.join(assets,"aksara-brain.json"),"utf8"),canonical,"Android asset is the generated canonical contract");
 assert.equal(fs.readFileSync(path.resolve(__dirname,"../netlify/functions/lib/aksara-brain.generated.json"),"utf8"),canonical,"gateway copy is the generated canonical contract");
 assert.ok(!fs.existsSync(path.join(assets,"shared-brain.txt")),"the monolithic prompt asset is retired");
 const voice=fs.readFileSync(path.join(assets,"voice-adaptive-policy.txt"),"utf8");
 assert.match(voice,/VOICE ADAPTIVE/);assert.doesNotMatch(voice,/MOD CAHAYA|MOD GELAP|AKSARA SHARED BRAIN/);
 assert.match(ALL,/Forge ialah infrastruktur pembangunan/);
 assert.match(ALL,/pengguna tidak perlu mendaftar, menaip token atau memasukkan API key/);
 assert.match(ALL,/Cortex dibuka dengan Code pada navigasi bawah, fail Linux melalui Storage dalam Cortex, dan System Monitor dalam Global Settings/);
 assert.match(ALL,/GLOBAL SETTINGS dibuka dengan ikon di kanan atas Chat, Code, Core dan Explore/);
 assert.match(ALL,/Cortex ada Dashboard sendiri/);
});

test("current merged knowledge distinguishes connectors, fallback and provider receipts",()=>{for(const value of ["Unified Memory","Connectors","host-key pinning","Change API Key","Intelligence Inspector","Askesis"])assert.ok(ALL.includes(value),value);assert.match(ALL,/Nama vendor dalam mesej pengguna tidak menukar provider/);});

test("Aksara product name and current knowledge remain provider-neutral",()=>{assert.match(ALL,/Identiti tunggal aplikasi ialah Aksara,/);assert.doesNotMatch(ALL,/Aksara A\.I/i);for(const fact of ["Connector","Web Search sentiasa tersedia","E5-Small ialah laluan lalai","Askesis (On-Device LLM)","Context Sharing"])assert.ok(ALL.includes(fact),fact);});

test("the same product identity leads system context without matching the user's wording",()=>{
 const fs=require("node:fs"),path=require("node:path");
 const G=require("../netlify/functions/aksara-native-chat");
 const M=require("../netlify/functions/aksara-adaptive-mesh");
 const app=path.resolve(__dirname,"../../android-native/app/src/main");
 const kotlin=fs.readFileSync(path.join(app,"java/my/aksara/nativeapp/feature/chat/NativeIdentity.kt"),"utf8");
 assert.ok(kotlin.includes('const val productInstruction = '+JSON.stringify(B.PRODUCT_IDENTITY)));
 const local=kotlin.split("\n").find(line=>line.trimStart().startsWith('const val localInstruction = "'));
 assert.ok(local,"Askesis requires an explicit compact identity instruction");
 const shortIdentity=JSON.parse(local.slice(local.indexOf('"')));
 assert.match(B.PRODUCT_IDENTITY,/^You are Aksara, a standalone Android app built by Shaiful Ridhwan\./);
 assert.match(shortIdentity,/^You are Aksara, a local Android assistant built by Shaiful Ridhwan\./);
 assert.match(shortIdentity,/No web or tools\./);
 assert.ok(shortIdentity.length<B.PRODUCT_IDENTITY.length,"the same identity should not force the long cloud prompt into Askesis");
 const localRoute=fs.readFileSync(path.join(app,"java/my/aksara/nativeapp/feature/chat/LocalChatRoute.kt"),"utf8");
 assert.match(localRoute,/append\(NativeIdentity\.localInstruction\)/);
 assert.equal(JSON.parse(fs.readFileSync(path.join(app,"assets/aksara-brain.json"),"utf8")).productIdentity,B.PRODUCT_IDENTITY);
 for(const id of M.CHAT_PROVIDERS)for(const question of [
  "siapa buat kau",
  "Sape yang reka app ni ek?",
  "How is Aksara different from APIsFreeLLM?",
  "Cerita pasal cahaya bulan."
 ]){
  const r=G.validate({nativeProtocol:1,question,history:[],nativePlan:{purpose:"chat",task:"general",effort:"low",providers:[id]}});
  assert.equal(r.q,question);
  assert.ok(G.systemFor(r).startsWith(B.PRODUCT_IDENTITY+"\n"),id);
 }
});
