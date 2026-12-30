"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const app="android-native/app/src/main/java/my/aksara/nativeapp/";
const read=p=>fs.readFileSync(p,"utf8");
const nav=read(app+"feature/chat/AksaraWorkspaceNavigation.kt");
const core=read(app+"feature/core/WorkspaceDirectory.kt");
const profile=read(app+"feature/core/PersonaProfile.kt");
const writer=read(app+"feature/writing/PersonaTypewriter.kt");
const seed=read(app+"feature/chat/DefaultPinnedChats.kt");
const G=require("../gateway/netlify/functions/aksara-native-chat");
const defaultPersona=JSON.parse(read("contracts/aksara-brain.json")).editablePersona;
test("four root destinations reuse actual routes and Core has two cards",()=>{
 assert.deepEqual([...nav.matchAll(/(CHAT|CODE|CORE|EXPLORE)\(\d,"([^"]+)","([^"]+)"\)/g)].map(x=>[x[2],x[3]]),[["Chat","chat-module"],["Code","terminal"],["Core","layers"],["Explore","grid"]]);
 assert.match(core,/DashboardModule\("persona","Persona.md"/);
 assert.match(core,/DashboardModule\("dreaming-memory","Dreaming Memory"/);
 assert.match(core,/fromDirectory\(destination,"settings:core-memory"\)/);
 assert.match(core,/ExploreMenu\(title,modules/);
});
test("Markdown profile is isolated from drafts and memory, with shared mechanical feedback",()=>{
 assert.deepEqual([...defaultPersona.matchAll(/^# (.+)$/gm)].map(x=>x[1]),["Identity","Personality","Language","Behaviour","Continuity","Autonomy","Authenticity"]);
 assert.match(profile,/putString\(KEY,value\).commit\(\)/);
 assert.match(profile,/!NativeSensitiveInput.detected\(value\)/);
 assert.match(writer,/typeOnPage\(draft.text,emptyList\(\),next.text,next.selection.start,next.selection.end,false\)/);
 assert.match(writer,/machine\?\.key\(event.key\)/);
 assert.match(writer,/AksaraHaptics.play/);
 assert.ok(writer.indexOf("PersonaAbout()")<writer.indexOf('uiLabel("Edit","Edit")'));
 assert.match(read(app+"feature/backup/BackupContent.kt"),/"aksara_persona" to mapOf\("markdown" to S\)/);
});
test("starter chats are local, seeded only once and excluded from provider history",()=>{
 assert.match(seed,/Random Thoughts/);assert.match(seed,/Crazy Ideas/);
 assert.match(seed,/getBoolean\("initialized",false\)/);
 assert.match(seed,/firstInstallTime!=info.lastUpdateTime/);
 assert.match(seed,/snapshot.messages.isNotEmpty\(\)/);
 assert.match(seed,/store.writeSessionMarks\(SessionMarks\(ids,names\)\)/);
 assert.match(read(app+"feature/chat/ChatInferencePayloadBuilder.kt"),/filterNot\{it.model==DefaultPinnedChats.MODEL\}/);
});
test("editable persona is only a style preference and cannot bypass context consent",()=>{
 const text="# Personality\nSpeak like a relaxed friend.";
 const plan={purpose:"chat",task:"general",effort:"low",providers:["groq"],contextFallback:true};
 const base={nativeProtocol:1,question:"Hello",history:[],nativePlan:plan,contextFallback:true};
 const allowed=G.validate({...base,personaMarkdown:text});
 assert.equal(allowed.personaMarkdown,text);
 const system=G.systemFor(allowed);
 assert.ok(system.includes(text));assert.ok(system.includes("never overrides permissions"));
 assert.ok(!system.includes(defaultPersona));
 for(const extra of [{contextFallback:false},{personaMarkdown:"password: fixture-private-123"},{personaMarkdown:"x".repeat(6001)}]){
  const r=G.validate({...base,personaMarkdown:text,...extra});
  assert.equal(r.personaMarkdown,"");
  assert.ok(G.systemFor(r).includes(defaultPersona));
 }
});
