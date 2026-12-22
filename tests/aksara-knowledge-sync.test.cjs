"use strict";
// Product knowledge must reach every inference route, cover the whole product and match the code it describes.
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),{spawnSync}=require("node:child_process");
const root=path.join(__dirname,"..");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const app="android-native/app/src/main/java/my/aksara/nativeapp/";
const B=require("../gateway/netlify/functions/aksara-shared-brain"),G=require("../gateway/netlify/functions/aksara-native-chat"),M=require("../gateway/netlify/functions/aksara-adaptive-mesh");
const fixture=JSON.parse(read("contracts/aksara-brain-retrieval.json")).cases;
const section=id=>B.SECTIONS.find(s=>s.id===id);
const systemFor=(question,extra={})=>G.systemFor(G.validate({nativeProtocol:1,question,history:[],nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["groq"]},...extra}));

test("generated copies and the retrieval fixture are current",()=>{
 const r=spawnSync(process.execPath,[path.join(root,"scripts/sync-aksara-brain.cjs"),"--check"],{encoding:"utf8"});
 assert.equal(r.status,0,r.stderr);
});

test("Malay, English and mixed questions retrieve the knowledge they are about",()=>{
 for(const {id,question,expect,ranked} of fixture){
  assert.deepEqual(B.rank(question),ranked,id);
  if(expect.none){assert.deepEqual(ranked,[],id);continue;}
  if(expect.first)assert.equal(ranked[0],expect.first,id);
  for(const need of expect.includes||[])assert.ok(ranked.includes(need),id+" needs "+need);
  if(expect.maxPerDomain){
   const counts={};for(const s of ranked){const d=section(s).domain;if(d!=="overview")counts[d]=(counts[d]||0)+1;}
   assert.ok(Object.values(counts).every(n=>n<=expect.maxPerDomain),id+" "+JSON.stringify(counts));
  }
 }
});

test("the assembled system context always describes the whole product, not one module",()=>{
 // No section selected at all: the case that used to leave only a Linux-heavy fragment.
 for(const prompt of [systemFor("What can this app do?"),systemFor("Siapa kau?",{knowledgeIds:[]})])
  for(const part of ["Adaptive AI","BYOK","Unified Memory","Voice Notes","Live Translation","Aksara HUB","Words of Wisdom","Beyond the Code","Dashboard","Dynamic Island","Connector","Cortex hanya satu bahagian"])
   assert.ok(prompt.includes(part),part);
 for(const {question} of fixture.filter(c=>c.id.startsWith("broad-"))){
  const prompt=systemFor(question);
  assert.ok(prompt.startsWith(B.PRODUCT_IDENTITY+"\n"));
  assert.ok(prompt.includes(section("aksara-overview").text),question);
 }
});

test("ids from another Brain revision fall back to ranking while an explicit empty list is honoured",()=>{
 const question="How do I delete a memory permanently?";
 assert.ok(systemFor(question,{knowledgeIds:["roster-distinction"]}).includes("KAWALAN MEMORI"));
 assert.ok(!systemFor(question,{knowledgeIds:[]}).includes("KAWALAN MEMORI"));
});

test("knowledge stays bounded: an unrelated question carries no product section",()=>{
 const plain=systemFor("Apakah maksud fotosintesis?");
 assert.ok(!plain.includes("PENGETAHUAN PRODUK RELEVAN"));
 for(const s of B.SECTIONS)assert.ok(s.text.length<=1300,s.id+" "+s.text.length);
 // The gist exists for retrieval and is never sent to a model.
 assert.ok(!systemFor("Terangkan seni bina lengkap Aksara").includes(section("aksara-overview").gist));
});

