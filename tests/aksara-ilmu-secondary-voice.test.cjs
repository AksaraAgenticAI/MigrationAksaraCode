"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");

test("ILMU is the default, its data switch is on by default and really stops it, local engine selection remains effective, admitted microphone PCM is never replayed",()=>{
 const speech=read("feature/voice/AksaraSpeechInput.kt"),models=read("feature/voice/BundledSpeech.kt"),wire=read("feature/voice/IlmuSecondaryVoice.kt");
 assert.match(models,/else->SpeechEngine\.ILMU/);
 assert.match(wire,/KEY="ilmu_voice_data_v2"/);
 assert.match(wire,/fun allowed\(context:Context\):Boolean=store\(context\)\.getBoolean\(KEY,true\)/);
 assert.match(wire,/fun selected\(context: Context\) = [^\n]*&& allowed\(context\)/);
 assert.match(speech,/if\(IlmuVoiceConsent\.allowed\(context\)&&automatic&&SpeechFallbackConsent\.allowed\(context\)\)return startAndroid/);
 // The off choice of older versions does not come back.
 assert.doesNotMatch(wire,/ilmu_cloud_voice_allowed_v1/);
 assert.doesNotMatch(models,/IlmuVoiceConsent\.set/);
 const privacy=read("feature/chat/AksaraPrivacyDataControl.kt"),overlay=read("feature/chat/AksaraOverlay.kt");
 assert.match(privacy,/AksaraCompactSelector\(uiLabel\("ILMU Voice Data"[^\n]*listOf\(on,off\),if\(ilmuVoice\)on else off/);
 assert.match(privacy,/IlmuVoiceConsent\.set\(context,choice==on\)/);
 // Voice Chat cannot work without ILMU: the person turns it on with a button, never the screen by itself.
 assert.match(overlay,/if\(!external\)my\.aksara\.nativeapp\.feature\.voice\.IlmuVoiceConsent\.set\(context,true\)/);
 assert.doesNotMatch(overlay,/Allow ILMU & Start|revoke ILMU Voice Data/);
 assert.match(overlay,/if\(external\)uiLabel\("Start","Mula"\)/);
 assert.ok(speech.indexOf("context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)")<speech.indexOf("startIlmu(purpose,language,onResult) else startLocal"));
 assert.match(speech,/BundledSpeech\.engine\(context\)==SpeechEngine\.ILMU\)\s*return if\(IlmuVoiceConsent\.allowed\(context\)\)startIlmu\(purpose,language,onResult\) else startLocal/);
 assert.match(speech,/!capture\.audioSent&&!stopping/);
 assert.match(wire,/IlmuVoiceTransport\(BackendRoutes\.configuredOrigin, SharedHttp\.base, InstallationToken::current, InstallationToken::rejected\)/);
 assert.match(wire,/session\.sendPcm\(bytes,count=count\)/);
 assert.match(wire,/sent\.set\(true\)[\s\S]*session\.sendPcm/);
 assert.match(wire,/session\.close\(\)[\s\S]*sender\?\.cancelAndJoin/);
 assert.match(wire,/chronology\.complete\(event\.itemId,event\.text\)/);
 assert.match(wire,/chronology\.register\(event\.itemId,event\.previousItemId\)/);
 assert.match(wire,/IlmuPcmCommit\.silencePadding\(remaining,realSpeech\)/);
});
test("new notes use the selected provider but existing audio uploads need direct user action",()=>{
 const notes=read("feature/chat/VoiceNotesContent.kt"),wire=read("feature/voice/IlmuSecondaryVoice.kt");
 assert.match(notes,/autoTranscribedPath!=file.absolutePath/);
 assert.match(notes,/transcript\.isBlank\(\)&&transcriptionJob==null\)transcribeFile\(file,cloud=IlmuVoiceConsent\.selected\(context\)\)/);
 assert.match(notes,/store\.audio\(note\)\?\.let\{transcribeFile\(it,cloud=true\)\}/);
 assert.match(notes,/if\(e\.audioSent\)throw e/);
 assert.match(notes,/BundledSpeech\.transcribe\(app,file,/);
 assert.match(wire,/openAsr\("auto", manual=true\)/);
 assert.match(wire,/delay\(\(count\*1000L\/16_000\)/);
 assert.match(wire,/finally\{closeSession\(\)\}/);
 assert.match(wire,/if\(session!=null&&SystemClock\.elapsedRealtime\(\)-openedAt<27\*60_000L\)return/);
});
test("translation preserves local translation model and uses the shared ILMU reading path when enabled",()=>{
 const translation=read("feature/chat/LocalConversationTranslation.kt"),listen=read("feature/chat/MessageListenEngine.kt");
 assert.match(translation,/LocalVoiceTranslation\.translate\(context,text,source,outputLanguage\)/);
 assert.match(translation,/listen\.toggle\("translation",answer,voiceLocale\(outputLanguage\),allowCloud=true\)/);
 assert.match(listen,/cloud=allowCloud&&IlmuVoiceConsent\.selected\(app\)/);
 assert.match(listen,/stopCloudTrack\(\)/);
 assert.match(listen,/PlaybackParams\(\)\.setSpeed\(if\(now.localOnly\)1f else ListenSpeed\.of\(app\)\)\.setPitch\(1f\)/);
 assert.match(listen,/Do not incur another provider call for this sentence/);
});
