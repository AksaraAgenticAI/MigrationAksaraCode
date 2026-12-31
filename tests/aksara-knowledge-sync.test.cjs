"use strict";
// Product knowledge must reach every inference route, cover the whole product and match the code it describes.
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),{spawnSync}=require("node:child_process");
const root=path.join(__dirname,"..");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const app="android-native/app/src/main/java/my/aksara/nativeapp/";
const B=require("../gateway/netlify/functions/aksara-shared-brain"),G=require("../gateway/netlify/functions/aksara-native-chat"),M=require("../gateway/netlify/functions/aksara-adaptive-mesh");
const fixture=JSON.parse(read("contracts/aksara-brain-retrieval.json")).cases;
const inventory=JSON.parse(read("contracts/aksara-brain-features.json"));
const section=id=>B.SECTIONS.find(s=>s.id===id);
const systemFor=(question,extra={})=>G.systemFor(G.validate({nativeProtocol:1,question,history:[],nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["groq"]},...extra}));

test("always-on Shared Brain stays under the Android compact-core contract",()=>{
 assert.ok(B.CORE.length<4000,"core must stay compact (<4000 characters)");
 assert.ok(B.CORE.includes("ILMU AI suara lalai"));
});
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

test("a question about Aksara itself gets the overview, also after another subject",()=>{
 for(const q of ["explain aksara","Terangkan Aksara","apa itu aksara?"])
  assert.ok(B.knowledgeFor({purpose:"chat",q,history:[{role:"user",content:"Apa itu Liquid Touch?"},{role:"assistant",content:"Air pada wallpaper."}]}).includes("\n"+section("aksara-overview").text),q);
 assert.notDeepEqual(B.rank("puisi aksara"),["aksara-overview"]);
});

test("every section can be found by a natural question and reaches the prompt",()=>{
 const wanted=new Set();
 for(const {id,question,expect} of fixture){
  const need=[expect.first,...(expect.includes||[])].filter(Boolean),prompt=systemFor(question,{nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["groq","gemini"]}});
  for(const s of need){wanted.add(s);assert.ok(prompt.includes(section(s).text),id+" sends "+s);}
 }
 assert.deepEqual(B.SECTIONS.map(s=>s.id).filter(id=>!wanted.has(id)),[],"sections without a question in aksara-brain-retrieval.json");
});

test("a question about several features carries each of them",()=>{
 const prompt=systemFor("Terangkan identiti Aksara, siapa pembangun kau, apa itu Cortex, Liquid Touch dan Reverse Gravity.");
 for(const fact of ["Shaiful Ridhwan membangunkan Aksara","Ubuntu","LIQUID TOUCH sudah dibuang","GRAVITY DAN REVERSE GRAVITY sudah dibuang"])assert.ok(prompt.includes(fact),fact);
});

test("a route that sends only the core can still tell the experience features apart",()=>{
 const core=systemFor("Apa itu Liquid Touch dan Reverse Gravity?",{knowledgeIds:[]});
 assert.ok(!core.includes("PENGETAHUAN PRODUK RELEVAN"));
 assert.match(core,/Dynamic Island, Fluidity, Liquid Glass, tema, warna, wallpaper pegun dalam aplikasi/);
 assert.doesNotMatch(core,/Liquid Touch|Reverse Gravity/);
 // Not knowing a feature is not evidence that it does not exist.
 assert.match(core,/kata belum pasti; jangan nafikan kewujudannya atau gantikan dengan fungsi lain/);
});

