"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const page=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/OpenSourceNotices.kt");
const rules=JSON.parse(read("android-native/ci/license-rules.json")),components=Object.values(rules.components);
const registry=read("docs/integrations/UPSTREAM_REGISTRY.md"),notices=read("THIRD_PARTY_NOTICES.md");

test("every application built from open source links the exact source it was built from",()=>{
 const upstreams=JSON.parse(read("android-native/integrations/upstreams.json"));
 const commits=[...JSON.stringify(upstreams).matchAll(/"([0-9a-f]{40})"/g)].map(m=>m[1]);
 assert.ok(commits.length>=4);
 const apps=components.filter(c=>c.journal?.group==="apps");
 for(const commit of commits){assert.ok(apps.some(c=>c.source.includes(commit)),commit);assert.ok(registry.includes(commit),commit);}
 for(const c of apps)assert.ok(notices.includes(c.journal.name||c.name),c.name);
});

test("the licence texts the page opens are packaged, and the combined work is stated as AGPL",()=>{
 const files=[...page.matchAll(/to "([^"]+\.txt)"/g)].map(m=>m[1]);
 assert.ok(files.length>=3);
 for(const file of files)assert.ok(fs.statSync(path.join(root,"android-native/app/src/main/assets/licenses",file)).size>500,file);
 assert.match(page,/GNU AGPL 3\.0/);assert.match(page,/no warranty/);
 // Owner, 1 January: the last card of the Journal opens that page, and no other way leads to it.
 const cards=page.slice(page.indexOf("internal fun OpenSourceJournalCards"),page.indexOf("internal fun OpenSourceJournalPage"));
 assert.match(cards,/key="licences"[\s\S]*?onOpen=onLicences\)[\s\S]*?for\(\(group,entries\) in shown\)[\s\S]*?item\(key=notices\.key,contentType="card"\)\{JournalCard\(notices\)\}/);
 assert.match(page,/fun OpenSourceNoticesPage[\s\S]*?\{OpenSourceNotices\(\)\}/);
 const core=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/core/WorkspaceDirectory.kt");
 assert.match(core,/if\(licences\)OpenSourceNoticesPage/);
 // Owner, 2 January: Core keeps the card of Aksara and View More; the window shows everything else.
 assert.match(core,/OpenSourceJournalHome\(journal\)\{works=true\}/);assert.match(core,/works&&journal!=null\)OpenSourceJournalPage\(journal,\{works=false\},\{licences=true\}\)\{openList=it\}/);
 for(const file of ["main/java/my/aksara/nativeapp/feature/chat/AksaraAboutContent.kt","main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt","cortex/java/my/aksara/nativeapp/core/linux/CortexDialogs.kt"])
  assert.doesNotMatch(read("android-native/app/src/"+file),/Licences|OpenSourceNotices/,file);
});

test("every packaged asset and font has an owner in the licence inventory",()=>{
 const match=name=>rules.apk.find(r=>new RegExp(r.path).test(name));
 const files=require("node:child_process").execFileSync("git",["ls-files","android-native/app/src"],{cwd:root,encoding:"utf8"}).split("\n");
 const names=files.flatMap(f=>{
  const asset=f.match(/^android-native\/app\/src\/(?:main|cortex)\/(assets\/.+)$/),font=f.match(/\/res\/(font\/[^.]+)\.ttf$/);
  return asset?[asset[1]]:font?["res:"+font[1]]:[];
 });
 assert.ok(names.length>50);
 assert.deepEqual(names.filter(n=>!match(n)),[]);
 assert.equal(match("assets/new-model/weights.bin"),undefined);
 for(const r of [...rules.apk,...rules.workstation])assert.ok(rules.components[r.component],r.component);
 for(const [key,c] of Object.entries(rules.components))assert.ok(c.name&&c.licence&&c.source,key);
 const listed=read("docs/licenses/components.tsv");
 for(const c of Object.values(rules.components))assert.ok(listed.includes(`\t${c.name}\t`),c.name);
});

test("removed Explore workspaces leave no packaged attribution or assets",()=>{
 for(const name of ["OpenReel","GenOffice","OpenMAIC","God’s Eye","EXPLORE-PORTS"])assert.ok(!page.includes(name),name);
 assert.ok(!fs.existsSync(path.join(root,"android-native/app/src/main/assets/world")));
 assert.ok(!fs.existsSync(path.join(root,"android-native/app/src/main/assets/licenses/EXPLORE-PORTS.txt")));
});

