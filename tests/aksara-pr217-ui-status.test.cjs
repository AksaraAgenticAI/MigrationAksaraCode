const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const read=p=>fs.readFileSync(path.join(__dirname,"..",p),"utf8");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
test("negotiated native status frames reflect actual operation boundaries",()=>{
 const gateway=read("gateway/netlify/functions/aksara-native-chat.js");
 assert.match(gateway,/nativeLifecycleEvents===true/);
 assert.match(gateway,/reportStage\("semantic_intent"\);\s*const decision=await resolveIntent/);
 assert.match(gateway,/reportStage\("provider_connecting"\);\s*try/);
 assert.match(read("gateway/netlify/functions/aksara-native-stream.mjs"),/onStage:phase=>emit\(\{type:"stage",phase\}\)/);
 const transport=read(main+"feature/chat/ChatInferenceTransport.kt");
 assert.match(transport,/incoming is ChatEvent.Stage/);
 assert.match(transport,/if\(!sawFirstDelta&&finishedEvent==null\)/);
 assert.match(transport,/responsePhase = "streaming",lastFirstTokenMs=elapsedMs\(\)/);
});
test("scoped UI fixes preserve connector registrations and global typography",()=>{
 const catalog=read(main+"core/mcp/McpConnectorCatalog.kt");
 assert.match(catalog,/offeredGoogleEntries get\(\) = googleEntries.filterNot/);
 for(const id of ["drive","tasks","chat","contacts"])assert.match(catalog,new RegExp("connector-"+id));
 assert.match(read(main+"feature/chat/AksaraConnectorsDialog.kt"),/offeredGoogleEntries.forEach/);
 assert.match(read(main+"feature/chat/AdaptiveMenuContent.kt"),/weight=AksaraTypeRole.STATUS.weight,color=statusColour/);
 assert.match(read(main+"feature/chat/PersonalProviderContent.kt"),/color=aiModelStatusInk\(thinkingModeLabel\(state.mode\)\)/);
});