test("the feature inventory matches the source, the owning section and the core",()=>{
 const {features,retired}=inventory,has=(text,name)=>text.toLowerCase().includes(name.toLowerCase());
 assert.equal(new Set(features.map(f=>f.name)).size,features.length,"one owner per feature");
 for(const {name,section:id,source,core} of features){
  assert.ok(section(id),name+": unknown section "+id);
  assert.ok(has(section(id).text,name),id+" explains "+name);
  if(core)assert.ok(B.CORE.includes(name),"core names "+name);
  assert.ok(source.length,name);
  for(const file of source)assert.ok(fs.existsSync(path.join(root,file)),name+": "+file+" is gone. Update the Brain and the inventory together.");
 }
 // A new feature package cannot ship without an owner in the inventory.
 const packages=fs.readdirSync(path.join(root,app,"feature"),{withFileTypes:true}).filter(d=>d.isDirectory()).map(d=>d.name).filter(n=>!["splash","tools"].includes(n));
 for(const name of packages)assert.ok(features.some(f=>f.source.some(s=>s.startsWith(app+"feature/"+name+"/"))),"feature/"+name+" has no entry in aksara-brain-features.json");
 for(const name of retired.names){
  assert.ok(has(section(retired.section).text,name),"retired: "+name);
  assert.ok(!B.CORE.includes(name),"the core must not advertise "+name);
  assert.ok(!features.some(f=>f.name===name),name);
 }
});

test("the assembled system context always describes the whole product, not one module",()=>{
 // No section selected at all: the case that used to leave only a Linux-heavy fragment.
 for(const prompt of [systemFor("What can this app do?"),systemFor("Siapa kau?",{knowledgeIds:[]})])
  for(const part of ["Adaptive AI","BYOK","Unified Memory","Voice Notes","Live Translation","Browser","Generate Image","Words of Wisdom","Dashboard","Dynamic Island","Connector","Cortex hanya satu bahagian"])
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
 for(const s of B.SECTIONS){
  assert.ok(s.text.trim().length>0&&s.text.length<=1300,s.id+" "+s.text.length);
  assert.equal(B.knowledgeFor({knowledgeIds:[s.id]}).split("\n").slice(1).join("\n"),s.text,s.id);
 }
 // The gist exists for retrieval and is never sent to a model.
 assert.ok(!systemFor("Terangkan seni bina lengkap Aksara").includes(section("aksara-overview").gist));
});