test("Journal refresh verifies licence and repository URL only, cache preserved on failure",()=>{
 assert.match(page,/api\.github\.com\/repos\//);
 assert.match(page,/If-None-Match/);
 assert.match(page,/journalVerified\(app,htmlUrl,spdx\)/);
 assert.doesNotMatch(page,/stargazers|forks_count|watchers/);
 // Owner, 1 January: the heading of a group is as strong as the title of the Journal.
 assert.match(page,/AksaraText\("Open Source Journal",[^\n]*size=16f,line=20f,weight=600\)/);
 assert.match(page,/semantics\{heading\(\)\},size=18f,weight=650\)/);
 // Owner, 1 January: the Journal shows no totals, neither beside a heading nor on a card or a list.
 assert.doesNotMatch(page,/\$count|counts\[|\.size\}|status=[^\n]*toString/);
 assert.doesNotMatch(page,/Attribution is an obligation|Atribusi ialah kewajipan/);
 assert.match(page,/AksaraButton\("View Repo"/);
 assert.match(page,/uiLabel\("Source","Sumber"\)/);
 assert.match(page,/PageRefresh\.run\(\{readLatest\(force=true\);refreshOpenSourceJournal\(context\)\}\)/);
 assert.doesNotMatch(page,/LaunchedEffect[^\n]*refreshOpenSourceJournal/);
});

test("Journal is an editorial card directory separate from legal notices",()=>{
 const journal=page.slice(page.indexOf("internal fun OpenSourceJournalHome"));
 // Owner, 2 January: one card, no refresh icon; Core is pulled down as Today is.
 assert.doesNotMatch(page,/WorkspaceHeaderIcon/);
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/core/WorkspaceDirectory.kt"),/rememberPullRefresh\(core\)\{journal\?\.refresh\(\)\}[\s\S]*?\.pullToRefresh\(pull,core\)/);
 assert.match(journal,/credit=component\.origin\+" · "\+component\.license/);
 assert.match(journal,/"View Repo" else uiLabel\("Source","Sumber"\)/);
 assert.match(journal,/AksaraButton\(action,onOpen,Modifier\.width\(104\.dp\),height=36\.dp\)/);
 assert.match(journal,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\),radius=20\.dp/);
 assert.doesNotMatch(journal,/assets\.open\("licenses/);
 // The last change on GitHub comes first, under the name of its author.
 assert.ok(journal.indexOf('JournalHead("Aksara"')<journal.indexOf("OpenSourceInventory.groups.map"));
 // Owner, 2 January: the card itself opens GitHub.
 assert.match(journal,/aksaraMotionClick\(onClick=\{journal\.open\(change\?\.url\?:AKSARA_SOURCE\)\}\)/);
 assert.match(page,/AKSARA_AUTHOR="Shaiful Ridhwan"/);assert.match(journal,/"\$AKSARA_AUTHOR · AGPL-3\.0"/);
 assert.doesNotMatch(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/update/UpdatePage.kt"),/Latest on GitHub|TodayRepository/);
});

test("the build writes the one inventory and the app repeats none of it",()=>{
 const build=read("android-native/app/build.gradle.kts"),inventory=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/OpenSourceInventory.kt");
 assert.match(build,/rules\.set\(rootProject\.layout\.projectDirectory\.file\("ci\/license-rules\.json"\)\)/);
 assert.match(build,/variant\.runtimeConfiguration\.incoming\.resolutionResult/);
 assert.match(build,/check\(unread\.isEmpty\(\)\)/,"a library whose licence nobody read stops the build");
 assert.match(build,/sources\.assets\?\.addGeneratedSourceDirectory\(inventory/);
 // Main components, transitive libraries and workstation packages are lists of their own.
 for(const list of ["libraries","parts","modules","ubuntu","workstation"]){assert.ok(build.includes(`save("${list}"`),list);assert.ok(inventory.includes(`("${list}"`),list);}
 for(const c of components)if(c.journal)assert.ok(!page.includes(c.source)&&!inventory.includes(c.source),c.name);
});

test("every component has a place in the Journal, and its card says what it does in both languages",()=>{
 // These are Aksara itself or stand for whole lists, which the Journal opens on their own.
 const lists=["aksara","build","ubuntu-generated","ubuntu-packages","licence-texts","libraries"];
 const groups=["apps","models","engines","design","workstation"];
 for(const [key,c] of [...Object.entries(rules.components),...Object.entries(rules.on_request)]){
  if(lists.includes(key)){assert.ok(!c.journal,key);continue;}
  assert.ok(c.journal,key+" has no card");assert.ok(groups.includes(c.journal.group),key);
  for(const field of ["by","en","ms"])assert.ok(c.journal[field]?.trim(),key+" "+field);
  assert.match(c.source,/^https:\/\//,key);
 }
 for(const d of rules.references)for(const field of ["name","by","source","en","ms"])assert.ok(d[field]?.trim(),d.name+" "+field);
 for(const p of rules.parts)for(const field of ["name","inside","licence"])assert.ok(p[field]?.trim(),p.name+" "+field);
});

test("Journal uses the provider inline primary/secondary hierarchy, allowing long names to wrap",()=>{
 const journal=page.slice(page.indexOf("@Composable private fun JournalCard"));
 const provider=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AdaptiveMenuContent.kt");
 assert.match(provider,/AksaraText\(name,Modifier\.alignByBaseline\(\),size=15f,line=20f,weight=600/);
 assert.match(journal,/Row\(Modifier\.fillMaxWidth\(\),horizontalArrangement=Arrangement\.spacedBy\(6\.dp\)\)\{\s*AksaraText\(name,Modifier\.weight\(1f,fill=false\)\.alignByBaseline\(\),size=15f,line=20f,weight=600\)\s*AksaraText\(status,Modifier\.alignByBaseline\(\),size=12f,line=17f,weight=AksaraTypeRole\.STATUS\.weight,\s*color=uiTextColor\(AksaraUnifiedGlass\.primary\)\.copy\(alpha=\.7f\)\)\s*\}/);
 assert.match(provider,/size=12f,line=17f,weight=AksaraTypeRole\.STATUS\.weight,\s*color=uiTextColor\(AksaraUnifiedGlass\.primary\)\.copy\(alpha=\.7f\)/);
 assert.doesNotMatch(journal,/AksaraText\(status,size=/);
});
