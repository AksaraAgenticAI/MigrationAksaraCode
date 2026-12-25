"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const app=path.join(__dirname,"../android-native/app/src/main/"),read=file=>fs.readFileSync(app+file,"utf8");
const base="java/my/aksara/nativeapp/";

test("other apps reach Aksara with selected text only, and it keeps nothing",()=>{
 const entry=read("AndroidManifest.xml").match(/<activity[^>]*SelectedTextActivity[\s\S]*?<\/activity>/)[0];
 assert.match(entry,/android\.intent\.action\.PROCESS_TEXT/);
 assert.match(entry,/android:excludeFromRecents="true"/);
 assert.equal((entry.match(/<action /g)||[]).length,1);
 const screens=["SelectedTextActivity","SelectedTextSheet","SelectedText"].map(name=>read(base+"feature/selection/"+name+".kt")).join("\n");
 assert.doesNotMatch(screens,/ChatViewModel|ChatRuntimeOwner|SessionStore|MemoryStore|putString\(/);
 assert.match(screens,/persist=false/);
 // Shared modal and vault check, not second ones.
 assert.match(screens,/AksaraGlassModal\(/);
 assert.match(read(base+"MainActivity.kt"),/AksaraIdentity\.confirm\(/);
 assert.doesNotMatch(read(base+"MainActivity.kt"),/BiometricPrompt\.Builder/);
});

test("one question outside Chat carries no history, memory, tools or web search",()=>{
 const one=read(base+"feature/chat/OneQuestion.kt");
 assert.match(one,/chatPayload\(question,emptyList\(\),"cahaya","",false,"",emptyList\(\)\)/);
 assert.match(one,/put\("webSearchEnabled",false\)/);
 // A model activated on the phone is asked before any provider.
 assert.ok(one.indexOf("LocalModelUiCatalog.selectedForChat(app)")<one.indexOf("selected(app,question,role,onDelta)?.let"));
});
