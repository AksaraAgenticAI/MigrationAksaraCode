"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,".."),base=path.join(root,"android-native/app/src/main/java/my/aksara/nativeapp/"),read=file=>fs.readFileSync(base+file,"utf8");

test("replies and books are read by one engine and a book never leaves the phone",()=>{
 const engine=read("feature/chat/MessageListenEngine.kt"),book=read("feature/library/BookListening.kt");
 assert.match(book,/MessageListenEngine\(app,scope,lasting=true\)/);assert.doesNotMatch(book,/TextToSpeech|StudioGateway|OkHttp/);
 assert.equal((engine.match(/TextToSpeech\(app\)/g)||[]).length,1);
 const start=engine.indexOf("fun read(id:String");assert.doesNotMatch(engine,/StudioGateway|OkHttp|HttpURLConnection/);
 assert.match(engine,/!it\.network&&it\.installed/);
});
test("a book goes on with the screen off as visible media playback, and gives way to other sound and to the microphone",()=>{
 const manifest=fs.readFileSync(path.join(root,"android-native/app/src/main/AndroidManifest.xml"),"utf8");
 assert.match(manifest,/BookListenService" android:exported="false" android:foregroundServiceType="mediaPlayback"/);
 const engine=read("feature/chat/MessageListenEngine.kt"),service=read("feature/library/BookListening.kt");
 assert.match(engine,/AUDIOFOCUS_LOSS->if\(lasting\)pause\(\) else stop\(\)/);
 assert.match(service,/awake\?\.acquire\(5\*60_000L\) else release\(\)/);assert.match(service,/setDeleteIntent\(command\(STOP/);
 assert.match(read("feature/voice/VoiceCaptureLease.kt"),/BookListener\.pause\(\)/);
 assert.match(read("feature/voice/VoiceCaptureLease.kt"),/ReplyListener\.pause\(\)/);
});
test("a reply is read like a book, from its first whole sentence, and tells a notification nothing of itself",()=>{
 const reply=read("feature/chat/ReplyListening.kt"),model=read("feature/chat/ChatViewModel.kt"),service=read("feature/library/BookListening.kt");
 assert.match(reply,/MessageListenEngine\(app,scope,lasting=true\)/);assert.match(reply,/SpokenText\.soFar\(/);assert.doesNotMatch(reply,/TextToSpeech|StudioGateway/);
 assert.match(model,/ReplyListener\.watch\(app,state\)/);
 assert.match(service,/listOf\(ReplyListener,BookListener\)/);
 assert.match(reply,/override val title:String get\(\)="Aksara"/);assert.match(reply,/override fun subtitle\(malay:Boolean\)=if\(malay\)"Membaca jawapan" else "Reading the reply"/);
});
test("a live wallpaper on the phone itself runs apart from Aksara, only while it is seen",()=>{
 const manifest=fs.readFileSync(path.join(root,"android-native/app/src/main/AndroidManifest.xml"),"utf8"),phone=read("feature/chat/PhoneWallpaper.kt");
 for(const name of ["KittensPhoneWallpaper","RosePhoneWallpaper"])assert.match(manifest,new RegExp(name+'"[^>]*android:process=":wallpaper" android:permission="android.permission.BIND_WALLPAPER"'));
 assert.match(phone,/onVisibilityChanged\(visible: Boolean\) \{ if \(visible\) wake\(\) else rest\(\) \}/);
 // Owner decision: Battery Saver never makes a still picture of it, here or inside Aksara.
 for(const file of [phone,read("feature/chat/LiveWallpaper.kt")]){assert.doesNotMatch(file,/PowerManager|isPowerSaveMode|aksaraAnimationsEnabled/);assert.match(file,/aksaraAnimationsWanted\(/);}
});
