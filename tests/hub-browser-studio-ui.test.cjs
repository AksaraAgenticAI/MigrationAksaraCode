"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src");
const read=(source,p)=>fs.readFileSync(path.join(root,source,p),"utf8");

test("Aksara HUB opens the shared browser directly as item one",()=>{
 const hub=read("main/java/my/aksara/nativeapp/feature/chat","AksaraHub.kt");
 const website=hub.indexOf('HubDestination("Laman Utama"');
 const browser=hub.indexOf('HubDestination("Browser"');
 const literature=hub.indexOf('HubDestination("Literature"');
 assert.ok(website===-1 && browser>=0 && literature>browser);
 assert.match(hub,/HubDestination\("Browser","Shared web browser","globe","browser"\)/);
 assert.match(hub,/"browser"->"browser"/);
 assert.match(hub,/AksaraSettingsRow\(label,artwork,\{onNavigate\(destination\.route\)\},iconColor=AksaraUnifiedGlass\.primary,navigationInk=true\)/);
 const screen=read("main/java/my/aksara/nativeapp/feature/chat","AksaraScreen.kt");
 assert.match(screen,/if\(value=="browser"\)\{context\.startActivity\(Intent\(context,AksaraBrowserActivity::class\.java\)\);return\}/);
});

test("Cortex HUB hides Browser without removing terminal browser capability",()=>{
 const cortex=read("cortex/java/my/aksara/nativeapp/core/linux","CortexPreviewScreen.kt");
 const hub=cortex.slice(cortex.indexOf('"Cortex HUB" -> AksaraSettingsCluster'),cortex.indexOf('"Command Library" -> CortexCommandLibrary'));
 const github=hub.indexOf('AksaraSettingsRow("GitHub"');
 const browser=hub.indexOf('AksaraSettingsRow("Browser"');
 const packages=hub.indexOf('AksaraSettingsRow("Packages"');
 assert.ok(github>=0 && browser===-1 && packages>github);
 assert.doesNotMatch(hub,/vm\.submit\("aksara-browser"\)/);
 const terminal=read("cortex/java/my/aksara/nativeapp/core/linux","CortexBrowserActivity.kt");
 assert.match(terminal,/AksaraBrowserActivity/);
 assert.match(hub,/iconColor=AksaraUnifiedGlass\.primary/);
});

test("Both Hub entry points use one shared browser activity and unified glass URL header",()=>{
 const shared=read("main/java/my/aksara/nativeapp/feature/browser","AksaraBrowserActivity.kt");
 const cortex=read("cortex/java/my/aksara/nativeapp/core/linux","CortexBrowserActivity.kt");
 const manifest=fs.readFileSync(path.join(root,"main/AndroidManifest.xml"),"utf8");
 assert.match(shared,/open class AksaraBrowserActivity/);
 assert.match(shared,/AksaraIcon\("globe", Modifier\.size\(20\.dp\), AksaraUnifiedGlass\.primary\)/);
 assert.match(shared,/AksaraIcon\("search", Modifier\.size\(17\.dp\)/);
 assert.match(shared,/\.safeDrawingPadding\(\)[\s\S]*?AksaraGlassSurface[\s\S]*?Box\(Modifier\.fillMaxWidth\(\)\.weight\(1f\)\)[\s\S]*?AndroidView/);
 assert.ok(shared.indexOf('BrowserDockAction("Pergi"')<shared.indexOf('Box(Modifier.fillMaxWidth().weight(1f))'));
 assert.ok(shared.indexOf('Box(Modifier.fillMaxWidth().weight(1f))')<shared.indexOf('BrowserDockAction("Kembali"'));
 assert.match(cortex,/CortexBrowserActivity : AksaraBrowserActivity\(\)/);
 assert.match(manifest,/\.feature\.browser\.AksaraBrowserActivity/);
});

test("Studio image action, temporary TTS hiding, and AI Horde settings copy are UI-only",()=>{
 const studio=read("main/java/my/aksara/nativeapp/feature/studio","StudioWorkspace.kt");
 assert.match(studio,/AksaraButton\(if\(busy\)uiLabel\("Stop generation","Hentikan penjanaan"\) else uiLabel\("Generate Image","Jana imej"\),\{if\(busy\)job\?\.cancel\(\)else generate\(\)\}/);
 assert.doesNotMatch(studio,/Studio Audio · TTS/);
 assert.match(studio,/"speech"->StudioSpeechDialog/);
 assert.doesNotMatch(studio,/jangan hantar data sensitif/i);
 assert.match(studio,/AksaraGlobalSearchField/);
 assert.doesNotMatch(studio,/Cari karya atau model/);
});

test("Global Search UI is shared by Studio, Main Chat, and Cortex",()=>{
 const component=read("main/java/my/aksara/nativeapp/core/design","AksaraGlobalSearchField.kt");
 const mainChat=read("main/java/my/aksara/nativeapp/feature/chat","AksaraSearchHub.kt");
 const cortex=read("cortex/java/my/aksara/nativeapp/core/linux","CortexPreviewScreen.kt");
 assert.match(component,/AksaraIcon\("search"/);
 assert.match(mainChat,/AksaraGlobalSearchField/);
 assert.match(cortex,/AksaraGlobalSearchField/);
});

test("retired Studio local diffusion cannot return as an orphan runtime",()=>{
 const fs=require("node:fs");
 const base="android-native/app/src/main/";
 for(const path of ["cpp/aksara_sdturbo.cpp","cpp/CMakeLists.txt","assets/licenses/stable_diffusion_cpp_license.txt","java/my/aksara/nativeapp/feature/studio/LocalSDTurboEngine.kt"]){
  assert.equal(fs.existsSync(base+path),false,path);
 }
 const contracts=fs.readFileSync(base+"java/my/aksara/nativeapp/feature/studio/StudioContracts.kt","utf8");
 assert.doesNotMatch(contracts,/fun local\(/);
 const workspace=fs.readFileSync(base+"java/my/aksara/nativeapp/feature/studio/StudioWorkspace.kt","utf8");
 assert.match(workspace,/StudioEngine\.CLOUD/);
 assert.match(workspace,/record\.engine=="LOCAL"/);
 assert.doesNotMatch(workspace,/LocalSDTurboEngine|LocalModelManager|SDTurboSpec/);
});
