"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src");
const read=(source,p)=>fs.readFileSync(path.join(root,source,p),"utf8");

test("the Browser card, Aksara's links and the terminal open one browser",()=>{
 const modules=read("main/java/my/aksara/nativeapp/feature/dashboard","DashboardModules.kt");
 assert.match(modules,/BROWSER_ACTIVITY="acr\.browser\.lightning\.DefaultBrowserActivity"/);
 assert.match(modules,/DashboardModule\("browser","Browser","[^"]+","browser",activity=BROWSER_ACTIVITY,artwork=/);
 assert.match(modules,/fun openInBrowser\(context:Context,url:String\)[\s\S]*?BROWSER_ACTIVITY\)\.setAction\(Intent\.ACTION_VIEW\)\.setData\(url\.toUri\(\)\)/);
 assert.match(read("main/java/my/aksara/nativeapp/feature/chat","GutenbergLibrary.kt"),/openInBrowser\(context,/);
 assert.match(read("cortex/java/my/aksara/nativeapp/core/linux","CortexDialogs.kt"),/openInBrowser\(context,url\)/);
 // Owner, 2 January: View Repo and Source stay in Aksara. The page opens it, for an application context starts no activity.
 const journal=read("main/java/my/aksara/nativeapp/feature/chat","OpenSourceNotices.kt");
 assert.match(journal,/openInBrowser\(context,url\)/);assert.match(journal,/openInBrowser\(page,url\)/);
 assert.doesNotMatch(journal,/ACTION_VIEW|openUri/);
 const manifest=fs.readFileSync(path.join(root,"main/AndroidManifest.xml"),"utf8");
 assert.doesNotMatch(manifest,/AksaraBrowserActivity|CortexBrowserActivity/);
 assert.equal(fs.existsSync(path.join(root,"main/java/my/aksara/nativeapp/feature/browser")),false);
});

test("Explore Cortex has no Browser card",()=>{
 const hub=require("./lib/ui-source.cjs").cortexPart("CortexDashboard");
 assert.doesNotMatch(hub,/"Browser"|aksara-browser/);
});

test("the browser blocks ads from the start, asks for https and keeps its files apart",()=>{
 const patch=fs.readFileSync(path.join(__dirname,"../android-native/integrations/browser/patches/0001-run-inside-aksara.patch"),"utf8");
 const spec=JSON.parse(fs.readFileSync(path.join(__dirname,"../android-native/integrations/upstreams.json"),"utf8")).browser;
 assert.match(patch,/key = booleanPreferencesKey\(BLOCK_ADS\),\n         dataStore = dataStore,\n-        defaultValue = false\n\+        defaultValue = true/);
 assert.match(patch,/\+        webView\(\)\.loadUrl\(url\.secured\(\), requestHeaders\)/);
 assert.match(patch,/\+        loadSecured\(view, request\) \|\| urlHandler/);
 assert.match(patch,/\+    override fun getFilesDir\(\): File = File\(host\.filesDir, FOLDER\)/);
 const hosts=spec.files["app/src/main/assets/browser/hosts.txt"];
 assert.match(hosts.url,/^https:\/\/raw\.githubusercontent\.com\/StevenBlack\/hosts\/[0-9a-f]{40}\/hosts$/);
 assert.match(hosts.sha256,/^[0-9a-f]{64}$/);
});

test("Studio image action and AI Horde settings copy are UI-only",()=>{
 const studio=read("main/java/my/aksara/nativeapp/feature/studio","StudioWorkspace.kt");
 assert.match(studio,/AksaraButton\(if\(busy\)uiLabel\("Stop generation","Hentikan penjanaan"\) else uiLabel\("Generate Image","Jana imej"\),\{if\(busy\)job\?\.cancel\(\)else generate\(\)\}/);
 assert.doesNotMatch(studio,/jangan hantar data sensitif/i);
 assert.match(studio,/AksaraGlobalSearchField/);
 assert.doesNotMatch(studio,/Cari karya atau model/);
});

test("Global Search UI is shared by Studio and Cortex, and Main Chat has no search",()=>{
 const component=read("main/java/my/aksara/nativeapp/core/design","AksaraGlobalSearchField.kt");
 const mainChat=read("main/java/my/aksara/nativeapp/feature/chat","AksaraScreen.kt");
 const studio=read("main/java/my/aksara/nativeapp/feature/studio","StudioWorkspace.kt");
 const cortex=require("./lib/ui-source.cjs").cortexWorkspace();
 assert.match(component,/AksaraIcon\("search"/);
 assert.match(studio,/AksaraGlobalSearchField/);
 assert.doesNotMatch(mainChat,/AksaraGlobalSearchField|"search-hub"/);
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

test("the browser's start page, tabs and menu belong to one bar and follow Aksara's look",()=>{
 const overlay=path.join(__dirname,"../android-native/integrations/browser/overlay/app/src/main/java/acr/browser/lightning/aksara");
 const screen=fs.readFileSync(path.join(overlay,"AksaraBrowser.kt"),"utf8");
 for(const part of ["AddressBar","StartPage","OpenTabs","BrowserMenu","AdBlockingRow"])assert.match(screen,new RegExp("fun "+part+"\\("));
 const app=read("main/java/my/aksara/nativeapp","AksaraApplication.kt");
 assert.equal((app.match(/BrowserApp\.start\(this, incognito = (?:true|false)\) \{ integratedLook\(this\) \}/g)||[]).length,2);
 const look=read("main/java/my/aksara/nativeapp/core/design","IntegratedAppearance.kt");
 assert.match(look,/aksara_appearance_v1/);
});
