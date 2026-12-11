const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const native="android-native/",app=native+"app/src/main/",chat=app+"java/my/aksara/nativeapp/feature/chat/";
test("retired feature has no active Android module, bundled assets, host or launcher",()=>{
 for(const p of [native+"engine/chess",native+"chess-native",native+"game-tests",app+"assets/chess",app+"assets/game",app+"java/my/aksara/nativeapp/ChessActivity.kt",app+"java/my/aksara/nativeapp/GameActivity.kt"])assert.ok(!fs.existsSync(p),p);
 for(const p of [native+"app/build.gradle.kts",native+"settings.gradle.kts",app+"AndroidManifest.xml",chat+"AksaraHub.kt",chat+"AksaraOverlay.kt"])assert.doesNotMatch(fs.readFileSync(p,"utf8"),/Stockfish|stockfish|engine:chess|ChessActivity|GameActivity|Play Station|game-hub/);
});
test("current product facts exclude retired applications and keep media and source verification",()=>{
 const knowledge=JSON.parse(fs.readFileSync(app+"assets/aksara_local_knowledge_v2.json","utf8"));assert.ok(!knowledge.entries.some(e=>e.id==="chess"));assert.doesNotMatch(fs.readFileSync(app+"assets/shared-brain.txt","utf8"),/Play Station|Stockfish/);
 const hub=fs.readFileSync(chat+"AksaraHub.kt","utf8");for(const title of ["Browser","Sastera","Image Generation","Music Player","Video Editor"])assert.ok(hub.includes('HubDestination("'+title+'"'));
});
test("release workflows do not build or ship the retired engine",()=>{
 for(const p of ["aksara-cortex-preview.yml","aksara-kali-on-demand.yml","android-source-check.yml","cortex-hermes-preflight.yml"])assert.doesNotMatch(fs.readFileSync(".github/workflows/"+p,"utf8"),/stockfish|engine:chess|game-tests/i);
});
