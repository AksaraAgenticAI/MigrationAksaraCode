"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,".."),base=path.join(root,"android-native/app/src/main/java/my/aksara/nativeapp/"),read=file=>fs.readFileSync(base+file,"utf8");

test("replies and books use one ILMU-first engine with explicit local choice",()=>{
 const engine=read("feature/chat/MessageListenEngine.kt"),book=read("feature/library/BookListening.kt");
 assert.match(book,/MessageListenEngine\(app,scope,lasting=true\)/);assert.doesNotMatch(book,/TextToSpeech|StudioGateway|OkHttp/);
 assert.equal((engine.match(/TextToSpeech\(app\)/g)||[]).length,1);
 const start=engine.indexOf("fun read(id:String");assert.doesNotMatch(engine,/StudioGateway|OkHttp|HttpURLConnection/);
 assert.match(engine,/!it\.network&&it\.installed/);
 assert.match(engine,/cloud=IlmuVoiceConsent\.selected\(app\)/);
 assert.match(engine,/now\.cloud&&IlmuVoiceConsent\.selected\(app\)\)speakCloud/);
 assert.match(engine,/IlmuSecondaryVoice\.transport\.speak\(sentence\.text,voice,language,1\.0\)/);
 assert.match(engine,/if\(!received\)\{stopCloudTrack\(\);[^\n]*return speakLocal/);
 assert.match(engine,/playbackHeadPosition/);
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
 for(const name of ["KittensPhoneWallpaper","RosePhoneWallpaper","SaraPhoneWallpaper"])assert.match(manifest,new RegExp(name+'"[^>]*android:process=":wallpaper" android:permission="android.permission.BIND_WALLPAPER"'));
 assert.match(phone,/onVisibilityChanged\(visible: Boolean\) \{ if \(visible\) wake\(\) else rest\(\) \}/);
 // Owner decision: Battery Saver never makes a still picture of it, here or inside Aksara.
 for(const file of [phone,read("feature/chat/LiveWallpaper.kt")]){assert.doesNotMatch(file,/PowerManager|isPowerSaveMode|aksaraAnimationsEnabled/);assert.match(file,/aksaraAnimationsWanted\(/);}
});

test("Sara is a body for the voice: drawn on the phone, without a network, a web view or a memory of her own",()=>{
 const folder=path.join(root,"android-native/app/src/main/java/my/aksara/nativeapp/feature/sara");
 const all=fs.readdirSync(folder).map(f=>fs.readFileSync(path.join(folder,f),"utf8")).join("\n");
 assert.doesNotMatch(all,/https?:|okhttp|WebView|UnifiedMemory|SharedHttp|MediaProjection|AudioRecord/);
 // Only Remove animations makes her stand still.
 assert.doesNotMatch(all,/PowerManager|isPowerSaveMode|aksaraAnimationsEnabled/);
 assert.match(read("feature/sara/SaraFigure.kt"),/val moving = aksaraAnimationsWanted\(context\)/);
 // The licence that lets her be shipped is in her own file.
 const file=fs.readFileSync(path.join(root,"android-native/app/src/main/assets/sara/sara.vrm"));
 const vrm=JSON.parse(file.subarray(20,20+file.readUInt32LE(12)).toString("utf8")).extensions.VRM;
 assert.equal(vrm.meta.licenseName,"CC0");assert.equal(vrm.meta.commercialUssageName,"Allow");
 // She feels the wind and the light of the living wallpaper. Its own numbers stay in LiveScenes.kt, which knows nothing of her.
 const scenes=read("feature/chat/LiveScenes.kt"),world=read("feature/sara/SaraWorld.kt");
 assert.doesNotMatch(scenes,/SaraWorld|MistWind|KittenLight/);
 for(const line of ["gusts[0] = cells(-t * .42); gusts[1] = cells(t * .05)","noise(float2(b.x*0.0016, b.y*0.0009)+gusts); gust = gust*gust*1.5+0.10","glow[1] = (1100 + 800 * sin(t * .16))"])assert.ok(scenes.includes(line),line);
 for(const line of ["a * .0016 - t * .42, b * .0009 + t * .05","n * n * 1.5f + .10f","1100 + 800 * sin(t * .16)"])assert.ok(world.includes(line),line);
 // Where she cannot be drawn the ink speaks again.
 const voice=read("feature/voice/VoiceScreen.kt");
 assert.match(voice,/instead=\{LaunchedEffect\(Unit\)\{bodiless=true\}\}/);assert.match(voice,/VoiceInk\(\{measuredLevel\}/);
});
