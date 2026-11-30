"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Cortex header is static and Runtime entry remains",()=>{
 const c=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 assert.ok(!c.includes('Modifier.fillMaxWidth().aksaraBouncyClick { dialog="Runtime" },radius=27.dp'));
 assert.ok(c.includes('AksaraGlassSurface(Modifier.fillMaxWidth(),radius=27.dp'));
 assert.ok(c.includes('dialog="Runtime"')||c.includes('dialog = "Runtime"'));
});
test("Cortex installer has exact locked copy and no redundant subtitle",()=>{
 const c=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt").split("private fun CortexInitialization(")[1].split("private data class CortexPackageGroup")[0];
 const expected=["Tanpa PRoot","Tanpa Root Access","ARM64 Architecture","Glibc Environment","Android Integration","Developer Toolchain","OpenCode Coding Agent","Hermes Autonomous Agent","Persistent Storage","Background Execution"];
 assert.ok(c.includes(expected.map(x=>'"'+x+'"').join(",")));
 assert.ok(c.includes('Text("Taip setuju untuk mula.",color=gold,fontSize=12.sp'));
 assert.ok(c.includes('Text("Awaiting Consent",color=gold,fontSize=12.sp'));
 for(const s of ["CortexOrbit(","Initialization Status","Native Execution · Developer Environment","Developer package dan agent","Linux berkongsi sandbox"])assert.ok(!c.includes(s),s);
});
test("Main Chat has manual skill selection and composer placeholder",()=>{
 const c=read("main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
 assert.ok(c.includes("Ask Aksara Anything"));
 assert.ok(c.includes("AttachmentsPopover(onDismiss="));
 assert.ok(c.includes("OfficialSkillLibrary.context(activePlugins)"));
 assert.ok(c.includes("pluginContext=guide"));
 assert.ok(c.includes("fun clearPlugins()"));
});