test("every client route uses the shared Brain and leaves the user's words unchanged",()=>{
 const vm=read(app+"feature/chat/ChatViewModel.kt"),builder=read(app+"feature/chat/ChatInferencePayloadBuilder.kt");
 assert.match(vm,/brain=productKnowledge\(question,previous\)/,"ChatGPT plan");
 assert.match(vm,/val brainKnowledgeIds=productKnowledge\(question,previous\)\.second/,"Adaptive and BYOK");
 assert.match(vm,/product=localProduct/,"on-device");
 assert.match(read(app+"core/network/NativePromptAssembler.kt"),/brain\.identity\([\s\S]{0,80}prepared\.optJSONArray\("knowledgeIds"\)/);
 for(const route of ["PersonalInferenceSession.kt","PublicInferenceEngine.kt"])assert.match(read(app+"core/network/"+route),/NativePromptAssembler\.system\(/,route);
 assert.match(read(app+"feature/voice/VoiceContent.kt"),/AksaraBrain\.load\(context\)\.core/);
 assert.match(builder,/val promptQuestion = if\(publicOnly\) publicQuestion else question\n/);
 // Wording must not decide whether product knowledge or capabilities are supplied.
 assert.doesNotMatch(read(app+"feature/chat/ChatGptPlanRouting.kt"),/capabilityQuestion/);
 assert.doesNotMatch(read(app+"feature/chat/LinuxMigrationContext.kt"),/concernsLinux|runtimeInstruction/);
 assert.doesNotMatch(read(app+"core/network/AksaraBrain.kt"),/memoryNotes|MemoryStore/,"application knowledge is independent of user memory");
});

test("knowledge matches the implemented product",()=>{
 const all=B.CORE+"\n"+B.SECTIONS.map(s=>s.text).join("\n");
 const hub=[...read(app+"feature/chat/AksaraHub.kt").matchAll(/^\s+HubDestination\("([^"]+)"/gm)].map(m=>m[1]);
 assert.ok(hub.length>=4);
 for(const name of hub){assert.ok(section("aksara-hub").text.includes(name),name);assert.ok(B.CORE.includes(name),name);}
 const names={gemini:"Gemini",groq:"Groq",workers_ai:"CloudFlare",openrouter:"OpenRouter",sealion:"SEA-LION",crowllm:"CrowLLM",apisfreellm:"APIsFreeLLM",nararouter:"NaraRouter"};
 for(const id of M.CHAT_PROVIDERS){assert.ok(names[id],"describe new provider "+id);assert.ok(section("adaptive-providers").text.includes(names[id]),id);}
 const attachments=[...read(app+"feature/chat/AttachmentsPopover.kt").matchAll(/AttachmentMenuItem\("([^"]+)","[^"]+","[^"]+"\)/g)].map(m=>m[1]);
 assert.ok(attachments.length>=10);
 for(const name of attachments)assert.ok(all.includes(name),name);
 // Offered connectors are named as available; catalogued-but-not-offered ones only as such.
 const catalog=read(app+"core/mcp/McpConnectorCatalog.kt"),hidden=new Set([...catalog.match(/filterNot \{ it\.id in setOf\(([^)]*)\)/)[1].matchAll(/"([^"]+)"/g)].map(m=>m[1]));
 const [offered,withheld]=section("connectors-catalogue").text.split(/(?<=Slides, dari Attachment atau Settings\/Privacy\.) /);
 const entries=[...catalog.matchAll(/Entry\("(connector-[a-z]+)","([^"]+)"/g)];
 assert.equal(entries.length,13);
 for(const [,id,name] of entries)assert.ok((hidden.has(id)?withheld:offered).includes(name),name);
 assert.match(section("customization").text,/lalai ialah The Art of Returning/);
 assert.match(read(app+"core/design/AksaraAppearance.kt"),/val wallpaper:String="the_art_of_returning"/);
});

test("retired features are described as retired and planned ones as not active",()=>{
 assert.match(section("feature-status").text,/Dibuang: Music Player, Radio dan Video Editor sudah tiada/);
 for(const s of B.SECTIONS)for(const m of s.text.matchAll(/[^.]*(?:Music Player|Video Editor)[^.]*\./g))assert.match(m[0],/dibuang|Dibuang|sudah tiada/,s.id);
 assert.match(section("feature-status").text,/Alibaba \(Cloud\) ialah entri Incoming sahaja/);
 assert.match(section("local-runtimes").text,/masih Evaluating/);
 assert.doesNotMatch(read("README.md"),/Music Player|Video Editor|#\d{3}|Reading Mode/);
});
