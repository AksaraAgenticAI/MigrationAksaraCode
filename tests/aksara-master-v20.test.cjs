"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Cortex header is static; System Monitor entry remains in Settings",()=>{
 const c=require("./lib/ui-source.cjs").cortexWorkspace();
 assert.ok(!c.includes('Modifier.fillMaxWidth().aksaraBouncyClick { dialog="Runtime" },radius=27.dp'));
 assert.ok(c.includes('AksaraWorkspaceSwitch(true,Modifier.weight(1f))'));
 assert.ok(c.includes('dialog="Settings:Runtime"'));
 assert.ok(!c.includes('CortexCompactMetrics'));
});
test("Cortex installer preserves ordered bilingual copy, consent and compact layout",()=>{
 const screen=require("./lib/ui-source.cjs").cortexWorkspace();
 const c=require("./lib/ui-source.cjs").cortexPart("CortexInitialization").split("internal fun CortexInitialization(")[1];
 // Installer 2.0: five measured stages in order, one consent action, no marketing intro or bullet list.
 const expected=[["Downloading Ubuntu","Memuat turun Ubuntu"],["Extracting filesystem","Mengekstrak sistem fail"],
  ["Configuring environment","Mengkonfigurasi persekitaran"],["Verifying runtime","Mengesahkan runtime"],["Preparing workspace","Menyediakan ruang kerja"]];
 const list=c.split("val labels=mapOf(")[1].split("install.stages.forEach")[0];
 assert.deepEqual([...list.matchAll(/uiLabel\("([^"]+)","([^"]+)"\)/g)].map(m=>m.slice(1)),expected);
 assert.ok(c.includes('Text("Cortex",color=uiTextColor(AksaraUnifiedGlass.primary)'));
 assert.ok(c.includes('Text("Ubuntu 26.04 ARM64 · Native ELF Loader",color=uiTextColor(AksaraUnifiedGlass.secondary)'));
 assert.ok(c.includes('CortexModalAction(uiLabel("Install Ubuntu","Pasang Ubuntu"),"download",onAgree)'));
 assert.equal((c.split("private fun cortexBytes(")[0].match(/CortexModalAction\(/g)||[]).length,3,"install, cancel and retry only");
 assert.doesNotMatch(c,/Text\("• \$label"|Your Engineering Workspace|Agree & Install|Native ELF Execution/);
 assert.ok(screen.includes('onAgree={vm.submit("agree")}'));
 assert.ok(c.includes('val english=uiLabel("en","ms")=="en"'));
 assert.ok(c.includes("CortexPreviewRuntime.installationNotice(context,english)"));
 assert.ok(screen.includes('text.trim().equals("setuju", true)||text.trim().equals("agree", true)'));
 const runtime=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewRuntime.kt");
 assert.ok(runtime.includes("Internet connection required."));
 assert.ok(runtime.includes("Internet diperlukan."));
 assert.ok(runtime.includes("Recommended free storage:"));
 assert.ok(runtime.includes("Ruang kosong disyorkan:"));
 const appearance=read("main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");
 assert.ok(appearance.includes('"awaiting consent"->"Menunggu persetujuan"'));
 for(const s of ["CortexOrbit(","Initialization Status","Native Execution · Developer Environment","Developer package dan agent","Linux berkongsi sandbox"])assert.ok(!c.includes(s),s);
});
test("Main Chat has no Skill selection and keeps the composer placeholder",()=>{
 const c=read("main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
 assert.ok(c.includes("Ask Aksara Anything"));
 assert.ok(c.includes("AttachmentsPopover(onDismiss="));
 for(const retired of ["OfficialSkillLibrary","pluginContext","clearPlugins","activePlugins"])assert.ok(!c.includes(retired),retired);
});

test("Session management and Thinking are stripped of redundant decoration without changing modes",()=>{
 const search=read("main/java/my/aksara/nativeapp/feature/chat/AksaraSessionManager.kt");
 assert.ok(!search.includes("Sesi Terkini ("));
 const thinking=read("main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt");
 for(const s of ["thinkingModeIds.forEachIndexed","semantics{selected=active==index}","hapticFeedback=false"])assert.ok(thinking.includes(s),s);
 assert.doesNotMatch(thinking,/AksaraIcon\(\s*thinkingModeIcon\(/);
 assert.match(thinking,/AksaraText\(thinkingModeLabel\(id\),size=15f,line=19f,weight=650,color=AksaraUnifiedGlass\.primary\)/);
 assert.match(thinking,/AksaraText\(thinkingModeDescription\(id\),size=12f,line=16f,color=AksaraUnifiedGlass\.secondary\)/);
 assert.match(thinking,/aksaraMotionColor\(AksaraSemanticColour\.status\(thinkingModeLabel\(id\)\)\)/);
 assert.ok(!thinking.includes("Slider("));
});
test("Shared Search UI law and settings share compact modal spacing",()=>{
 const globalSearch=read("main/java/my/aksara/nativeapp/core/design/AksaraGlobalSearchField.kt");
 assert.match(globalSearch,/AksaraIcon\("search", Modifier.size\(18\.dp\)/);
 assert.match(globalSearch,/AksaraText\("Search",Modifier.align\(Alignment.Center\)/);
 const design=read("main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
 assert.ok(design.includes("modalContentGap = 6.dp"));
 assert.ok(design.includes("settingsClusterVertical = 4.dp"));
 const settings=read("main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt");
 assert.ok(settings.includes("AksaraSpacing.dialogPadding"));
 assert.ok(settings.includes("AksaraSpacing.modalContentGap"));
});
test("Studio uses continuous lazy lists with no pagination or decorative settings copy",()=>{
 const s=read("main/java/my/aksara/nativeapp/feature/studio/StudioWorkspace.kt");
 for(const x of ["STUDIO ANTARA  V3","Kanvas menunggu imaginasi kau."," karya · storan setempat","Tiada karya sepadan."])assert.ok(!s.includes(x),x);
 assert.ok(s.includes('StudioPage.SETTINGS to uiLabel("Settings","Tetapan")'));
 for(const x of ["galleryPage","if(total>1) Row","Model, komposisi dan kualiti penjanaan.","Bingkai untuk hasil akhir","Pilih tahap penjanaan","Kosong untuk rawak","Backend Cloud: Netlify","AksaraButton(\"‹\"","AksaraButton(\"›\""])assert.ok(!s.includes(x),x);
 assert.ok(s.includes("LazyColumn("));
 assert.ok(s.includes("items(found.chunked(2),key={it.first().id})"));
 assert.ok(s.includes("items(found,key={it.id})"));
 assert.ok(s.includes('StudioSectionHeader(uiLabel("Settings","Tetapan"))'));
 assert.ok(s.includes('StudioSectionHeader(uiLabel("Aspect ratio","Nisbah"))'));
 assert.ok(s.includes('StudioSectionHeader(uiLabel("Quality","Kualiti"))'));
 assert.ok(s.includes('StudioSectionHeader("Seed")'));
 assert.ok(s.includes('listOf("1:1","4:5","9:16","16:9","3:2")'));
 assert.ok(!s.includes("jangan hantar data sensitif"));
 assert.ok(s.includes("if(message.isNotBlank())"));
});
test("Cortex has no header selector and no tab semantics",()=>{
 const s=require("./lib/ui-source.cjs").cortexWorkspace();
 assert.ok(!s.includes("CortexEngineSelector"));
 assert.ok(!s.includes("Role.Tab"));
 assert.ok(!s.includes("SessionChip"));
 const motion=read("main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt");
 assert.ok(motion.includes("pressLayer.clickable("));
 const registry=read("main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt");
 assert.ok(registry.includes('"ubuntu" to R.drawable.humanistic_ubuntu'));
 assert.ok(!s.includes('contentDescription="Run as task"')&&s.includes("vm.composer.routeComposer(value)"));
 assert.ok(registry.includes('"opencode" to R.drawable.humanistic_opencode'));
 assert.ok(registry.includes('"hermes-agent" to R.drawable.humanistic_hermes_agent'));
 assert.ok(s.includes('AksaraDialogHeader(if(title=="Doctor")'));
 assert.ok(!s.includes('CortexStatusLine("Linux Child CPU"'));
 assert.ok(s.includes('CortexStatusLine("Active Sessions",active.toString(),AksaraUnifiedGlass.primary)'));
 assert.ok(s.includes("drawStopIndicator={}"));
});
test("Brand notices remain bundled after the Chat skill catalogue retirement",()=>{
 for(const file of ["README.txt","LOBEHUB-LICENSE.txt","SIMPLE-ICONS-LICENSE.txt","SIMPLE-ICONS-DISCLAIMER.txt"])assert.ok(read("main/assets/brand-notices/"+file).length>100,file);
});
