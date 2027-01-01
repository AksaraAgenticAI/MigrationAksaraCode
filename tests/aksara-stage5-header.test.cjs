"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Stage 5: Persona absolute header, Code Cortex Settings, IME exception",()=>{
 const core=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/core/WorkspaceDirectory.kt");
 assert.doesNotMatch(core,/AksaraText\("Persona\.md"/);
 assert.match(core,/WorkspaceHeaderRow\{[\s\S]*?if\(persona\)\{[\s\S]*?"arrow-left"[\s\S]*?"settings","Settings"/);
 const code=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 assert.match(code,/WorkspaceHeaderIcon\("settings","Settings",\{openFromHeader\("Settings"\)\}\)/);
 const nav=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt");
 assert.match(nav,/WorkspaceHeaderHeight=72\.dp/);assert.match(nav,/WorkspaceBisikSize=64\.dp/);
 assert.match(nav,/return imeOpen&&height<480\.dp/);
 const contract=read("docs/GLOBAL_UI_DESIGN_CONTRACT.md");
 assert.match(contract,/Code's right-hand Settings remains \*\*Cortex Settings\*\*/);
 assert.match(contract,/IME\/short-window header exception is retained/);
});