test("every client route uses the shared Brain and leaves the user's words unchanged",()=>{
 const vm=read(app+"feature/chat/ChatViewModel.kt"),builder=read(app+"feature/chat/ChatInferencePayloadBuilder.kt");
 assert.match(vm,/val brainKnowledgeIds=productKnowledge\(question,turn\.previous\)\.second/,"Adaptive and BYOK");
 assert.match(read(app+"feature/chat/ChatOnDeviceTurn.kt"),/host\.productKnowledge\(/,"on-device");
 assert.match(read(app+"core/network/NativePromptAssembler.kt"),/append\(brain\.identity\)[\s\S]*brain\.knowledge\(prepared\.optJSONArray\("knowledgeIds"\)/);
 for(const route of ["PersonalInferenceSession.kt","PublicInferenceEngine.kt"])assert.match(read(app+"core/network/"+route),/NativePromptAssembler\.system\(/,route);
 const voice=read(app+"feature/voice/VoiceChatTurnAdapter.kt");
 assert.match(voice,/AksaraBrain\.load\(context\)/);
 assert.match(voice,/brain\.select\(question\)/);
 assert.match(voice,/\.put\("voiceTurn",true\)/);
 assert.match(voice,/api\.chat\(payload,transportAudit=true\)/,"same native text route with privacy-safe timing receipts");
 const policy=read("android-native/app/src/main/assets/voice-adaptive-policy.txt");
 const voiceSystem=systemFor("Terangkan E5-Small",{voiceTurn:true,voiceLanguage:"ms"});
 assert.ok(voiceSystem.includes(policy.trim()),"gateway voice uses generated policy");
 assert.ok(voiceSystem.includes(B.PRODUCT_IDENTITY),"voice uses canonical identity");
 assert.ok(!systemFor("Terangkan E5-Small").includes(policy.trim()),"ordinary chat not changed");
 assert.match(read(app+"core/network/AksaraBrain.kt"),/assets.open\("voice-adaptive-policy.txt"\)/);
 assert.match(read(app+"core/network/NativePromptAssembler.kt"),/prepared.optBoolean\("voiceTurn"\)[\s\S]*append\(brain.voicePolicy\)/);

 assert.match(builder,/val promptQuestion = if\(publicOnly\) publicQuestion else question\n/);
 // Wording must not decide whether product knowledge or capabilities are supplied.
 assert.doesNotMatch(read(app+"core/network/AksaraBrain.kt"),/memoryNotes|MemoryStore/,"application knowledge is independent of user memory");
});

test("knowledge matches the implemented product",()=>{
 const all=B.CORE+"\n"+B.SECTIONS.map(s=>s.text).join("\n");
 // Dashboard entries and the screens that replaced the Hub are described where they really are.
 const panel=read(app+"feature/dashboard/DashboardPanel.kt")+read(app+"feature/dashboard/DashboardModules.kt"),settings=read(app+"feature/chat/AksaraSettings.kt"),dashboard=section("aksara-dashboard").text;
 for(const name of ["Words of Wisdom","Puisi Gaya Bebas","New Chat","Pinned","Chats"]){assert.ok(panel.includes('"'+name+'"'),name);assert.ok(dashboard.includes(name),name);}
 for(const name of ["Cortex","Shared Workspace","System Monitor"])assert.ok(!settings.includes('"'+name+'"'),name);
 for(const name of ["Cortex","Storage","System Monitor"])assert.ok(dashboard.includes(name),name);
 const cards=read(app+"feature/dashboard/DashboardModules.kt");
 for(const name of ["Browser","Literature","Today"]){assert.ok(cards.includes('"'+name+'"'),name);assert.ok(dashboard.includes(name),name);}
 assert.match(dashboard,/Aksara HUB sudah tiada/);
 // A card added to Explore AKSARA is known to the always-on map and the overview, so "explain Aksara" names it.
 const explore=[...cards.matchAll(/DashboardModule\("[a-z]+","([^"]+)"/g)].map(m=>m[1]);
 assert.ok(explore.length>=12);
 for(const name of explore)for(const [where,text] of Object.entries({core:B.CORE,overview:section("aksara-overview").text,dashboard}))assert.ok(text.includes(name),name+" is missing from the "+where);
 // The provider list, its order and the spelling come from the registry every screen reads.
 // The paid main provider is not a fallback: it has a row and a section of its own.
 const registry=JSON.parse(fs.readFileSync(path.join(root,"contracts/aksara-providers.json"),"utf8")).providers;
 const providers=registry.filter(p=>p.access!=="Aksara Gateway"),main=registry.filter(p=>p.access==="Aksara Gateway");
 assert.deepEqual(main.map(p=>p.name),["ILMU"]);assert.ok(section("ilmu-ai").text.startsWith(main[0].name));
 const names=Object.fromEntries(providers.map(p=>[p.id,p.name])),listed=providers.map(p=>p.id);
 assert.equal(listed.length,13);
 const spoken=listed.map(id=>names[id]);
 assert.ok(section("adaptive-providers").text.includes("menyenaraikan "+listed.length+" provider: "+spoken.slice(0,-1).join(", ")+" dan "+spoken.at(-1)+"."),"provider list");
 for(const id of M.CHAT_PROVIDERS)assert.ok(registry.some(p=>p.id===id),"describe new provider "+id);
 assert.ok(B.CORE.includes("("+listed.length+" provider)"));
 // How each one is reached, as labelled in Free Fallback.
 for(const label of ["API Key","IP Based","Anonymous"]){
  const described=section("provider-access").text.match(new RegExp(label+" \\(([^)]*)\\)"))[1].split(/, | dan /);
  assert.deepEqual(described,providers.filter(p=>p.access===label).map(p=>p.name),label);
 }
 const menu=read(app+"feature/chat/AdaptiveMenuContent.kt"),titles=menu.match(/fun title\([\s\S]*?\n    \}/)[0];
 const rows=menu.match(/val groups=listOf\(([^)]*)\)/)[1].split(",").map(id=>titles.match(new RegExp("        "+id+'->"([^"]+)"'))[1]);
 assert.equal(rows.length,4);
 assert.ok(section("ai-models").text.includes("empat baris mengikut susunan ini: "+rows.slice(0,-1).join(", ")+" dan "+rows.at(-1)),rows.join(", "));
 // Settings is described in the order people see it, and Dreaming Memory where it opens.
 const home=settings.slice(settings.indexOf("} else if(expanded.isBlank()) {"),settings.indexOf("when(expanded) {"));
 const opened=[...home.matchAll(/(AksaraAccountCard|AdaptiveEntryRow)\b|AksaraSettingsRow\((?:uiLabel\()?"([^"]+)"/g)].map(m=>m[2]||(m[1]==="AdaptiveEntryRow"?"AI Models":"kad akaun"));
 assert.ok(opened.length>=10);
 const told=section("settings-map").text.match(/Mengikut susunan: (.*?)\. Notification menyenaraikan/)[1].replace(/ \([^)]*\)/g,"").split(/, | dan /);
 assert.deepEqual(told,opened);
 assert.match(read(app+"feature/core/WorkspaceDirectory.kt"),/DashboardModule\("dreaming-memory","Dreaming Memory"/);
 assert.doesNotMatch(all,/Settings (?:>|→) Dreaming Memory/);
 // Which ILMU model each kind of work asks first.
 const Ilmu=require("../gateway/netlify/functions/lib/aksara-ilmu"),model={[Ilmu.REASONING]:["model penaakulan","the reasoning model"],[Ilmu.PLAN]:["Claw Free dahulu","the Claw Free model first"],[Ilmu.FAST]:["model pantas","a fast paid one"]};
 const guide=read("docs/FEATURES.md");
 for(const [kind,malay,english] of [[{},"Quick Thinking, Autonomous dan Deep Reasoning guna ","Quick Thinking, Autonomous and Deep Reasoning use "],[{structured:true},"Connector guna ","connector tasks use "],[{project:true},"projek guna ","project steps use "]]){
  const [ms,en]=model[Ilmu.modelsFor(kind)[0]];
  assert.ok(section("ilmu-ai").text.includes(malay+ms),malay+ms);assert.ok(guide.includes(english+en),english+en);
 }
 const modes=[...read(app+"feature/chat/NativeThinkingContent.kt").match(/fun thinkingModeLabel[^\n]*/)[0].matchAll(/"([A-Z][A-Za-z ]+)"/g)].map(m=>m[1]);
 assert.ok(modes.length>=3);for(const mode of modes)assert.ok(section("thinking-context").text.includes(mode),mode);
 const wallpapers=read(app+"feature/chat/AksaraCustomize.kt");
 for(const m of wallpapers.match(/val builtInWallpaperOptions=listOf\(([\s\S]*?)\n\)/)[1].matchAll(/to "([^"]+)"/g))assert.ok(section("customization").text.includes(m[1]),m[1]);
 assert.equal([...wallpapers.match(/val liveWallpaperOptions=listOf\(([\s\S]*?)\n\)/)[1].matchAll(/ to "/g)].length,2,"two separate Android system wallpapers retain actual services");
 const attachments=[...read(app+"feature/chat/AttachmentsPopover.kt").matchAll(/AttachmentMenuItem\("([^"]+)","[^"]+","[^"]+"\)/g)].map(m=>m[1]);
 assert.ok(attachments.length>=10);
 for(const name of attachments)assert.ok(all.includes(name),name);
 const catalog=read(app+"core/mcp/McpConnectorCatalog.kt"),offered=section("connectors-catalogue").text;
 const entries=[...catalog.matchAll(/Entry\("(connector-[a-z]+)","([^"]+)"/g)];
 assert.equal(entries.length,4);
 for(const [,,name] of entries)assert.ok(offered.includes(name),name);
 assert.match(section("customization").text,/lalai ialah The Stillness of Ivory/);
 assert.match(read(app+"core/design/AksaraAppearance.kt"),/val wallpaper:String=defaultWallpaperId/);
});

test("retired features are described as retired and planned ones as not active",()=>{
 assert.match(section("feature-status").text,/Dibuang: Radio, serta Music Player dan Video Editor versi lama yang kini digantikan oleh Mochy dan Editor/);
 // Every mention names either the retired version or the integrated application that replaced it.
 for(const s of B.SECTIONS)for(const m of s.text.matchAll(/[^.]*(?:Music Player|Video Editor)[^.]*\./g))assert.match(m[0],/versi lama|Mochy|Editor/,s.id);
 assert.match(section("feature-status").text,/ILMU, provider utama berbayar dengan had belanja/);
 // Askesis is a usable download, not an experiment; its status comes from the installed model.
 assert.doesNotMatch(JSON.stringify(B.SECTIONS)+B.CORE,/Evaluating/);
 const askesis=JSON.parse(read("android-native/app/src/main/assets/local-model-candidates.json")).models[0];
 assert.ok(section("local-runtimes").text.includes(Math.round(askesis.bytes/1e6)+" MB"));
 assert.match(section("local-runtimes").text,/tiada muat turun atau pengaktifan automatik/);
 assert.match(read("android-native/engine/local-inference/src/main/cpp/aksara_local_engine.cpp"),/n_gpu_layers = 0/);
 for(const page of ["README.md","docs/FEATURES.md"])assert.doesNotMatch(read(page),/Music Player|Video Editor|#\d{3}|Reading Mode/);
});


test("Bisik identity is always available to the ILMU prompt without retrieval or editable persona",()=>{
 const prompt=systemFor("Hello", {knowledgeIds:[]});
 for(const fact of ["Bisik is Aksara's official mascot", "cream/caramel fennec fox", "one oversized upright ear and one floppy ear", "Animations reflect actual app activity", "Bisik is not an AI model or provider", "Sara is a separate optional VRM voice character"])assert.ok(prompt.includes(fact),fact);
 assert.ok(!prompt.includes("PENGETAHUAN PRODUK RELEVAN"));
});

test("all four workspace sections state actual abilities and upstream limits",()=>{
 for(const [id,required] of Object.entries({
  "explore-video":["thumbnail timeline","H.264/AAC","one sequential visual track","rendered copy","explicit Apply"],
  "explore-office":["Document","Spreadsheet","Presentation","explicit safe numeric evaluation","no automatic recalculation","text boxes"],
  "explore-learning":["whiteboard","Teacher","Peer","Assessment","free-fall","No concurrent roundtable"],
  "explore-world":["Natural Earth","USGS M2.5+","5° thermal anomaly","not confirmed fires","No earthquake prediction"]
 })){
  const product=section(id).text.toLowerCase();
  for(const fact of required)assert.ok(product.includes(fact.toLowerCase()),id+" "+fact);
 }
 const cross=section("explore-workflows").text;
 assert.match(cross,/explore.read is read-only/);
 assert.match(cross,/not a dispatched AI action/);
 assert.match(cross,/never claim transfer/i);
 assert.match(section("bisik-identity").text,/launcher, splash, shortcuts dan About Aksara/);
 assert.match(section("bisik-identity").text,/64dp dalam header 72dp/);
 assert.doesNotMatch(section("bisik-identity").text,/hotfix berasingan/);
});

test("design and Customize describe the same fresh and reset theme as Android",()=>{
 const appearance=read(app+"core/design/AksaraAppearance.kt");
 assert.match(appearance,/defaultAppearanceTheme\s*=\s*"light"/);
 const design=B.SECTIONS.find(s=>s.text.startsWith("REKA BENTUK:"));
 const customize=B.SECTIONS.find(s=>s.text.startsWith("CUSTOMIZE:"));
 assert.match(design.text,/Light Mode[^.]*tema awal dan Reset to Default/);
 assert.match(customize.text,/Light Mode \(lalai/);
 assert.doesNotMatch(customize.text,/Dark Mode \(lalai/);
});
