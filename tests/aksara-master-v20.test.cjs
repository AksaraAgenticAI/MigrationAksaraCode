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
 assert.ok(c.includes('AksaraWorkspaceSwitch(true,Modifier.weight(1f))'));
 assert.ok(c.includes('dialog="Runtime"')||c.includes('dialog = "Runtime"'));
});
test("Cortex installer preserves ordered bilingual copy, consent and compact layout",()=>{
 const screen=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 const c=screen.split("private fun CortexInitialization(")[1].split("private data class CortexPackageGroup")[0];
 const expected=[
  ["Native ELF Execution","Pelaksanaan ELF Natif"],["Integrated Developer Toolchain","Peralatan Pembangunan Bersepadu"],
  ["OpenCode & Hermes Agents","Ejen OpenCode & Hermes"],["Intelligent Coding & Automation","Pengekodan Pintar & Automasi"],
  ["Local & Remote Workspaces","Ruang Kerja Tempatan & Jauh"],["Persistent Storage","Storan Kekal"],
  ["Background Execution","Pelaksanaan Latar"],["Android System Integration","Integrasi Sistem Android"]
 ];
 const list=c.split("for (label in listOf(")[1].split('Text("• $label"')[0];
 const actual=[...list.matchAll(/uiLabel\("([^"]+)","([^"]+)"\)/g)].map(m=>m.slice(1));
 assert.deepEqual(actual,expected);
 assert.ok(c.includes('CortexModalAction(uiLabel("Agree & Install","Setuju dan pasang"),"download",onAgree)'));
 assert.ok(screen.includes('onAgree={vm.submit("agree")}'));
 assert.ok(c.includes('Text(uiStatusLabel("Awaiting Consent"),color=uiTextColor(muted),fontSize=12.sp'));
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
test("Main Chat has manual skill selection and composer placeholder",()=>{
 const c=read("main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt");
 assert.ok(c.includes("Ask Aksara Anything"));
 assert.ok(c.includes("AttachmentsPopover(onDismiss="));
 assert.ok(c.includes("OfficialSkillLibrary.context(activePlugins)"));
 assert.ok(c.includes("pluginContext=guide"));
 assert.ok(c.includes("fun clearPlugins()"));
});

test("Search and Thinking are stripped of redundant decoration without changing modes",()=>{
 const search=read("main/java/my/aksara/nativeapp/feature/chat/AksaraSearchHub.kt");
 assert.ok(!search.includes("Sesi Terkini ("));
 const thinking=read("main/java/my/aksara/nativeapp/feature/chat/NativeThinkingContent.kt");
 for(const s of ["thinkingModeIds.forEachIndexed","semantics{selected=active==index}","hapticFeedback=false"])assert.ok(thinking.includes(s),s);
 assert.doesNotMatch(thinking,/AksaraIcon\(\s*thinkingModeIcon\(/);
 assert.match(thinking,/AksaraText\(thinkingModeLabel\(id\),size=15f,line=19f,weight=650,color=AksaraUnifiedGlass\.primary\)/);
 assert.match(thinking,/AksaraText\(thinkingModeDescription\(id\),size=12f,line=16f,color=AksaraUnifiedGlass\.secondary\)/);
 assert.match(thinking,/aksaraMotionColor\(AksaraSemanticColour\.status\(thinkingModeLabel\(id\)\)\)/);
 assert.ok(!thinking.includes("Slider("));
});
test("Plugin search uses shared Search UI law and settings share compact modal spacing",()=>{
 const plugin=read("main/java/my/aksara/nativeapp/feature/chat/OfficialPluginsDialog.kt");
 assert.ok(plugin.includes('AksaraGlobalSearchField('));
 const globalSearch=read("main/java/my/aksara/nativeapp/core/design/AksaraGlobalSearchField.kt");
 assert.match(globalSearch,/AksaraIcon\("search", Modifier.size\(18\.dp\)/);
 assert.match(globalSearch,/AksaraText\("Search",Modifier.align\(Alignment.Center\)/);
 assert.ok(plugin.includes('contentDescription=uiLabel("Search skills","Cari kemahiran")'));
 assert.ok(!plugin.includes('AksaraText("Search skills"'));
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
test("Cortex engine selector uses floating glass and no tab semantics",()=>{
 const s=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 const selector=s.split("private fun CortexEngineSelector(")[1].split("private fun CortexAgentSlotPreview(")[0];
 assert.ok(selector.includes("aksaraBouncyClick(onClick={expanded=true})"));
 assert.ok(selector.includes("DropdownMenu("));
 assert.ok(selector.includes("LiquidGlassRole.Floating"));
 assert.ok(selector.includes("AksaraUnifiedGlass.primary.copy(alpha=.15f)"));
 assert.ok(!selector.includes("Role.Tab"));
 assert.ok(!s.includes("SessionChip"));
 const motion=read("main/java/my/aksara/nativeapp/core/design/AksaraMotion.kt");
 assert.ok(motion.includes("pressLayer.clickable("));
 const registry=read("main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt");
 assert.ok(registry.includes('"ubuntu" to R.drawable.humanistic_ubuntu'));
 assert.ok(s.includes('CortexSlot.MAIN -> "ubuntu"'));
 assert.ok(s.includes('AksaraIcon(artwork,modifier,AksaraUnifiedGlass.primary,navigationInk=true)'));
 assert.ok(selector.includes('if(slot==CortexSlot.MAIN) "Cortex Ubuntu" else slot.navigationLabel'));
 assert.ok(registry.includes('"opencode" to R.drawable.humanistic_opencode'));
 assert.ok(s.includes('CortexSlot.OPENCODE -> "opencode"'));
 assert.ok(registry.includes('"hermes-agent" to R.drawable.humanistic_hermes_agent'));
 assert.ok(s.includes('CortexSlot.HERMES -> "hermes-agent"'));
 assert.ok(selector.includes('CortexSelectorItem("Aksara Askesis",false'));
 assert.ok(s.includes('AksaraDialogHeader(if(title=="Doctor")'));
 assert.ok(!s.includes('CortexStatusLine("Linux Child CPU"'));
 assert.ok(s.includes('CortexStatusLine("Active Sessions",active.toString(),gold)'));
 assert.ok(s.includes("drawStopIndicator={}"));
});
test("All nine source marks are built in and catalogue rows contain no decorative chevrons",()=>{
 const dir="main/java/my/aksara/nativeapp/feature/chat/";
 const library=read(dir+"OfficialSkillLibrary.kt");
 const marks=read(dir+"OfficialOrganizationMark.kt");
 const dialog=read(dir+"OfficialPluginsDialog.kt");
 const brands=["Anthropic","OpenAI","Nous Research","Google","Microsoft","Hugging Face","Vercel","Cloudflare","Netlify"];
 for(const name of brands){
   assert.ok(library.includes('"'+name+'"'),name);
   assert.ok(marks.includes('"'+name+'" to "'),name);
 }
 assert.ok(dialog.includes("OfficialOrganizationMark(name,Modifier.size(ProviderListIconSize))"));
 assert.ok(dialog.includes("OfficialOrganizationMark(skill.organization,Modifier.size(21.dp))"));
 for(const glyph of ['">"','"›"','"»"','"‹"','"1/1"']) assert.ok(!dialog.includes(glyph),glyph);
 for(const file of ["README.txt","LOBEHUB-LICENSE.txt","SIMPLE-ICONS-LICENSE.txt","SIMPLE-ICONS-DISCLAIMER.txt"])assert.ok(read("main/assets/brand-notices/"+file).length>100,file);
});
