"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,".."),base=path.join(root,"android-native/app/src/main/java/my/aksara/nativeapp/"),read=file=>fs.readFileSync(base+file,"utf8");

test("replies and books are read by one engine and a book never leaves the phone",()=>{
 const engine=read("feature/chat/MessageListenEngine.kt"),book=read("feature/library/BookListening.kt");
 assert.match(book,/MessageListenEngine\(app,scope,lasting=true\)/);assert.doesNotMatch(book,/TextToSpeech|StudioGateway|OkHttp/);
 assert.equal((engine.match(/TextToSpeech\(app\)/g)||[]).length,1);
 const start=engine.indexOf("fun read(id:String");assert.match(engine.slice(start,start+300),/cloudText=null/);
 assert.match(engine,/!it\.network&&it\.installed/);
});
test("a book goes on with the screen off as visible media playback, and gives way to other sound and to the microphone",()=>{
 const manifest=fs.readFileSync(path.join(root,"android-native/app/src/main/AndroidManifest.xml"),"utf8");
 assert.match(manifest,/BookListenService" android:exported="false" android:foregroundServiceType="mediaPlayback"/);
 const engine=read("feature/chat/MessageListenEngine.kt"),service=read("feature/library/BookListening.kt");
 assert.match(engine,/AUDIOFOCUS_LOSS->if\(lasting\)pause\(\) else stop\(\)/);
 assert.match(service,/awake\?\.acquire\(5\*60_000L\) else release\(\)/);assert.match(service,/setDeleteIntent\(command\(STOP/);
 assert.match(read("feature/voice/VoiceCaptureLease.kt"),/BookListener\.pause\(\)/);
});
