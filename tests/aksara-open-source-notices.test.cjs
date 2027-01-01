"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const page=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/OpenSourceNotices.kt");
const registry=read("docs/integrations/UPSTREAM_REGISTRY.md"),notices=read("THIRD_PARTY_NOTICES.md");

test("every application built from open source links the exact source it was built from",()=>{
 const upstreams=JSON.parse(read("android-native/integrations/upstreams.json"));
 const commits=[...JSON.stringify(upstreams).matchAll(/"([0-9a-f]{40})"/g)].map(m=>m[1]);
 assert.ok(commits.length>=4);
 for(const commit of commits){assert.ok(page.includes(commit),commit);assert.ok(registry.includes(commit),commit);}
 for(const [,name] of page.matchAll(/OpenSourceApplication\("([^"]+)"/g))assert.ok(notices.includes(name),name);
});

test("the licence texts the page opens are packaged, and the combined work is stated as AGPL",()=>{
 const files=[...page.matchAll(/to "([^"]+\.txt)"/g)].map(m=>m[1]);
 assert.ok(files.length>=3);
 for(const file of files)assert.ok(fs.statSync(path.join(root,"android-native/app/src/main/assets/licenses",file)).size>500,file);
 assert.match(page,/GNU AGPL 3\.0/);assert.match(page,/no warranty/);
 // About opens the page of licences, and the page shows them.
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraAboutContent.kt"),/uiLabel\("Open source licences"[^\n]*onLicences/);
 assert.match(read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt"),/"Licences" -> [^\n]*OpenSourceNotices\(\)/);
 // Legacy Cortex About delegates to the combined card; the Settings route shares one licences page.
 const cortex=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexDialogs.kt");
 assert.match(cortex,/AksaraAboutContent\{dialog="Settings:Licences"\}/);
 assert.doesNotMatch(cortex,/private fun CortexAbout\(/);
 const about=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraAboutContent.kt");
 assert.equal((about.match(/uiLabel\("Open source licences"/g)||[]).length,1);
 assert.match(cortex,/"Licences" -> [^\n]*OpenSourceNotices\(\)/);
 assert.match(cortex,/dialog=="Settings:Licences" -> "Settings:About Cortex"/);
});

test("every packaged asset and font has an owner in the licence inventory",()=>{
 const rules=JSON.parse(read("android-native/ci/license-rules.json"));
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
 assert.doesNotMatch(page,/Attribution is an obligation|Atribusi ialah kewajipan/);
 assert.match(page,/AksaraButton\("View Repo"/);
 assert.match(page,/uiLabel\("Source","Sumber"\)/);
 assert.match(page,/PageRefresh\.run\(\{refreshOpenSourceJournal\(context\)\}\)/);
 assert.doesNotMatch(page,/LaunchedEffect[^\n]*refreshOpenSourceJournal/);
});

test("Journal is an editorial card directory separate from legal notices",()=>{
 const journal=page.slice(page.indexOf("@Composable internal fun OpenSourceJournal"));
 assert.match(journal,/Row\(Modifier\.fillMaxWidth\(\),verticalAlignment=androidx\.compose\.ui\.Alignment\.CenterVertically\)\{\s*AksaraText\("Open Source Journal",Modifier\.weight\(1f\),size=18f,weight=650\)\s*WorkspaceHeaderIcon\("refresh"/);
 assert.match(journal,/\}\s*for\(app in OpenSourceApplications\)\{\s*JournalCard\(/);
 assert.match(journal,/JournalCard\(/);
 assert.match(journal,/app\.descriptionEn,app\.descriptionMs/);
 assert.match(journal,/app\.origin\+" · "\+app\.license/);
 assert.match(journal,/action="View Repo"/);
 assert.match(journal,/action=uiLabel\("Source","Sumber"\)/);
 assert.match(journal,/AksaraButton\(action,onOpen,Modifier\.width\(104\.dp\),height=36\.dp\)/);
 assert.match(journal,/AksaraGlassSurface\(Modifier\.fillMaxWidth\(\),radius=20\.dp/);
 assert.doesNotMatch(journal,/assets\.open\("licenses/);
});


test("Journal uses the provider inline primary/secondary hierarchy, allowing long names to wrap",()=>{
 const journal=page.slice(page.indexOf("@Composable private fun JournalCard"));
 const provider=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AdaptiveMenuContent.kt");
 assert.match(provider,/AksaraText\(name,Modifier\.alignByBaseline\(\),size=15f,line=20f,weight=600/);
 assert.match(journal,/Row\(Modifier\.fillMaxWidth\(\),horizontalArrangement=Arrangement\.spacedBy\(6\.dp\)\)\{\s*AksaraText\(name,Modifier\.weight\(1f,fill=false\)\.alignByBaseline\(\),size=15f,line=20f,weight=600\)\s*AksaraText\(status,Modifier\.alignByBaseline\(\),size=12f,line=17f,weight=AksaraTypeRole\.STATUS\.weight,\s*color=uiTextColor\(AksaraUnifiedGlass\.primary\)\.copy\(alpha=\.7f\)\)\s*\}/);
 assert.match(provider,/size=12f,line=17f,weight=AksaraTypeRole\.STATUS\.weight,\s*color=uiTextColor\(AksaraUnifiedGlass\.primary\)\.copy\(alpha=\.7f\)/);
 assert.doesNotMatch(journal,/AksaraText\(status,size=/);
});
